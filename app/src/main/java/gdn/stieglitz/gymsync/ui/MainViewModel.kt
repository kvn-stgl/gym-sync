package gdn.stieglitz.gymsync.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import gdn.stieglitz.gymsync.container
import gdn.stieglitz.gymsync.data.AppStore
import gdn.stieglitz.gymsync.data.Appearance
import gdn.stieglitz.gymsync.data.DebugCategory
import gdn.stieglitz.gymsync.data.DuplicateChoice
import gdn.stieglitz.gymsync.data.LanistaApi
import gdn.stieglitz.gymsync.data.ThemeMode
import gdn.stieglitz.gymsync.data.Ledger
import gdn.stieglitz.gymsync.data.ServiceState
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.TechnogymCredentials
import gdn.stieglitz.gymsync.data.WeightReading
import gdn.stieglitz.gymsync.sync.CalorieMode
import gdn.stieglitz.gymsync.sync.HealthConnectGateway
import gdn.stieglitz.gymsync.sync.SourcePermissions
import gdn.stieglitz.gymsync.sync.VicoachSource
import gdn.stieglitz.gymsync.sync.oldAppInstalled
import gdn.stieglitz.gymsync.sync.SyncScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container

    val windowDays = c.store.windowDays.stateIn(viewModelScope, SharingStarted.Eagerly, 30)
    val vicoachLoadDays = c.store.vicoachLoadDays.stateIn(viewModelScope, SharingStarted.Eagerly, AppStore.DEFAULT_LOAD_DAYS)
    val measurementDays = c.store.measurementDays.stateIn(viewModelScope, SharingStarted.Eagerly, AppStore.ALL_MEASUREMENTS)
    val lastReport = c.store.lastReport.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val debugMode = c.store.debugMode.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val estimateCalories = c.store.estimateCalories.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val cachedWeight = c.store.cachedWeight.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /**
     * Users who already had data when the app started (updated from a version without the
     * guide) count as onboarded. Decided once at start, so a sync during the guide or a later
     * purge does not change it.
     */
    private val hadDataAtStart = c.ledgerStore.flow.value.days.isNotEmpty()

    /** null until read; the guide shows while this is false (see MainActivity) */
    val onboardingDone: StateFlow<Boolean?> = c.store.onboardingDone.map { it || hadDataAtStart }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** null until read, so the first frame does not flash the wrong theme */
    val appearance: StateFlow<Appearance?> = c.store.appearance.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _weight = MutableStateFlow<WeightState>(WeightState.Unknown)
    /** What Health Connect currently returns as body weight (only with read permission) */
    val weight = _weight.asStateFlow()
    private val _weightReadGranted = MutableStateFlow(false)
    val weightReadGranted = _weightReadGranted.asStateFlow()
    private val _calorieGranted = MutableStateFlow(false)
    val calorieGranted = _calorieGranted.asStateFlow()
    /** Measurements of a service that is no longer connected vanish at once, not only after a running sync */
    val ledger: StateFlow<Ledger> = combine(c.ledgerStore.flow, c.store.services) { ledger, states ->
        ledger.copy(measurements = ledger.measurements.filterValues { states[it.source] != ServiceState.NOT_CONNECTED })
    }.stateIn(viewModelScope, SharingStarted.Eagerly, c.ledgerStore.flow.value.copy(measurements = emptyMap()))
    val debugEntries = c.debugLog.entries

    /** null if this build does not look for updates */
    val updateHints: StateFlow<Boolean?> = c.store.updates.map { state -> state.enabled.takeIf { c.releasedVersion != null } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** Version of a newer release to point out */
    val update: StateFlow<String?> = c.store.updates.map { state -> c.releasedVersion?.let(state::hint) }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private var updateCheck: Job? = null

    /** Looks for a newer release if the last look is a day old. Without a connection it tries again next time. */
    fun checkForUpdate() {
        if (c.releasedVersion == null || updateCheck?.isActive == true) return
        updateCheck = viewModelScope.launch {
            if (!c.store.updates.first().isDue(System.currentTimeMillis())) return@launch
            try {
                c.store.saveUpdateCheck(System.currentTimeMillis(), c.releases.latest())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.debugLog.log(DebugCategory.HTTP, "Latest release not read: ${e.javaClass.simpleName}", error = true)
            }
        }
    }
    fun setUpdateHints(on: Boolean) = viewModelScope.launch { c.store.setUpdateHints(on) }
    fun dismissUpdate(version: String) = viewModelScope.launch { c.store.dismissUpdate(version) }

    val syncRunning: StateFlow<Boolean> = SyncScheduler.nowState(app)
        .map { infos -> infos.any { it.state == WorkInfo.State.RUNNING || it.state == WorkInfo.State.ENQUEUED } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** Asked for but not started: there is no connection, or a failed run waits for its next try */
    val syncWaiting: StateFlow<Boolean> = SyncScheduler.nowState(app)
        .map { infos -> infos.any { it.state == WorkInfo.State.ENQUEUED } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** Waiting for its next try, and [lastReport] tells how the last one went */
    val syncRetrying: StateFlow<Boolean> = combine(SyncScheduler.nowState(app), c.store.lastReport) { infos, report ->
        report?.workId != null && infos.any { it.state == WorkInfo.State.ENQUEUED && it.id.toString() == report.workId }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    val nextAutoSyncMs: StateFlow<Long?> = SyncScheduler.periodicState(app)
        .map { infos -> infos.firstOrNull { it.state == WorkInfo.State.ENQUEUED }?.nextScheduleTimeMillis }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _availability = MutableStateFlow(c.health.availability())
    val availability = _availability.asStateFlow()
    private val _oldApp = MutableStateFlow(false)
    /** Lanista Sync, the app before its rename, is still installed */
    val oldApp = _oldApp.asStateFlow()
    private val granted = MutableStateFlow<Set<String>>(emptySet())
    /** What the connected services cannot do without; before the first one, what trainings need */
    val permissionsOk = combine(c.store.services, granted) { states, granted ->
        val connected = states.filterValues { it == ServiceState.CONNECTED }.keys
        if (connected.isEmpty()) granted.containsAll(SourcePermissions.requested(emptySet()))
        else SourcePermissions.blocked(connected, granted).isEmpty()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** At least one service can be synced, even if another lacks permissions */
    val canSync = combine(c.store.services, granted) { states, granted ->
        val connected = states.filterValues { it == ServiceState.CONNECTED }.keys
        (connected - SourcePermissions.blocked(connected, granted)).isNotEmpty()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    /** null until read */
    val services: StateFlow<Map<SourceId, ServiceUi>?> = combine(c.store.services, c.store.results, granted, _availability) { states, results, granted, availability ->
        states.mapValues { (source, state) ->
            val last = results[source]
            ServiceUi(state, last?.report, last?.finishedAtEpochMs,
                permissionsMissing = availability == HealthConnectGateway.Availability.AVAILABLE && !granted.containsAll(SourcePermissions.requested(setOf(source))))
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _loginState = MutableStateFlow<LoginState>(LoginState.Idle)
    val loginState = _loginState.asStateFlow()

    private val _preview = MutableStateFlow<PreviewState>(PreviewState.None)
    val preview = _preview.asStateFlow()

    init {
        refreshHealth()
        // Checks the stored tokens; an unusable one is removed, and the service asks for a new login
        viewModelScope.launch { SourceId.entries.forEach { c.store.token(it) } }
        // Store it, so the decision holds after a purge empties the ledger
        if (hadDataAtStart) viewModelScope.launch { c.store.setOnboardingDone() }
    }

    /** Reads the permissions again; [thenSync] starts a sync if they are sufficient. */
    fun refreshHealth(thenSync: Boolean = false) {
        _availability.value = c.health.availability()
        _oldApp.value = oldAppInstalled(getApplication())
        if (_availability.value == HealthConnectGateway.Availability.AVAILABLE) {
            viewModelScope.launch {
                val granted = runCatching { c.health.granted() }.getOrDefault(emptySet())
                this@MainViewModel.granted.value = granted
                val connected = c.store.connected()
                if (thenSync && (connected - SourcePermissions.blocked(connected, granted)).isNotEmpty()) syncNow()
                _calorieGranted.value = granted.containsAll(HealthConnectGateway.CALORIE_PERMISSIONS)
                // Show the weight as soon as reading is allowed, even without the calorie estimate
                _weightReadGranted.value = HealthConnectGateway.READ_WEIGHT in granted
                if (_weightReadGranted.value) refreshWeight()
            }
        }
    }

    fun needsPermissions(wanted: Set<String>): Boolean =
        availability.value == HealthConnectGateway.Availability.AVAILABLE && !granted.value.containsAll(wanted)

    private var loginJob: Job? = null

    /** On success the service shows up as connected in [services]. */
    fun login(source: SourceId, email: String, password: String, studioId: Int?) {
        _loginState.value = LoginState.Running
        loginJob = viewModelScope.launch {
            _loginState.value = try {
                val stored = when (source) {
                    SourceId.LANISTA -> c.lanista.login(email.trim(), password, studioId)
                    // Its token lasts one hour, so the credentials are kept instead (with the user's consent)
                    SourceId.TECHNOGYM -> TechnogymCredentials(email.trim(), password).let {
                        c.technogym.login(it)
                        LanistaApi.json.encodeToString(it)
                    }
                    SourceId.VICOACH -> VicoachSource.encode(c.vicoach.login(email.trim(), password))
                }
                c.store.saveToken(source, stored)
                LoginState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                LoginState.Error(e)
            }
        }
    }

    /** The login form was closed. */
    fun cancelLogin() {
        loginJob?.cancel()
        _loginState.value = LoginState.Idle
    }

    fun disconnect(source: SourceId, deleteData: Boolean) { c.disconnect(source, deleteData) }
    val disconnectFailed = c.disconnectFailed
    fun disconnectFailedSeen() = c.disconnectFailedSeen()

    val duplicateChoices = c.store.duplicateChoices.stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())
    /** [id]: the workout that yields, see Duplicates. The sync that starts right away applies it. */
    fun setDuplicateChoice(id: String, choice: DuplicateChoice) = viewModelScope.launch {
        c.store.setDuplicateChoice(id, choice)
        syncNow()
    }

    fun setWindow(days: Int) = viewModelScope.launch { c.store.setWindowDays(days) }
    fun setVicoachLoadDays(days: Int) = viewModelScope.launch { c.store.setVicoachLoadDays(days) }
    fun setMeasurementDays(days: Int) = viewModelScope.launch { c.store.setMeasurementDays(days) }
    fun setDebugMode(on: Boolean) = viewModelScope.launch { c.store.setDebugMode(on) }
    /** Ends the first-run guide; [startSync] runs the first sync right away. */
    fun finishOnboarding(startSync: Boolean) = viewModelScope.launch {
        c.store.setOnboardingDone()
        if (startSync) syncNow()
    }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { c.store.setThemeMode(mode) }
    fun setDynamicColor(on: Boolean) = viewModelScope.launch { c.store.setDynamicColor(on) }
    /** Reads the weight in the foreground and caches it for background runs. */
    fun refreshWeight() = viewModelScope.launch {
        _weight.value = WeightState.Loading
        _weight.value = try {
            val w = c.health.latestWeight()
            c.store.saveCachedWeight(w)
            if (w == null) WeightState.None else WeightState.Found(w)
        } catch (e: Exception) {
            WeightState.Error(e)
        }
    }

    /** Sync once after toggling so calories get written or removed. */
    fun setEstimateCalories(on: Boolean) = viewModelScope.launch {
        c.store.setEstimateCalories(on)
        if (on) refreshWeight()
        // A sync only gets to the services that are still connected
        else c.removeCalorieEstimates()
        if (canSync.value) SyncScheduler.syncNow(getApplication(), false)
    }

    fun backgroundReadSupported(): Boolean = runCatching { c.health.backgroundReadSupported() }.getOrDefault(false)

    private fun calorieMode(): CalorieMode = if (!estimateCalories.value) CalorieMode.Off
        else CalorieMode.On((weight.value as? WeightState.Found)?.reading ?: cachedWeight.value)

    fun syncNow(force: Boolean = false) = SyncScheduler.syncNow(getApplication(), force)

    /** Loads every body measurement of the chosen period again, also those that are already stored. Trainings are only synced as usual. */
    fun reloadMeasurements() = SyncScheduler.syncNow(getApplication(), force = true, only = SourceId.VICOACH)

    /** Reads the services and shows what would be written. Writes nothing to Health Connect. */
    fun runPreview() {
        _preview.value = PreviewState.Loading
        viewModelScope.launch {
            _preview.value = try {
                val r = c.engine().run(windowDays.value, dryRun = true, calories = calorieMode(), measurementDays = measurementDays.value)
                // Show what is there; an error only counts if no source could be read
                r.total?.let { PreviewState.Ready(it.preview ?: Ledger(), it.requests) } ?: r.sources.first { it.error != null }.let { PreviewState.Error(checkNotNull(it.error), it.source) }
            } catch (e: Exception) {
                PreviewState.Error(e)
            }
        }
    }

    fun clearPreview() { _preview.value = PreviewState.None }

    // ---- Developer mode ----
    suspend fun tokenClaims(): Map<String, String> = c.store.token(SourceId.LANISTA)?.let(LanistaApi::jwtClaims).orEmpty()
    suspend fun tokenLength(): Int = c.store.token(SourceId.LANISTA)?.length ?: 0
    suspend fun rawSyncState(): String = c.store.rawState()
    fun clearDebugLog() = c.debugLog.clear()
    fun exportDebugLog(): String = c.debugLog.export()
    /** Removes all own records from Health Connect and clears state and ledger. */
    fun resetSyncState() = viewModelScope.launch {
        // Before, in case the app is closed meanwhile, and after, in case a sync was still running
        c.store.forgetResults()
        runCatching { c.engine().purge() }.onFailure {
            c.debugLog.log(DebugCategory.HEALTH, "Reset failed: ${it.javaClass.simpleName}", it.message, error = true)
        }
        c.store.forgetResults()
    }
}

sealed interface LoginState {
    data object Idle : LoginState
    data object Running : LoginState
    data class Error(val error: Throwable) : LoginState
}

sealed interface WeightState {
    data object Unknown : WeightState
    data object Loading : WeightState
    data object None : WeightState
    data class Found(val reading: WeightReading) : WeightState
    data class Error(val error: Throwable) : WeightState
}

sealed interface PreviewState {
    data object None : PreviewState
    data object Loading : PreviewState
    data class Ready(val ledger: Ledger, val requests: Int) : PreviewState
    /** [source]: the service that failed */
    data class Error(val error: Throwable, val source: SourceId = SourceId.LANISTA) : PreviewState
}
