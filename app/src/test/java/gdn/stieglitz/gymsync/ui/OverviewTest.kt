package gdn.stieglitz.gymsync.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.gymsync.data.Ledger
import gdn.stieglitz.gymsync.data.ServiceState
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.ui.theme.GymSyncTheme
import java.util.Locale
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi", application = android.app.Application::class)
class OverviewTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun fixedEnvironment() {
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        Locale.setDefault(Locale.ENGLISH)
    }

    @Test
    fun tappingARecentDayOpensItsDetailsInsteadOfTheTrainingsTab() {
        var openedTrainings = 0
        compose.setContent {
            CompositionLocalProvider(LocalStillIllustrations provides true) {
                GymSyncTheme { OverviewContent(SampleData.overview(), OverviewActions(onOpenTrainings = { openedTrainings++ })) }
            }
        }
        assertEquals(0, compose.onAllNodesWithText("From Lanista").fetchSemanticsNodes().size)
        compose.onNodeWithText("Thu, Dec 17", substring = true).performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("From Lanista").assertExists()
        assertEquals(0, openedTrainings)
    }

    private fun show(ui: OverviewUi, actions: OverviewActions = OverviewActions()) = compose.setContent {
        CompositionLocalProvider(LocalStillIllustrations provides true) { GymSyncTheme { OverviewContent(ui, actions) } }
    }

    @Test
    fun aServiceWithoutPermissionsDoesNotBlockTheManualSync() {
        var synced = 0
        show(SampleData.overview(ready = false).copy(canSync = true), OverviewActions(onSync = { synced++ }))
        compose.onNodeWithText("Grant permissions").assertExists()
        compose.onNodeWithText("Sync now").performScrollTo().performClick()
        assertEquals(1, synced)
    }

    @Test
    fun onlyMeasurementsAreNotCalledNothing() {
        val body = Ledger(measurements = BodySamples.all.associateBy { it.ledgerId })
        val ui = SampleData.overview().copy(ledger = body, services = mapOf(SourceId.VICOACH to ServiceState.CONNECTED))
        show(ui)
        compose.onNodeWithText("Latest measurement").assertExists()
        compose.onNodeWithText("Nothing transferred yet", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Recently transferred").assertDoesNotExist()
    }

    @Test
    fun withoutAnythingTheOverviewSaysSo() {
        show(SampleData.overview().copy(ledger = Ledger(), services = mapOf(SourceId.VICOACH to ServiceState.CONNECTED)))
        compose.onNodeWithText("Nothing transferred yet", substring = true).assertExists()
    }
}
