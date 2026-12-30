package gdn.stieglitz.gymsync.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import androidx.work.workDataOf
import gdn.stieglitz.gymsync.container
import gdn.stieglitz.gymsync.data.AccessRestrictedException
import gdn.stieglitz.gymsync.data.AppStore
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.ClientOutdatedException
import gdn.stieglitz.gymsync.data.DebugCategory
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.SourceReport
import gdn.stieglitz.gymsync.data.SourceResult
import gdn.stieglitz.gymsync.data.MfaRequiredException
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.data.SyncReport
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val c = applicationContext.container
        val force = inputData.getBoolean(KEY_FORCE, false)
        val only = inputData.getStringArray(KEY_FORCE_ONLY)?.map(SourceId::valueOf)?.toSet()
        // The report stores codes and numbers; the UI turns them into text in the current language
        var tried = emptySet<SourceId>()
        suspend fun report(outcome: SyncOutcome, e: Exception? = null, run: RunResult? = null, blocked: Set<SourceId> = emptySet(), weightMissing: Boolean = false) {
            val ok = outcome == SyncOutcome.SUCCESS
            val r = run?.total
            val detail = e?.detail()
            c.debugLog.log(DebugCategory.WORKER, "Run finished (attempt ${runAttemptCount + 1}): $outcome" +
                (r?.let { ", ${it.summary()}" } ?: "") + (detail?.let { ", $it" } ?: ""), error = !ok)
            c.store.saveReport(SyncReport(System.currentTimeMillis(), ok, outcome, r?.counts(), weightMissing, detail, r?.requests ?: 0,
                run?.sources.orEmpty().map(SourceRun::report) + blocked.map { SourceReport(it, SyncOutcome.PERMISSIONS_MISSING) }, workId = id.toString()), tried)
        }
        c.debugLog.log(DebugCategory.WORKER, "Worker started: force=$force, id=$id")

        // The app before its rename would write the same trainings; the overview says so
        if (oldAppInstalled(applicationContext)) {
            c.debugLog.log(DebugCategory.WORKER, "Skipped: $OLD_PACKAGE is still installed")
            return Result.success()
        }
        val asked = inputData.getBoolean(KEY_ASKED, false)
        val resting = if (!asked && !isDue(c.store.vicoachLoadDays.first(), c.store.results.first()[SourceId.VICOACH], System.currentTimeMillis())) setOf(SourceId.VICOACH) else emptySet()
        if (resting.isNotEmpty()) c.debugLog.log(DebugCategory.WORKER, "Left out until it is due or asked for: ${resting.joinToString()}")
        val connected = c.store.connected() - resting
        // Not a failure, and no report: the last one may say why a service was logged out
        if (connected.isEmpty()) return Result.success()
        tried = connected
        if (c.health.availability() != HealthConnectGateway.Availability.AVAILABLE) {
            report(SyncOutcome.HC_UNAVAILABLE)
            return Result.failure()
        }
        // A service that lacks permissions does not hold up the others
        val blocked = SourcePermissions.blocked(connected, c.health.granted())
        if (blocked.containsAll(connected)) {
            // Names the services: one that was left out has no part in this
            report(SyncOutcome.PERMISSIONS_MISSING, blocked = blocked)
            return Result.failure()
        }
        return try {
            val mode = calorieMode(c)
            // A retry must not rewrite again what the first attempt already did
            val failed = if (runAttemptCount == 0) null else failedSources(c.store.lastReport.first(), id.toString())
            val r = c.engine().run(c.store.windowDays.first(), force, calories = mode, forceOnly = forceOnly(only, failed), skip = blocked + resting,
                measurementDays = c.store.measurementDays.first())
            report(if (r.error == null && blocked.isNotEmpty()) SyncOutcome.PERMISSIONS_MISSING else r.error.outcome(), r.error, r, blocked, weightMissing = mode is CalorieMode.On && mode.weight == null)
            // Any source worth another try repeats the run; for the others that costs only the overview
            val errors = r.sources.mapNotNull { it.error }
            when {
                errors.isEmpty() -> Result.success()
                errors.any { it.worthRetry(runAttemptCount) } -> Result.retry()
                else -> Result.failure()
            }
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive() // stopped by WorkManager: not a result to report
            report(e.outcome(), e)
            if (e.worthRetry(runAttemptCount)) Result.retry() else Result.failure()
        }
    }

    /** Fresh weight from Health Connect, else the value last read in the foreground. */
    private suspend fun calorieMode(c: gdn.stieglitz.gymsync.AppContainer): CalorieMode {
        if (!c.store.estimateCalories.first()) return CalorieMode.Off
        if (!c.health.granted().containsAll(HealthConnectGateway.CALORIE_PERMISSIONS)) {
            c.debugLog.log(DebugCategory.WORKER, "Calories on, but permissions are missing", error = true)
            return CalorieMode.On(null)
        }
        val fresh = try {
            c.health.latestWeight()?.also { c.store.saveCachedWeight(it) }
        } catch (e: Exception) {
            // without READ_HEALTH_DATA_IN_BACKGROUND, Health Connect refuses reads in the background
            c.debugLog.log(DebugCategory.HEALTH, "Weight not readable (${e.javaClass.simpleName}), using the cached value", e.message)
            null
        }
        return CalorieMode.On(fresh ?: c.store.cachedWeight.first())
    }

    companion object {
        const val KEY_FORCE = "force"
        const val KEY_FORCE_ONLY = "force_only"
        /** The user started this sync or did something that needs one, so it reads every service */
        const val KEY_ASKED = "asked"
    }
}

/**
 * Whether the automatic sync reads a source that is set to every [days] days, after its [last] result.
 * A failure is tried again at the next run, and measurements that keep failing at least daily.
 * A little early counts: the runs are about six hours apart and drift, so a day would otherwise become
 * a day and a quarter.
 */
internal fun isDue(days: Int, last: SourceResult?, nowMs: Long): Boolean = when {
    days <= AppStore.LOAD_MANUALLY -> false
    last == null || last.again || last.report.outcome != SyncOutcome.SUCCESS -> true
    // The clock was set back
    last.finishedAtEpochMs > nowMs -> true
    else -> nowMs - last.finishedAtEpochMs >= TimeUnit.DAYS.toMillis(if (last.incomplete) 1 else days.toLong()) - TimeUnit.HOURS.toMillis(3)
}

/** The sources a forced run reads in full: those asked for, of which a retry repeats only the ones that failed. null = all */
internal fun forceOnly(asked: Set<SourceId>?, failed: Set<SourceId>?): Set<SourceId>? =
    if (asked == null || failed == null) asked ?: failed else asked intersect failed

/**
 * The sources an earlier attempt of the request [workId] did not get done. null = unknown: the last report is from
 * another run, because this one was stopped before it could report, or it failed before it got to any source.
 */
internal fun failedSources(last: SyncReport?, workId: String): Set<SourceId>? = last?.takeIf { it.workId == workId && it.sources.isNotEmpty() }
    ?.sources?.filter { it.outcome != SyncOutcome.SUCCESS }?.map { it.source }?.toSet()

/** What a sync was asked to read in full: nothing, only some sources, or everything ([only] = null). */
internal data class SyncRequest(val force: Boolean = false, val only: Set<SourceId>? = null) {
    /** Does what both ask for. */
    operator fun plus(other: SyncRequest): SyncRequest = when {
        !force -> other
        !other.force -> this
        else -> SyncRequest(true, if (only == null || other.only == null) null else only + other.only)
    }

    /** WorkManager gives back the tags of a waiting request, but not its input. */
    fun tags(): Set<String> = when {
        !force -> emptySet()
        only == null -> setOf(TAG_ALL)
        else -> only.map { TAG + it.name }.toSet()
    }

    companion object {
        private const val TAG = "force:"
        private const val TAG_ALL = "force:*"

        fun fromTags(tags: Set<String>): SyncRequest = when {
            TAG_ALL in tags -> SyncRequest(true)
            else -> SourceId.entries.filter { TAG + it.name in tags }.toSet().let { if (it.isEmpty()) SyncRequest() else SyncRequest(true, it) }
        }
    }
}

/** Code for the sync report; null (no error) is a success. */
internal fun Exception?.outcome(): SyncOutcome = when (this) {
    null -> SyncOutcome.SUCCESS
    is NotLoggedInException -> SyncOutcome.NOT_LOGGED_IN
    is MfaRequiredException -> SyncOutcome.MFA_REQUIRED
    is AuthExpiredException -> SyncOutcome.AUTH_EXPIRED
    is AccessRestrictedException -> SyncOutcome.ACCESS_RESTRICTED
    is ClientOutdatedException -> SyncOutcome.CLIENT_OUTDATED
    is IOException -> SyncOutcome.NETWORK_ERROR
    else -> SyncOutcome.ERROR
}

/** Network errors always, a missing login never, anything else three times. */
internal fun Exception.worthRetry(attempt: Int): Boolean = when (outcome()) {
    SyncOutcome.NETWORK_ERROR -> true
    SyncOutcome.ERROR -> attempt < 3
    else -> false
}

private fun Exception.detail() = "${javaClass.simpleName}: $message"

internal fun SourceRun.report() = SourceReport(source, error.outcome(), result?.counts(), error?.detail(), result?.requests ?: 0)

object SyncScheduler {
    private const val PERIODIC = "gym-sync-periodic"
    private const val NOW = "gym-sync-now"

    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    fun schedulePeriodic(context: Context) {
        val req = PeriodicWorkRequestBuilder<SyncWorker>(6, TimeUnit.HOURS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val enqueueing = Mutex()

    /**
     * Replaces a sync that waits or runs, and takes over what that one was asked to read in full.
     * @param only limits [force] to this source; the others are synced as usual
     */
    fun syncNow(context: Context, force: Boolean = false, only: SourceId? = null) {
        val work = WorkManager.getInstance(context)
        scope.launch {
            enqueueing.withLock {
                val asked = work.getWorkInfosForUniqueWorkFlow(NOW).first().filterNot { it.state.isFinished }
                    .fold(SyncRequest(force, only?.let(::setOf))) { all, info -> all + SyncRequest.fromTags(info.tags) }
                val req = OneTimeWorkRequestBuilder<SyncWorker>()
                    .setConstraints(constraints)
                    .setInputData(workDataOf(SyncWorker.KEY_ASKED to true, SyncWorker.KEY_FORCE to asked.force, SyncWorker.KEY_FORCE_ONLY to asked.only?.map { it.name }?.toTypedArray()))
                    .apply { asked.tags().forEach(::addTag) }
                    .build()
                work.enqueueUniqueWork(NOW, ExistingWorkPolicy.REPLACE, req).await()
            }
        }
    }

    fun nowState(context: Context) = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(NOW)
    fun periodicState(context: Context) = WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(PERIODIC)
}
