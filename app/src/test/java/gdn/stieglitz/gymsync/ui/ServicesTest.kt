package gdn.stieglitz.gymsync.ui

import android.content.pm.PackageManager
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.gymsync.data.ServiceState
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.sync.HealthConnectGateway
import gdn.stieglitz.gymsync.sync.SourcePermissions
import gdn.stieglitz.gymsync.technogymCulture
import gdn.stieglitz.gymsync.ui.theme.GymSyncTheme
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp", application = android.app.Application::class)
class ServicesTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun english() = Locale.setDefault(Locale.ENGLISH)

    private fun loginForm(source: SourceId) {
        compose.setContent { GymSyncTheme { LoginContent(source, LoginState.Idle) { _, _, _, _ -> } } }
        compose.onNodeWithText("Email").performTextInput("me@example.org")
        compose.onNodeWithText("Password").performTextInput("secret")
    }
    private val connect get() = compose.onNode(hasText("Connect") and hasClickAction())

    @Test
    fun `Technogym needs the consent to keep the password`() {
        loginForm(SourceId.TECHNOGYM)
        connect.assertIsNotEnabled()
        compose.onNode(hasText("Keep my password on this device") and isToggleable()).performClick()
        connect.assertIsEnabled()
    }

    @Test
    fun `Lanista does not ask to keep the password`() {
        loginForm(SourceId.LANISTA)
        compose.onNodeWithText("Keep my password on this device").assertDoesNotExist()
        connect.assertIsEnabled()
    }

    @Test
    fun `vicoach says that it is unofficial and never keeps the password`() {
        loginForm(SourceId.VICOACH)
        compose.onNodeWithText("This connection is unofficial", substring = true).assertExists()
        compose.onNodeWithText("Keep my password on this device").assertDoesNotExist()
        connect.assertIsEnabled()
    }

    @Test
    fun `disconnecting keeps the data unless chosen otherwise`() {
        val calls = mutableListOf<Pair<SourceId, Boolean>>()
        compose.setContent {
            GymSyncTheme {
                ServiceDetail(SourceId.TECHNOGYM, ServiceUi(ServiceState.CONNECTED), ServiceActions(onDisconnect = { s, d -> calls += s to d })) {}
            }
        }
        val confirm = hasText("Disconnect") and hasClickAction() and hasAnyAncestor(isDialog())
        compose.onNode(hasText("Disconnect") and hasClickAction()).performClick()
        compose.onNode(hasText("Keep them")).assertIsSelected()
        compose.onNode(confirm).performClick()
        compose.onNode(hasText("Disconnect") and hasClickAction()).performClick()
        compose.onNode(hasText("Delete them too")).performClick()
        compose.onNode(confirm).performClick()
        assertEquals(listOf(SourceId.TECHNOGYM to false, SourceId.TECHNOGYM to true), calls)
    }

    @Test
    fun `the guide can be finished without any service and then starts no sync`() {
        val finished = mutableListOf<Boolean>()
        compose.setContent {
            GymSyncTheme {
                OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true,
                    SourceId.entries.associateWith { ServiceState.NOT_CONNECTED }, onConnect = {}, onGrantPermissions = {}, onFinish = { finished += it })
            }
        }
        for (label in listOf("Next", "Continue without", "Continue without", "Continue without", "Next", "Done")) {
            compose.onNode(hasText(label) and hasClickAction()).performClick()
            compose.waitForIdle()
        }
        assertEquals(listOf(false), finished)
    }

    @Test
    fun `the hint at a new version can be closed and switched off`() {
        val closed = mutableListOf<String>()
        var update by androidx.compose.runtime.mutableStateOf<String?>("9.9.9")
        compose.setContent { GymSyncTheme { OverviewContent(SampleData.overview().copy(update = update), OverviewActions(onDismissUpdate = { closed += it; update = null })) } }
        compose.onNodeWithText("Version 9.9.9 is available").performScrollTo().assertExists()
        compose.onNodeWithText("Not this version").performScrollTo().performClick()
        assertEquals(listOf("9.9.9"), closed)
        compose.onNodeWithText("Open the release").assertDoesNotExist()
    }

    @Test
    fun `looking for new versions is a setting, but not in test builds`() {
        var ui by androidx.compose.runtime.mutableStateOf(SettingsUi(
            emptyMap(), 30, HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true, running = false,
            appearance = gdn.stieglitz.gymsync.data.Appearance(), debugMode = false,
            calories = CaloriesUi(false, granted = true, weight = WeightState.Unknown, cached = null), versionName = "1", updateHints = true,
        ))
        compose.setContent { GymSyncTheme { SettingsContent(ui, SettingsActions(onUpdateHints = { ui = ui.copy(updateHints = it) })) } }
        compose.onNode(hasText("Point out new versions") and isToggleable()).performScrollTo().performClick()
        assertEquals(false, ui.updateHints)
        ui = ui.copy(updateHints = null)
        compose.onNodeWithText("Point out new versions").assertDoesNotExist()
    }

    @Test
    fun `how often and how far back vicoach is loaded can be chosen once it is connected`() {
        var ui by androidx.compose.runtime.mutableStateOf(SettingsUi(
            mapOf(SourceId.LANISTA to ServiceUi(ServiceState.CONNECTED), SourceId.VICOACH to ServiceUi()),
            30, HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true, running = false,
            appearance = gdn.stieglitz.gymsync.data.Appearance(), debugMode = false,
            calories = CaloriesUi(false, granted = true, weight = WeightState.Unknown, cached = null), versionName = "1",
        ))
        compose.setContent { GymSyncTheme { SettingsContent(ui, SettingsActions(onVicoachLoadDays = { ui = ui.copy(vicoachLoadDays = it) }, onMeasurementDays = { ui = ui.copy(measurementDays = it) })) } }
        compose.onNodeWithText("Load body measurements from vicoach").assertDoesNotExist()
        ui = ui.copy(services = ui.services + (SourceId.VICOACH to ServiceUi(ServiceState.CONNECTED)))
        compose.onNodeWithText("Daily").performScrollTo().assertIsSelected()
        compose.onNodeWithText("Weekly").performScrollTo().performClick()
        assertEquals(7, ui.vicoachLoadDays)
        compose.onNodeWithText("Manually").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithText("Only when you start a sync yourself", substring = true).assertExists()
        compose.onNodeWithText("All").performScrollTo().assertIsSelected()
        compose.onNodeWithText("2 years").performScrollTo().performClick().assertIsSelected()
        assertEquals(730, ui.measurementDays)
    }

    @Test
    fun `a service that needs a new login opens its details, a new one the login`() {
        val logins = mutableListOf<SourceId>()
        compose.setContent {
            GymSyncTheme {
                SettingsContent(
                    SettingsUi(
                        mapOf(SourceId.LANISTA to ServiceUi(ServiceState.LOGIN_NEEDED), SourceId.TECHNOGYM to ServiceUi()),
                        30, HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true, running = false,
                        appearance = gdn.stieglitz.gymsync.data.Appearance(), debugMode = false,
                        calories = CaloriesUi(false, granted = true, weight = WeightState.Unknown, cached = null), versionName = "1",
                    ),
                    SettingsActions(service = ServiceActions(onLogin = { logins += it })),
                )
            }
        }
        compose.onNodeWithText("Technogym").performClick()
        assertEquals(listOf(SourceId.TECHNOGYM), logins)
        compose.onNodeWithText("Lanista").performClick()
        compose.onNodeWithText("Log in again").performScrollTo().performClick()
        assertEquals(listOf(SourceId.TECHNOGYM, SourceId.LANISTA), logins)
    }

    @Test
    fun `every permission the app asks for is declared, and only the needed ones are asked for`() {
        val ctx = ApplicationProvider.getApplicationContext<android.app.Application>()
        val declared = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
        val all = SourcePermissions.requested(SourceId.entries.toSet())
        assertTrue("missing in the manifest: ${all - declared}", declared.containsAll(all))
        assertEquals(setOf("WRITE_EXERCISE", "WRITE_DISTANCE", "WRITE_WEIGHT"),
            SourcePermissions.requested(setOf(SourceId.LANISTA)).map { it.substringAfterLast('.') }.toSet())
        assertEquals(setOf("WRITE_WEIGHT", "WRITE_BODY_FAT", "WRITE_BODY_WATER_MASS", "WRITE_LEAN_BODY_MASS", "WRITE_HEART_RATE_VARIABILITY", "WRITE_HEART_RATE", "WRITE_OXYGEN_SATURATION"),
            SourcePermissions.requested(setOf(SourceId.VICOACH)).map { it.substringAfterLast('.') }.toSet())
        assertTrue(SourcePermissions.requested(setOf(SourceId.TECHNOGYM)).none { "WEIGHT" in it || "READ" in it })
    }

    @Test
    fun `the last page of the guide promises only what the services have`() {
        compose.setContent {
            GymSyncTheme {
                OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true,
                    mapOf(SourceId.VICOACH to ServiceState.CONNECTED), onConnect = {}, onGrantPermissions = {}, onFinish = {}, initialPage = 5)
            }
        }
        compose.onNodeWithText("all your body measurements", substring = true).assertExists()
        compose.onNodeWithText("your recent trainings", substring = true).assertDoesNotExist()
    }

    @Test
    fun `the guide still offers permissions when a service was connected after granting`() {
        var asked = 0
        compose.setContent {
            GymSyncTheme {
                OnboardingContent(HealthConnectGateway.Availability.AVAILABLE, permissionsOk = true,
                    SourceId.entries.associateWith { ServiceState.CONNECTED }, onConnect = {}, onGrantPermissions = { asked++ },
                    onFinish = {}, initialPage = 4, permissionsMissing = true)
            }
        }
        compose.onNodeWithText("Grant permissions").performClick()
        assertEquals(1, asked)
    }

    @Test
    fun `Technogym gets language and region without regional preferences`() {
        assertEquals("de-DE", technogymCulture(Locale.forLanguageTag("de-DE-u-fw-mon-mu-celsius")))
        assertEquals("en-US", technogymCulture(Locale.forLanguageTag("de")))
    }
}
