package gdn.stieglitz.gymsync.ui

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import gdn.stieglitz.gymsync.data.AuthExpiredException
import gdn.stieglitz.gymsync.data.DuplicateChoice
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.data.ServiceState
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.SourceReport
import gdn.stieglitz.gymsync.data.SyncCounts
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.data.ThemeMode
import gdn.stieglitz.gymsync.sync.HealthConnectGateway
import gdn.stieglitz.gymsync.ui.theme.GymSyncTheme
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale
import java.util.TimeZone

/**
 * Screenshots of the screens with [SampleData], in light and dark.
 *
 *   ./gradlew recordRoborazziDebug   # update the reference images in src/test/screenshots
 *   ./gradlew verifyRoborazziDebug   # compare (CI)
 */
@OptIn(ExperimentalRoborazziApi::class)
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Plain Application: GymSyncApp would schedule WorkManager, which screenshots do not need
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class ScreenshotTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun fixedEnvironment() {
        // Dates and "12 minutes ago" must not depend on the machine running the test
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        Locale.setDefault(Locale.ENGLISH)
    }

    private fun shot(name: String, mode: ThemeMode = ThemeMode.LIGHT, before: () -> Unit = {}, content: @Composable () -> Unit) {
        compose.setContent {
            CompositionLocalProvider(LocalStillIllustrations provides true) {
                GymSyncTheme(mode = mode) {
                    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) { content() }
                }
            }
        }
        compose.waitForIdle()
        before()
        capture(name)
    }

    private fun capture(name: String) {
        compose.waitForIdle()
        // References are recorded on macOS and verified on Linux in CI; anti-aliasing differs a
        // little between the two, so a change below 1 % of the pixels is not a failure.
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/$name.png",
            roborazziOptions = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)),
        )
    }

    private fun overview(running: Boolean = false, ready: Boolean = true) = SampleData.overview(running, ready)

    @Test
    fun overviewLight() = shot("overview_light") { OverviewContent(overview(), OverviewActions()) }

    @Test
    fun overviewDark() = shot("overview_dark", ThemeMode.DARK) { OverviewContent(overview(), OverviewActions()) }

    @Test
    fun overviewSetup() = shot("overview_setup") {
        OverviewContent(overview(ready = false).copy(report = null, ledger = gdn.stieglitz.gymsync.data.Ledger()), OverviewActions())
    }

    @Test
    @Config(qualifiers = "+de")
    fun overviewGerman() {
        Locale.setDefault(Locale.GERMAN)
        shot("overview_de") { OverviewContent(overview(), OverviewActions()) }
    }

    @Test
    fun login() = shot("login") { LoginContent(SourceId.LANISTA, LoginState.Idle) { _, _, _, _ -> } }

    @Test
    fun loginTechnogym() = shot("login_technogym", ThemeMode.DARK) { LoginContent(SourceId.TECHNOGYM, LoginState.Error(AuthExpiredException("x"))) { _, _, _, _ -> } }

    private fun onboarding(page: Int, granted: Boolean = false, vararg connected: SourceId) = @Composable {
        OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, granted,
            SourceId.entries.associateWith { if (it in connected) ServiceState.CONNECTED else ServiceState.NOT_CONNECTED },
            onConnect = {}, onGrantPermissions = {}, onFinish = {}, initialPage = page)
    }

    @Test
    fun onboardingWelcome() = shot("onboarding_1", content = onboarding(0))

    @Test
    fun onboardingHealthConnect() = shot("onboarding_4", content = onboarding(4, false, SourceId.TECHNOGYM))

    @Test
    fun onboardingReady() = shot("onboarding_5", ThemeMode.DARK, content = onboarding(5, true, *SourceId.entries.toTypedArray()))

    @Test
    fun onboardingServiceConnected() = shot("onboarding_2", content = onboarding(1, false, SourceId.LANISTA))

    @Test
    @Config(qualifiers = "+de")
    fun onboardingServiceOpen() = shot("onboarding_3", content = onboarding(2))

    @Test
    fun onboardingNothingConnected() = shot("onboarding_5_none", content = onboarding(5))

    @Test
    fun overviewNoService() = shot("overview_no_service") {
        OverviewContent(overview().copy(report = null, ledger = gdn.stieglitz.gymsync.data.Ledger(),
            services = SourceId.entries.associateWith { ServiceState.NOT_CONNECTED }), OverviewActions())
    }

    @Test
    fun overviewLoginNeeded() = shot("overview_login_needed") {
        OverviewContent(overview().copy(services = mapOf(SourceId.LANISTA to ServiceState.CONNECTED, SourceId.TECHNOGYM to ServiceState.LOGIN_NEEDED)), OverviewActions())
    }

    @Test
    fun serviceDetail() = shot("service_detail") {
        ServiceDetail(SourceId.TECHNOGYM, ServiceUi(ServiceState.CONNECTED, SourceReport(SourceId.TECHNOGYM, SyncOutcome.SUCCESS, SampleData.report.counts),
            SampleData.report.finishedAtEpochMs, permissionsMissing = true), ServiceActions()) {}
    }

    // ---- Body measurements ----

    private val bodyUi = BodyUi(BodySamples.all, ServiceUi(ServiceState.CONNECTED,
        SourceReport(SourceId.VICOACH, SyncOutcome.SUCCESS, SyncCounts(0, 0, 0, 0, 0, 0, measurementsWritten = 3)), SampleData.report.finishedAtEpochMs))

    @Test
    fun bodyList() = shot("body_list") { BodyContent(bodyUi, BodyActions()) }

    @Test
    @Config(qualifiers = "+de")
    fun bodyListGerman() {
        Locale.setDefault(Locale.GERMAN)
        shot("body_list_de_dark", ThemeMode.DARK) { BodyContent(bodyUi, BodyActions()) }
    }

    /** Every tab as a whole, tall enough that nothing scrolls. Each opens what is closed at first. */
    private fun measurement(name: String, tabs: List<String>, open: List<String>, mode: ThemeMode = ThemeMode.LIGHT, m: gdn.stieglitz.gymsync.data.LedgerMeasurement = BodySamples.latest) {
        val names = listOf("overview", "body", "metabolism", "heart").map { "${name}_$it" }
        fun open() = open.forEach { title -> compose.onAllNodesWithText(title).run { if (fetchSemanticsNodes().isNotEmpty()) onFirst().performClick() } }
        shot(names[0], mode, before = ::open) { MeasurementContent(m, BodySamples.all, now = java.time.Instant.ofEpochMilli(SampleData.nowMs)) }
        for (i in 1..3) {
            tab(tabs[i])
            compose.waitForIdle()
            open()
            capture(names[i])
        }
    }

    /** Without a touch, whose ripple would be in the picture */
    private fun tab(name: String) { compose.onNodeWithText(name).performSemanticsAction(SemanticsActions.OnClick) }

    private val german = listOf("Überblick", "Körper", "Stoffwechsel", "Herz")
    private val germanClosed = listOf("Biologisches Alter", "Trainingsbereiche", "Empfehlungen")

    /** What a phone shows without scrolling */
    @Test
    fun measurementLight() = shot("measurement") { MeasurementContent(BodySamples.latest, BodySamples.all, now = java.time.Instant.ofEpochMilli(SampleData.nowMs)) }

    @Test
    @Config(qualifiers = "+h2800dp-xhdpi")
    fun measurementDarkOpen() = measurement("measurement_dark", listOf("Overview", "Body", "Metabolism", "Heart"),
        listOf("Biological age", "Training zones", "Recommendations"), ThemeMode.DARK, BodySamples.first)

    @Test
    @Config(qualifiers = "+de-h2800dp-xhdpi")
    fun measurementGermanOpen() {
        Locale.setDefault(Locale.GERMAN)
        measurement("measurement_de", german, germanClosed, m = BodySamples.before)
    }

    @Test
    @Config(qualifiers = "+de-w320dp-h6000dp-xhdpi", fontScale = 1.8f)
    fun measurementLargeType() {
        Locale.setDefault(Locale.GERMAN)
        measurement("measurement_large_type_de", german, germanClosed)
    }

    /** A region and a share that are missing, and a region chosen in the figure */
    @Test
    @Config(qualifiers = "+h2800dp-xhdpi")
    fun measurementMissingValues() {
        val m = BodySamples.latest.let {
            it.copy(muscleParts = it.muscleParts - gdn.stieglitz.gymsync.data.BodyPart.LEFT_ARM,
                composition = it.composition - gdn.stieglitz.gymsync.data.TissueKind.FAT_RESERVE, oxygenPercent = null)
        }
        shot("measurement_missing_body", before = {
            tab("Body")
            compose.waitForIdle()
            compose.onNode(androidx.compose.ui.test.hasContentDescription("seen from the front", substring = true))
                .performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.39f, height * 0.7f)) }
            compose.onNodeWithTag("composition").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.75f, height / 2f)) }
        }) { MeasurementContent(m, BodySamples.all, now = java.time.Instant.ofEpochMilli(SampleData.nowMs)) }
        tab("Metabolism")
        compose.waitForIdle()
        compose.onNodeWithText("Outside the cells").performClick()
        compose.onNode(androidx.compose.ui.test.hasContentDescription("What does this mean? Cell fitness")).performClick()
        compose.onAllNodesWithTag("scale")[1].performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.8f, height / 2f)) }
        capture("measurement_missing_metabolism")
    }

    @Test
    fun loginVicoach() = shot("login_vicoach") { LoginContent(SourceId.VICOACH, LoginState.Idle) { _, _, _, _ -> } }

    @Test
    fun onboardingVicoach() = shot("onboarding_3_vicoach", content = onboarding(3))

    private fun settings(debug: Boolean = false, calories: Boolean = false) = SettingsUi(
        services = SampleData.services,
        windowDays = 30,
        availability = HealthConnectGateway.Availability.AVAILABLE,
        permissionsOk = true,
        running = false,
        appearance = gdn.stieglitz.gymsync.data.Appearance(),
        debugMode = debug,
        calories = CaloriesUi(calories, granted = true, weight = WeightState.Found(SampleData.weight), cached = null),
        versionName = "1.0.0",
        updateHints = true,
        dynamicColorSupported = true,
    )

    @Test
    fun settingsLight() = shot("settings") { SettingsContent(settings(), SettingsActions()) }

    @Test
    @Config(qualifiers = "+h1500dp") // tall enough for the whole list, down to the developer section
    fun settingsDark() = shot("settings_dark", ThemeMode.DARK) { SettingsContent(settings(debug = true), SettingsActions()) }

    @Test
    @Config(qualifiers = "+de")
    fun settingsGerman() {
        Locale.setDefault(Locale.GERMAN)
        shot("settings_de") { SettingsContent(settings(calories = true), SettingsActions()) }
    }

    @Test
    @Config(qualifiers = "+de-h1100dp")
    fun settingsVicoach() {
        Locale.setDefault(Locale.GERMAN)
        val ui = settings()
        shot("settings_vicoach_de") { SettingsContent(ui.copy(services = ui.services + (SourceId.VICOACH to ServiceUi(ServiceState.CONNECTED, syncedAtMs = SampleData.report.finishedAtEpochMs))), SettingsActions()) }
    }

    @Test
    fun trainings() = shot("trainings") {
        TrainingsContent(SampleData.ledger, debugMode = false)
    }

    /** A Lanista training that is also in Technogym */
    private val lanista = SampleData.day(2, LedgerStatus.DUPLICATE)
    private val duplicate = DuplicateUi(lanista.id, SourceId.TECHNOGYM, SourceId.LANISTA, DuplicateChoice.PREFERRED)

    @Test
    fun dayDuplicate() = shot("day_duplicate") { DayDetail(lanista, debugMode = false, duplicate) }

    @Test
    @Config(qualifiers = "+de")
    fun dayDuplicateDisconnected() = shot("day_duplicate_de_dark", ThemeMode.DARK) { DayDetail(lanista, debugMode = false, duplicate.copy(otherAvailable = false)) }

    @Test
    fun trainingsEmpty() = shot("trainings_empty", ThemeMode.DARK) {
        TrainingsContent(gdn.stieglitz.gymsync.data.Ledger(), debugMode = false)
    }

    @Test
    fun trainingsBothServices() = shot("trainings_both") { TrainingsContent(SampleData.bothLedger, debugMode = false) }

    @Test
    @Config(qualifiers = "+de")
    fun trainingsEndurance() {
        Locale.setDefault(Locale.GERMAN)
        shot("trainings_endurance_de_dark", ThemeMode.DARK) { TrainingsContent(SampleData.bothLedger, debugMode = false, initialFilter = WorkoutKind.ENDURANCE) }
    }

    @Test
    fun dayTechnogym() = shot("day_technogym") { DayDetail(SampleData.technogym(0, strength = true), debugMode = false) }

    @Test
    @Config(qualifiers = "+de-h1300dp") // tall enough for the opened Health Connect part
    fun dayTechnogymStored() {
        Locale.setDefault(Locale.GERMAN)
        shot("day_technogym_stored_de_dark", ThemeMode.DARK) { DayDetail(SampleData.technogym(0, strength = true), debugMode = false, showStored = true) }
    }

    @Test
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    fun preview() = shot("preview") {
        // On the background of the sheet it is shown in
        Surface(color = androidx.compose.material3.BottomSheetDefaults.ContainerColor) { PreviewContent(PreviewState.Ready(gdn.stieglitz.gymsync.data.Ledger(
            listOf(SampleData.technogym(0, true, LedgerStatus.PREVIEW), SampleData.day(2, LedgerStatus.PREVIEW)).associateBy { it.id }, SampleData.ledger.weights), 7), debugMode = false, onRun = {}, onClear = {}) }
    }

    @Test
    fun overviewBothServices() = shot("overview_both") {
        val counts = SampleData.report.counts
        OverviewContent(overview().copy(
            ledger = SampleData.bothLedger, services = SourceId.entries.associateWith { ServiceState.CONNECTED },
            report = SampleData.report.copy(ok = false, outcome = SyncOutcome.NETWORK_ERROR, sources = listOf(
                SourceReport(SourceId.LANISTA, SyncOutcome.SUCCESS, counts?.copy(daysDeleted = 1, daysSkipped = 2)),
                SourceReport(SourceId.TECHNOGYM, SyncOutcome.NETWORK_ERROR, detail = "timeout"))),
        ), OverviewActions())
    }

    @Test
    @Config(qualifiers = "+de")
    fun overviewUpdate() = shot("overview_update_de") { OverviewContent(SampleData.overview().copy(update = "1.1.0"), OverviewActions()) }

    @Test
    @Config(qualifiers = "+de")
    fun overviewOldApp() {
        Locale.setDefault(Locale.GERMAN)
        shot("overview_old_app_de") { OverviewContent(overview().copy(oldApp = true), OverviewActions()) }
    }

    @Test
    fun onboardingOldApp() = shot("onboarding_5_old_app", ThemeMode.DARK) {
        OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true,
            services = SourceId.entries.associateWith { ServiceState.CONNECTED },
            onConnect = {}, onGrantPermissions = {}, onFinish = {}, initialPage = 5, oldApp = true)
    }
}
