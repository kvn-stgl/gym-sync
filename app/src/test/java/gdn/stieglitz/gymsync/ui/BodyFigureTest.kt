package gdn.stieglitz.gymsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import gdn.stieglitz.gymsync.data.BodyPart
import gdn.stieglitz.gymsync.data.ThemeMode
import gdn.stieglitz.gymsync.ui.theme.GymSyncTheme
import gdn.stieglitz.gymsync.ui.theme.levelColor
import gdn.stieglitz.gymsync.ui.theme.spacing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The body figure: what a tap selects, and how it looks in both sizes. */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w900dp-h480dp-xxhdpi", application = android.app.Application::class)
class BodyFigureTest {
    @get:Rule
    val compose = createComposeRule()

    private val mixed = mapOf(BodyPart.LEFT_ARM to 1, BodyPart.RIGHT_ARM to 3, BodyPart.TRUNK to 7, BodyPart.LEFT_LEG to 5, BodyPart.RIGHT_LEG to 1)
    private fun all(level: Int) = BodyPart.entries.associateWith { level }

    @Composable
    private fun Figure(levels: Map<BodyPart, Int>, width: Dp, selected: BodyPart? = null) {
        val colors: Map<BodyPart, Color> = levels.mapValues { levelColor(it.value, 7) }
        BodyFigure(colors, selected, "figure", Modifier.width(width)) {}
    }

    private fun sheet(name: String, mode: ThemeMode, content: @Composable () -> Unit) {
        compose.setContent {
            GymSyncTheme(mode = mode) {
                // The card the figure lies on in the app
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Row(Modifier.padding(MaterialTheme.spacing.lg), Arrangement.spacedBy(MaterialTheme.spacing.md), Alignment.CenterVertically) { content() }
                }
            }
        }
        compose.onRoot().captureRoboImage(
            filePath = "src/test/screenshots/body_figure_$name.png",
            // As in ScreenshotTest: anti-aliasing differs between macOS and Linux
            roborazziOptions = RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f)),
        )
    }

    private val large = @Composable {
        Figure(mixed, 180.dp)
        Figure(all(4), 180.dp)
        Figure(mixed - BodyPart.LEFT_ARM, 180.dp, selected = BodyPart.RIGHT_LEG)
        Figure(all(1), 180.dp, selected = BodyPart.TRUNK)
    }

    private val small = @Composable {
        Figure(mixed, 100.dp)
        Figure(all(1), 100.dp)
        Figure(all(7), 100.dp)
        Figure(mixed - BodyPart.LEFT_ARM - BodyPart.TRUNK, 100.dp)
        Figure(all(7), 100.dp, selected = BodyPart.LEFT_ARM)
        Figure(mixed, 100.dp, selected = BodyPart.RIGHT_ARM)
    }

    @Test
    fun largeLight() = sheet("large_light", ThemeMode.LIGHT, large)

    @Test
    fun largeDark() = sheet("large_dark", ThemeMode.DARK, large)

    @Test
    fun smallLight() = sheet("small_light", ThemeMode.LIGHT, small)

    @Test
    fun smallDark() = sheet("small_dark", ThemeMode.DARK, small)

    /** What is selected by a tap at a share of the width and height. */
    private fun tapper(measured: Set<BodyPart> = BodyPart.entries.toSet()): (Float, Float) -> BodyPart? {
        var picked: BodyPart? = null
        compose.setContent {
            GymSyncTheme { BodyFigure(measured.associateWith { MaterialTheme.colorScheme.primary }, null, "figure", Modifier.width(180.dp)) { picked = it } }
        }
        return { x, y ->
            picked = null
            compose.onNodeWithContentDescription("figure").performTouchInput { click(Offset(width * x, height * y)) }
            compose.waitForIdle()
            picked
        }
    }

    @Test
    fun tapSelectsTheRegionUnderIt() {
        val tap = tapper()
        // The left arm of the person is on the right of the picture
        assertEquals(BodyPart.LEFT_ARM, tap(0.82f, 0.36f))
        assertEquals(BodyPart.RIGHT_ARM, tap(0.18f, 0.36f))
        assertEquals(BodyPart.TRUNK, tap(0.5f, 0.35f))
        assertEquals(BodyPart.LEFT_LEG, tap(0.61f, 0.7f))
        assertEquals(BodyPart.RIGHT_LEG, tap(0.39f, 0.7f))
    }

    @Test
    fun tapNextToAnArmStillCounts() {
        val tap = tapper()
        assertEquals(BodyPart.LEFT_ARM, tap(0.93f, 0.36f))
        assertEquals(BodyPart.RIGHT_ARM, tap(0.07f, 0.36f))
    }

    @Test
    fun tapInACornerSelectsNothing() {
        val tap = tapper()
        listOf(0.02f to 0.01f, 0.98f to 0.01f, 0.02f to 0.99f, 0.98f to 0.99f).forEach { (x, y) -> assertNull(tap(x, y)) }
    }

    @Test
    fun regionWithoutAValueIsNotSelected() {
        val tap = tapper(BodyPart.entries.toSet() - BodyPart.LEFT_ARM)
        assertNull(tap(0.82f, 0.36f))
        // Right at the shoulder: not the trunk next to it either
        assertNull(tap(0.73f, 0.23f))
        assertEquals(BodyPart.TRUNK, tap(0.5f, 0.35f))
    }

    @Test
    fun hasTheDescription() {
        tapper()
        compose.onNodeWithContentDescription("figure").assertIsDisplayed()
    }
}
