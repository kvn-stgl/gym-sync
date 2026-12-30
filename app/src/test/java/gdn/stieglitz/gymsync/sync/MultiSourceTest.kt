package gdn.stieglitz.gymsync.sync

import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.WeightRecord
import androidx.health.connect.client.records.metadata.Metadata
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.LanistaApi
import gdn.stieglitz.gymsync.data.Ledger
import gdn.stieglitz.gymsync.data.LedgerDay
import gdn.stieglitz.gymsync.data.LedgerSegment
import gdn.stieglitz.gymsync.data.LedgerSession
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.SourceReport
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.data.SyncReport
import gdn.stieglitz.gymsync.data.SyncState
import gdn.stieglitz.gymsync.data.WeightReading
import java.io.IOException
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import gdn.stieglitz.gymsync.data.after
import gdn.stieglitz.gymsync.data.SyncCounts
import gdn.stieglitz.gymsync.data.SourceResult
import org.junit.Test

/** A second source whose workouts have their own IDs, several per day possible. */
class FakeSource(override val id: SourceId = SourceId.TECHNOGYM) : TrainingSource {
    /** ID -> start; at other times than the trainings of [FakeLanista], so none is a duplicate */
    val workouts = mutableMapOf(
        "1374" to Instant.parse("2026-12-15T07:00:00Z"),
        "1375" to Instant.parse("2026-12-15T12:00:00Z"),
    )
    var loggedIn = true
    var error: Exception? = null
    var onFetch: () -> Unit = {}
    /** Strength sets per workout */
    var setCount = 2
    /** Set if older workouts cannot be listed */
    var coveredFrom: LocalDate? = null

    override suspend fun connect() = if (loggedIn) Session() else null
    override suspend fun logout() { loggedIn = false }
    override fun sessionId(key: String) = "fake-session-$key"
    override fun calorieId(key: String) = "fake-kcal-$key"
    override fun weightId(id: String) = "fake-weight-$id"

    inner class Session : SourceSession {
        override var requests = 0
            private set

        override suspend fun overview(start: LocalDate, end: LocalDate): SourceOverview {
            error?.let { throw it }
            requests++
            return SourceOverview(workouts.map { (key, at) -> OverviewItem(key, at.toString().take(10), "$at") }, coveredFrom ?: start)
        }

        override suspend fun fetch(item: OverviewItem): RawWorkout {
            onFetch()
            return raw(item)
        }

        private fun raw(item: OverviewItem) = RawWorkout { _, now ->
            requests++
            val at = workouts.getValue(item.key)
            val session = ExerciseSessionRecord(
                startTime = at, startZoneOffset = null, endTime = at.plusSeconds(3600), endZoneOffset = null,
                metadata = Metadata.manualEntry(clientRecordId = sessionId(item.key), clientRecordVersion = now),
                exerciseType = ExerciseSessionRecord.EXERCISE_TYPE_STRENGTH_TRAINING,
            )
            MappedWorkout(
                DayRecords(item.day, session, emptyList(), activeSeconds = 3600, endurance = false),
                LedgerDay(item.day, LedgerStatus.SYNCED, now, emptyList(), LedgerSession(sessionId(item.key), now,
                    session.exerciseType, "${at}", "${at.plusSeconds(3600)}", List(setCount) { LedgerSegment(1, "$at", "$at", 10) }, 0.0, emptyList(), null)),
            )
        }

        override suspend fun weights() = emptyList<SourceWeight>()
    }
}

class MultiSourceTest {
    private val lanista = FakeLanista()
    private val other = FakeSource()
    private val storage = FakeStorage()
    private val health = FakeHealth()
    private val clock = Clock.fixed(Instant.parse("2026-12-16T12:00:00Z"), ZoneId.of("UTC"))
    private val engine = SyncEngine(listOf(LanistaSource(LanistaApi(lanista.client, pauseMillis = 0), storage, TITLES, "DE"), other),
        storage, health, ZoneId.of("Europe/Berlin"), clock)
    private fun sessions() = health.upserted.filterIsInstance<ExerciseSessionRecord>().map { it.metadata.clientRecordId }.toSet()
    private val deletedIds get() = health.deleted.map { it.second }.toSet()

    @Test fun `both sources are written and share the ledger without collisions on the same day`() = runTest {
        val r = engine.run(30)
        assertNull(r.error)
        assertEquals(listOf(SourceId.LANISTA, SourceId.TECHNOGYM), r.sources.map { it.source })
        assertEquals(4, r.total!!.daysWritten)
        assertEquals(setOf("lanista-day-2026-12-15", "lanista-day-2026-12-10", "fake-session-1374", "fake-session-1375"), sessions())
        assertEquals(setOf("2026-12-15", "2026-12-10", "TECHNOGYM/1374", "TECHNOGYM/1375"), storage.ledger.days.keys)
        assertTrue(storage.ledger.days.all { (key, day) -> key == day.id })
        assertEquals(setOf("2026-12-15", "2026-12-10"), storage.state.days.keys)
        assertEquals(mapOf("1374" to "2026-12-15", "1375" to "2026-12-15"), storage.states.getValue(SourceId.TECHNOGYM).dates)
    }

    @Test fun `a second run changes nothing`() = runTest {
        engine.run(30)
        health.upserted.clear()
        assertEquals(4, engine.run(30).total!!.daysUnchanged)
        assertTrue(health.upserted.isEmpty())
        assertTrue(health.deleted.isEmpty())
    }

    @Test fun `an error in the first source does not stop the second and deletes nothing`() = runTest {
        engine.run(30)
        lanista.authExpired = true
        other.workouts["1376"] = Instant.parse("2026-12-16T07:00:00Z")
        health.upserted.clear()
        val r = engine.run(30)
        assertTrue(r.error is AuthExpiredException)
        assertEquals(1, r.total!!.daysWritten)
        assertEquals(setOf("fake-session-1376"), sessions())
        assertTrue(health.deleted.isEmpty())
        assertNull(storage.token)
        assertTrue(other.loggedIn)
        assertEquals(2, storage.state.days.size)
        assertNotNull(storage.ledger.days["2026-12-15"])
        assertEquals(listOf(SyncOutcome.AUTH_EXPIRED, SyncOutcome.SUCCESS), r.sources.map { it.report().outcome })
    }

    @Test fun `an error in the second source keeps the result of the first`() = runTest {
        other.error = IOException("offline")
        val r = engine.run(30)
        assertEquals(SyncOutcome.NETWORK_ERROR, r.error.outcome())
        assertEquals(2, r.total!!.daysWritten)
        assertEquals(2, storage.state.days.size)
        assertNull(storage.states[SourceId.TECHNOGYM])
    }

    @Test fun `only logged-in sources take part and none at all is an error`() = runTest {
        storage.tokens.clear()
        assertEquals(listOf(SourceId.TECHNOGYM), engine.run(30).sources.map { it.source })
        assertTrue(lanista.calls.isEmpty())
        other.loggedIn = false
        assertTrue(runCatching { engine.run(30) }.exceptionOrNull() is NotLoggedInException)
    }

    @Test fun `a workout removed in one source is deleted there only`() = runTest {
        engine.run(30)
        other.workouts.remove("1374")
        assertEquals(1, engine.run(30).total!!.daysDeleted)
        assertEquals(setOf("fake-session-1374"), deletedIds)
        assertEquals(LedgerStatus.DELETED, storage.ledger.days.getValue("TECHNOGYM/1374").status)
        assertEquals(LedgerStatus.SYNCED, storage.ledger.days.getValue("2026-12-15").status)
        assertEquals(setOf("1375"), storage.states.getValue(SourceId.TECHNOGYM).dates.keys)
    }

    @Test fun `nothing is deleted before the day from which the overview is complete`() = runTest {
        engine.run(30)
        other.workouts.clear()
        other.coveredFrom = LocalDate.parse("2026-12-16")
        engine.run(30)
        assertTrue(health.deleted.isEmpty())
        other.coveredFrom = LocalDate.parse("2026-12-15")
        engine.run(30)
        assertEquals(setOf("fake-session-1374", "fake-session-1375"), deletedIds)
    }

    @Test fun `calorie estimates use the IDs of their source`() = runTest {
        engine.run(30, calories = CalorieMode.On(WeightReading(82.4, 0L, "com.example.scale", 0L)))
        assertTrue(health.upserted.filterIsInstance<ActiveCaloriesBurnedRecord>().map { it.metadata.clientRecordId }
            .containsAll(listOf("lanista-kcal-2026-12-15", "fake-kcal-1374", "fake-kcal-1375")))
        engine.run(30)
        assertEquals(4, health.deleted.count { it.first == ActiveCaloriesBurnedRecord::class })
        assertTrue(storage.ledger.days.values.all { it.calories == null })
    }

    @Test fun `preview merges both sources and stores nothing`() = runTest {
        val r = engine.run(30, dryRun = true)
        assertEquals(4, r.total!!.preview!!.days.size)
        assertEquals(Ledger(), storage.ledger)
        assertTrue(health.upserted.isEmpty())
    }

    @Test fun `purge removes the records of every source`() = runTest {
        engine.run(30)
        engine.purge()
        assertTrue(deletedIds.containsAll(listOf("lanista-day-2026-12-15", "fake-session-1374", "fake-session-1375")))
        assertEquals(Ledger(), storage.ledger)
        assertTrue(storage.states.values.all { it == SyncState() })
    }

    @Test fun `the ledger rewrite still happens if another source ran first`() = runTest {
        engine.run(30)
        storage.ledger = Ledger(storage.ledger.days.filterKeys { "/" !in it }, version = 1)
        val token = storage.tokens.remove(SourceId.LANISTA)!!
        engine.run(30)
        assertEquals("Lanista's old entries are still there", setOf(SourceId.LANISTA), storage.ledger.outdatedSources())
        storage.tokens[SourceId.LANISTA] = token
        health.upserted.clear()
        engine.run(30)
        assertTrue("lanista-day-2026-12-15" in sessions())
        assertEquals(Ledger.CURRENT_VERSION, storage.ledger.version)
        // Once is enough, also with entries of both sources
        assertEquals(0, engine.run(30).total!!.daysWritten)
    }

    @Test fun `a mixed ledger is rewritten once per source`() = runTest {
        storage.ledger = Ledger(mapOf("2026-12-10" to LedgerDay("2026-12-10", LedgerStatus.SYNCED, 0, emptyList())), version = 1)
        val token = storage.tokens.remove(SourceId.LANISTA)!!
        engine.run(30) // writes new entries of the other source next to the old ones
        storage.tokens[SourceId.LANISTA] = token
        engine.run(30)
        assertEquals(0, engine.run(30).total!!.daysWritten)
    }

    @Test fun `a forced run can be limited to the sources that failed`() = runTest {
        engine.run(30)
        val r = engine.run(30, force = true, forceOnly = setOf(SourceId.TECHNOGYM))
        assertEquals(listOf(0, 2), r.sources.map { it.result!!.daysWritten })
    }

    @Test fun `a retry forces only what was asked for and failed`() {
        val vicoach = setOf(SourceId.VICOACH)
        assertEquals(vicoach, forceOnly(vicoach, null))
        assertEquals(emptySet<SourceId>(), forceOnly(vicoach, setOf(SourceId.LANISTA)))
        assertEquals(setOf(SourceId.LANISTA), forceOnly(null, setOf(SourceId.LANISTA)))
        assertEquals(null, forceOnly(null, null))
    }

    @Test fun `only a report of the same request says what is already done`() {
        fun report(vararg sources: SourceReport) = SyncReport(1, false, SyncOutcome.NETWORK_ERROR, sources = sources.toList(), workId = "a")
        val vicoach = SourceReport(SourceId.VICOACH, SyncOutcome.SUCCESS)
        val lanista = SourceReport(SourceId.LANISTA, SyncOutcome.NETWORK_ERROR)
        assertEquals(setOf(SourceId.LANISTA), failedSources(report(vicoach, lanista), "a"))
        assertEquals("another run", null, failedSources(report(vicoach, lanista), "b"))
        assertEquals("failed before any source", null, failedSources(report(), "a"))
        assertEquals(null, failedSources(null, "a"))
    }

    @Test fun `a sync that replaces a waiting one does what both were asked for`() {
        val plain = SyncRequest()
        val vicoach = SyncRequest(true, setOf(SourceId.VICOACH))
        val all = SyncRequest(true)
        assertEquals(vicoach, plain + vicoach)
        assertEquals(vicoach, vicoach + plain)
        assertEquals(all, vicoach + all)
        assertEquals(all, all + vicoach)
        assertEquals(setOf(SourceId.VICOACH, SourceId.LANISTA), (vicoach + SyncRequest(true, setOf(SourceId.LANISTA))).only)
        listOf(plain, vicoach, all).forEach { assertEquals(it, SyncRequest.fromTags(it.tags() + "SyncWorker")) }
    }

    private fun vicoach(at: Long, outcome: SyncOutcome = SyncOutcome.SUCCESS, skipped: Int = 0) = SyncReport(at, outcome == SyncOutcome.SUCCESS, outcome,
        sources = listOf(SourceReport(SourceId.VICOACH, outcome, SyncCounts(0, 0, 0, 0, 0, 0, measurementsSkipped = skipped))))
    private fun results(vararg runs: SyncReport) = runs.fold(emptyMap<SourceId, SourceResult>()) { all, run -> all.after(run) }

    @Test fun `the automatic sync reads vicoach only when its interval is over`() {
        val hour = 3_600_000L
        val now = 1000 * hour
        fun last(at: Long) = results(vicoach(at))[SourceId.VICOACH]
        assertFalse("manually", isDue(0, null, now))
        assertFalse("manually, however long ago", isDue(0, last(1), now))
        assertTrue("never loaded", isDue(1, null, now))
        assertFalse(isDue(1, last(now - 18 * hour), now))
        assertTrue("the run closest to a day", isDue(1, last(now - 22 * hour), now))
        assertFalse(isDue(7, last(now - 6 * 24 * hour), now))
        assertTrue(isDue(7, last(now - 7 * 24 * hour), now))
        assertTrue("the clock was set back", isDue(14, last(now + hour), now))
    }

    @Test fun `a failure makes vicoach due at the next run, however recent the last success`() {
        val now = 1_000_000_000L
        val failed = results(vicoach(now - 2), vicoach(now - 1, SyncOutcome.ERROR))
        assertTrue(isDue(14, failed[SourceId.VICOACH], now))
        assertFalse("but not with manual loading", isDue(0, failed[SourceId.VICOACH], now))
        // Before it got to any service
        val early = SyncReport(now - 1, false, SyncOutcome.HC_UNAVAILABLE)
        val loaded = results(vicoach(now - 2))
        assertTrue(isDue(14, loaded.after(early, setOf(SourceId.VICOACH))[SourceId.VICOACH], now))
        assertFalse("it was left out of that run", isDue(14, loaded.after(early, setOf(SourceId.LANISTA))[SourceId.VICOACH], now))
    }

    @Test fun `a skipped measurement is tried at the next run and then daily`() {
        val hour = 3_600_000L
        val once = results(vicoach(0, skipped = 1))
        assertTrue(isDue(14, once[SourceId.VICOACH], 6 * hour))
        val twice = once.after(vicoach(6 * hour, skipped = 1))
        assertFalse(isDue(14, twice[SourceId.VICOACH], 12 * hour))
        assertTrue(isDue(14, twice[SourceId.VICOACH], 30 * hour))
        assertFalse("all there", isDue(14, twice.after(vicoach(30 * hour))[SourceId.VICOACH], 60 * hour))
    }

    @Test fun `a run without vicoach keeps its last result, also an error`() {
        val lanista = SyncReport(2, true, SyncOutcome.SUCCESS, sources = listOf(SourceReport(SourceId.LANISTA, SyncOutcome.SUCCESS)))
        val all = results(vicoach(1, SyncOutcome.ACCESS_RESTRICTED), lanista)
        assertEquals(SyncOutcome.ACCESS_RESTRICTED, all.getValue(SourceId.VICOACH).report.outcome)
        assertEquals(1L, all.getValue(SourceId.VICOACH).finishedAtEpochMs)
        assertEquals(2L, all.getValue(SourceId.LANISTA).finishedAtEpochMs)
    }

    @Test fun `a source that is left out keeps what it has`() = runTest {
        engine.run(30)
        val before = storage.ledger
        val run = engine.run(30, skip = setOf(SourceId.TECHNOGYM))
        assertEquals(listOf(SourceId.LANISTA), run.sources.map { it.source })
        assertEquals(before.days.filterValues { it.source == SourceId.TECHNOGYM }, storage.ledger.days.filterValues { it.source == SourceId.TECHNOGYM })
    }

    @Test fun `disconnecting can delete the records of one source only`() = runTest {
        engine.run(30)
        engine.purge(SourceId.TECHNOGYM)
        assertEquals(setOf("fake-session-1374", "fake-session-1375"), deletedIds)
        assertEquals(setOf("2026-12-15", "2026-12-10"), storage.ledger.days.keys)
        assertTrue(storage.state.days.isNotEmpty())
    }

    @Test fun `disconnecting deletes nothing at all if a permission is missing`() = runTest {
        engine.run(30)
        health.denied += WeightRecord::class
        val before = storage.state
        assertTrue(runCatching { engine.purge(SourceId.LANISTA, complete = true) }.exceptionOrNull() is DeleteNotAllowedException)
        assertTrue(health.deleted.isEmpty())
        assertEquals(before, storage.state)
    }

    @Test fun `what a failed deletion removed is written again by the next sync`() = runTest {
        engine.run(30)
        health.denied += WeightRecord::class // fails after the sessions are gone
        assertTrue(runCatching { engine.purge(SourceId.LANISTA) }.isFailure)
        assertTrue("lanista-day-2026-12-15" in deletedIds)
        health.denied.clear(); health.upserted.clear()
        engine.run(30)
        assertTrue(sessions().containsAll(listOf("lanista-day-2026-12-15", "lanista-day-2026-12-10")))
        assertTrue(health.upserted.any { it is WeightRecord })
        assertEquals(0, engine.run(30).total!!.daysWritten)
    }

    @Test fun `without weight permission the trainings of all sources are still written, the weight follows later`() = runTest {
        health.denied += WeightRecord::class
        val r = engine.run(30)
        assertNull(r.error)
        assertEquals(4, r.total!!.daysWritten)
        assertTrue(health.upserted.none { it is WeightRecord })
        health.denied.clear()
        assertTrue(engine.run(30).total!!.weightsWritten > 0)
    }

    @Test fun `calorie estimates can be removed without a login`() = runTest {
        engine.run(30, calories = CalorieMode.On(WeightReading(80.0, 0, "x", 0)))
        storage.tokens.clear()
        other.loggedIn = false
        engine.purgeCalories()
        assertEquals(4, health.deleted.count { it.first == ActiveCaloriesBurnedRecord::class })
        assertTrue(storage.states.values.all { it.calories.isEmpty() && it.days.isNotEmpty() })
        assertTrue(storage.ledger.days.values.all { it.calories == null })
    }

    @Test fun `a long run is written in batches, newest first, and goes on where it was stopped`() = runTest {
        val alone = SyncEngine(listOf(other), storage, health, ZoneId.of("Europe/Berlin"), clock)
        other.workouts.clear()
        repeat(2 * SyncEngine.BATCH + 5) { other.workouts["w$it"] = Instant.parse("2026-12-16T07:00:00Z").minusSeconds(it * 43_200L) }
        var fetches = 0
        other.onFetch = { if (++fetches > SyncEngine.BATCH + 1) throw IOException("stopped") }
        assertTrue(alone.run(30).error is IOException)
        assertEquals((0 until SyncEngine.BATCH).map { "w$it" }.toSet(), storage.states.getValue(SourceId.TECHNOGYM).days.keys)

        other.onFetch = {}
        val r = alone.run(30).total!!
        assertEquals(SyncEngine.BATCH + 5, r.daysWritten)
        assertEquals(SyncEngine.BATCH, r.daysUnchanged)
        // A forced run writes each workout once, too
        assertEquals(2 * SyncEngine.BATCH + 5, alone.run(30, force = true).total!!.daysWritten)
        assertTrue(health.deleted.isEmpty())
    }

    @Test fun `only errors that can go away are retried`() {
        assertTrue(IOException().worthRetry(attempt = 10))
        assertTrue(IllegalStateException().worthRetry(attempt = 2))
        assertFalse(IllegalStateException().worthRetry(attempt = 3))
        assertFalse(AuthExpiredException("x").worthRetry(attempt = 0))
        assertFalse(NotLoggedInException().worthRetry(attempt = 0))
    }
}
