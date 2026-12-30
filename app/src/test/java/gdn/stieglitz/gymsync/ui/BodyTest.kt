package gdn.stieglitz.gymsync.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.test.ext.junit.runners.AndroidJUnit4
import gdn.stieglitz.gymsync.data.BodyPart
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.RatedValue
import gdn.stieglitz.gymsync.data.Rating
import gdn.stieglitz.gymsync.data.SyncOutcome
import gdn.stieglitz.gymsync.data.SyncCounts
import gdn.stieglitz.gymsync.data.SourceReport
import gdn.stieglitz.gymsync.data.SourceId
import gdn.stieglitz.gymsync.data.ServiceState
import gdn.stieglitz.gymsync.data.StepRange
import gdn.stieglitz.gymsync.data.ThemeMode
import gdn.stieglitz.gymsync.data.TissueKind
import gdn.stieglitz.gymsync.data.ZoneKind
import gdn.stieglitz.gymsync.ui.theme.GymSyncTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

@RunWith(AndroidJUnit4::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp", application = android.app.Application::class)
class BodyTest {
    @get:Rule
    val compose = createComposeRule()

    @Before
    fun english() { Locale.setDefault(Locale.ENGLISH); TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin")) }

    private val m = BodySamples.latest
    private val soon: Instant = m.instant.plusSeconds(180 * 86_400L)

    private fun show(m: LedgerMeasurement = this.m, all: List<LedgerMeasurement> = BodySamples.all, now: Instant = soon, tab: String? = null) {
        compose.setContent { GymSyncTheme { MeasurementContent(m, all, now = now) } }
        tab?.let(::tab)
    }
    private val isTab = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)
    private fun tab(name: String) { compose.onNode(hasText(name) and isTab).performClick(); compose.waitForIdle() }
    private fun tabs() = compose.onAllNodes(isTab).fetchSemanticsNodes().associate { it.config[SemanticsProperties.Text].first().text to it.config[SemanticsProperties.Selected] }
    private fun open(title: String) = compose.onNodeWithText(title).performScrollTo().performClick()
    private fun top(text: String) = compose.onNode(hasText(text, substring = true)).fetchSemanticsNode().positionInRoot.y
    private fun description(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.ContentDescription)!!.single()

    // ---- Head and body ----

    @Test
    fun `the head compares with the measurement before, not with the newest`() {
        show(BodySamples.before)
        compose.onNodeWithText("Change since", substring = true).assert(hasText("2023", substring = true))
        compose.onNode(hasText("-2.8 kg")).assertExists()
        compose.onNode(hasText("-2.1 percentage points")).assertExists()
        compose.onNode(hasText("+0.8 kg")).assertExists()
    }

    @Test
    fun `values say how they changed, with the digits they are shown with`() {
        val before = BodySamples.before.copy(heartRate = 64.6, cellFitness = m.cellFitness?.copy(value = 6.0), visceralFat = m.visceralFat?.copy(value = 1.64))
        show(all = listOf(m, before))
        for ((tab, change) in listOf("Body" to "-0.04 kg", "Metabolism" to "+0.2 °", "Heart" to "-3 bpm", "Heart" to "unchanged")) {
            tab(tab)
            compose.onNodeWithText("$change since Jun 2, 2026").assertExists()
        }
    }

    @Test
    fun `the history follows the head, and who rates is said once`() {
        show()
        assertTrue(top("Change since") < top("History") && top("History") < top("Biological age"))
        for (tab in listOf("Body", "Metabolism", "Heart")) {
            tab(tab)
            compose.onAllNodesWithText("The ratings on this page are from vicoach", substring = true).assertCountEquals(1)
        }
    }

    @Test
    fun `a tap on a level is only offered if a scale reacts to it`() {
        fun RatedValue.plain() = copy(rating = rating?.copy(ranges = emptyList()))
        // The regions keep their ranges, but their scale cannot be tapped
        var shown by mutableStateOf(m)
        compose.setContent { GymSyncTheme { MeasurementContent(shown, BodySamples.all, now = soon) } }
        for (tab in listOf("Body", "Metabolism", "Heart")) {
            tab(tab)
            compose.onNodeWithText("tap a level", substring = true).assertExists()
        }
        shown = m.copy(muscle = m.muscle?.plain(), fatMass = m.fatMass?.plain(), visceralFat = m.visceralFat?.plain(), cellFitness = m.cellFitness?.plain(),
            waterRating = m.waterRating?.copy(ranges = emptyList()), waterBalance = m.waterBalance?.copy(ranges = emptyList()), heartRating = m.heartRating?.copy(ranges = emptyList()),
            oxygenRating = m.oxygenRating?.copy(ranges = emptyList()), hrvRating = m.hrvRating?.copy(ranges = emptyList()))
        for (tab in listOf("Body", "Metabolism", "Heart")) {
            tab(tab)
            compose.onNodeWithText("The ratings on this page are from vicoach.").assertExists()
            compose.onNodeWithText("tap a level", substring = true).assertDoesNotExist()
        }
    }

    @Test
    fun `the list says how the weight changed, except for the first`() {
        list(BodyUi(BodySamples.all))
        compose.onNodeWithText("-1.6 kg since Jun 2, 2026", useUnmergedTree = true).assertExists()
        compose.onAllNodesWithText("since", substring = true, useUnmergedTree = true).assertCountEquals(2)
    }

    @Test
    fun `a single measurement has neither changes nor a history`() {
        show(all = listOf(m))
        compose.onNodeWithText("First measurement", substring = true).assertExists()
        compose.onNodeWithText("History").assertDoesNotExist()
        compose.onNodeWithTag("history").assertDoesNotExist()
    }

    @Test
    fun `a region can be chosen in the list and shows its share of the muscles`() {
        show(tab = "Body")
        val row = compose.onNode(hasText("Left arm") and hasClickAction()).performScrollTo()
        row.performClick()
        compose.onNodeWithText("6.6 % of the muscle mass", substring = true, useUnmergedTree = true).assertExists()
        row.performClick()
        compose.waitForIdle()
        compose.onNodeWithText("6.6 % of the muscle mass", substring = true, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `a tap on the figure opens the details right below it`() {
        show(tab = "Body")
        val figure = compose.onNode(SemanticsMatcher("figure") { n ->
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { "seen from the front" in it }
        }).performScrollTo()
        figure.performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.82f, height * 0.36f)) }
        val details = compose.onNodeWithText("6.6 % of the muscle mass", substring = true, useUnmergedTree = true).assertExists()
        assertTrue(details.fetchSemanticsNode().positionInRoot.y < compose.onNodeWithTag("region_scale").fetchSemanticsNode().positionInRoot.y)
    }

    @Test
    fun `a region that was not measured says so and is never 0`() {
        show(m.copy(muscleParts = m.muscleParts - BodyPart.LEFT_LEG), tab = "Body")
        compose.onNode(hasText("Left leg") and hasText("not measured")).assertExists()
        compose.onNodeWithText("Muscle mass of the legs", substring = true).assertDoesNotExist()
        compose.onNodeWithText("Muscle mass of the arms: right and left (5 kg)").assertExists()
        compose.onAllNodesWithText("0 kg", substring = false).assertCountEquals(0)
    }

    @Test
    fun `the graphics say in words what they show`() {
        show(tab = "Body")
        val figure = compose.onNode(SemanticsMatcher("figure") { n ->
            n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { "seen from the front" in it }
        }).fetchSemanticsNode().config[SemanticsProperties.ContentDescription].single()
        listOf("Left arm 2.4 kg, Level\u00a04\u00a0of\u00a07", "Right leg 7.4 kg, Level\u00a03\u00a0of\u00a07", "Trunk").forEach { assertTrue("$it in $figure", it in figure) }
        assertTrue("Water 58 %" in description("composition"))
        tab("Overview")
        val history = description("history")
        listOf("2023", "79.6 kg", "84 kg").forEach { assertTrue("$it in $history", it in history) }
    }

    // ---- Bars and lines belong together ----

    private fun line(text: String) = compose.onNode(hasText(text) and hasClickAction() and SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected))
    private fun tapBar(tag: String, x: Float, scroll: Boolean = true) = compose.onNodeWithTag(tag).apply { if (scroll) performScrollTo() }.performTouchInput { click(androidx.compose.ui.geometry.Offset(width * x, height / 2f)) }

    @Test
    fun `a tap on the composition marks its line, and once more clears it`() {
        show(tab = "Body")
        tapBar("composition", 0.3f)
        line("Water").assertIsSelected()
        compose.onNodeWithText("46.2 kg of 79.6 kg body weight", useUnmergedTree = true).assertExists()
        tapBar("composition", 0.3f)
        line("Water").assertIsNotSelected()
        line("Passive body tissue").performScrollTo().performClick()
        line("Passive body tissue").assertIsSelected()
        tapBar("composition", 0.63f)
        line("Muscle protein").assertIsSelected()
        line("Passive body tissue").assertIsNotSelected()
    }

    @Test
    fun `the composition is split into fat-free and fat, each can be chosen as a whole`() {
        compose.setContent { GymSyncTheme { Column { CompositionBar(m.composition, m.weightKg, m.bodyFatPercent) } } }
        assertTrue("Fat-free mass 81.6 %, Water 58 %" in description("composition"))
        assertTrue("; Fat mass 18.4 %, Essential fat 4 %" in description("composition"))
        line("Fat mass").performClick().assertIsSelected()
        compose.onNodeWithText("14.6 kg of 79.6 kg body weight", useUnmergedTree = true).assertExists()
        line("Water").performClick().assertIsSelected()
        line("Fat mass").assertIsNotSelected()
    }

    @Test
    fun `next to the space between the groups a tap still finds its own part`() {
        compose.setContent { GymSyncTheme { Column { CompositionBar(m.composition, m.weightKg, m.bodyFatPercent) } } }
        // 81.6 % is without fat; the space of 10 dp follows
        fun tap(before: Boolean) = compose.onNodeWithTag("composition").performTouchInput {
            val gap = 10 * density
            click(androidx.compose.ui.geometry.Offset(0.816f * (width - gap) + if (before) -20 * density else gap + 4 * density, height / 2f))
        }
        tap(before = true)
        line("Passive body tissue").assertIsSelected()
        tap(before = false)
        line("Essential fat").assertIsSelected()
    }

    @Test
    fun `the fat mass is split again, in kilograms`() {
        compose.setContent { GymSyncTheme { Column { FatBar(m.fatParts) } } }
        assertEquals("Essential fat 3.2 kg, Fat reserve 8 kg, Excess fat 3.5 kg", description("fat"))
        compose.onNodeWithTag("fat").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.5f, height / 2f)) }
        line("Fat reserve").assertIsSelected()
        compose.onNodeWithText("54.3 % of the fat mass", useUnmergedTree = true).assertExists()
    }

    @Test
    fun `without excess fat the bar has two parts, with a missing kind there is none`() {
        var parts by androidx.compose.runtime.mutableStateOf(m.fatParts + (TissueKind.EXCESS_FAT to 0.0))
        compose.setContent { GymSyncTheme { Column { FatBar(parts) } } }
        compose.onNodeWithTag("fat").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.98f, height / 2f)) }
        line("Fat reserve").assertIsSelected()
        parts = m.fatParts - TissueKind.EXCESS_FAT
        compose.onNodeWithTag("fat").assertDoesNotExist()
        compose.onNode(hasText("Excess fat") and hasText("not measured")).assertExists()
    }

    @Test
    fun `dragging along a bar walks through its parts`() {
        show(tab = "Body")
        compose.onNodeWithTag("composition").performScrollTo().performTouchInput {
            down(androidx.compose.ui.geometry.Offset(width * 0.1f, height / 2f)); moveTo(androidx.compose.ui.geometry.Offset(width * 0.4f, height / 2f))
            moveTo(androidx.compose.ui.geometry.Offset(width * 0.75f, height / 2f)); up()
        }
        line("Passive body tissue").assertIsSelected()
    }

    @Test
    fun `the comparison of the sides chooses the region of the body`() {
        show(tab = "Body")
        compose.onAllNodesWithTag("split")[0].performScrollTo().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.8f, height / 2f)) }
        line("Left arm").assertIsSelected()
        line("Right arm").assertIsNotSelected()
        compose.onNodeWithText("6.6 % of the muscle mass", substring = true, useUnmergedTree = true).assertExists()
    }

    @Test
    fun `a tap on a zone marks its line`() {
        compose.setContent { GymSyncTheme { Column { ZoneBand(checkNotNull(m.trainingZones), "vicoach") } } }
        tapBar("zones", 0.9f, scroll = false)
        line("Peak").assertIsSelected()
        line("Regenerative").performClick()
        line("Peak").assertIsNotSelected()
    }

    @Test
    fun `a narrow part is easier to hit than it looks`() {
        val c = androidx.compose.ui.graphics.Color.Red
        val bar = listOf(Segment(0f, 0.6f, c), Segment(0.6f, 0.63f, c), Segment(0.63f, 0.9f, c))
        assertEquals(0, segmentAt(bar, 0.5f, 0.1f))
        assertEquals("just beside it", 1, segmentAt(bar, 0.59f, 0.1f))
        assertEquals(1, segmentAt(bar, 0.61f, 0.1f))
        assertEquals(2, segmentAt(bar, 0.8f, 0.1f))
        assertNull("the gap of an incomplete bar", segmentAt(bar, 0.95f, 0.1f))
    }

    @Test
    fun `above a bar stands what it is a share of, or the part that is chosen`() {
        compose.setContent { GymSyncTheme { Column { CompositionBar(m.composition, m.weightKg, m.bodyFatPercent) } } }
        compose.onNodeWithText("Share of the body weight (79.6 kg)").assertExists()
        tapBar("composition", 0.99f, scroll = false)
        compose.onNodeWithText("Excess fat 4.4 %").assertExists()
        line("Fat mass").performClick()
        compose.onNodeWithText("Fat mass 18.4 %").assertExists()
        line("Fat mass").performClick()
        compose.onNodeWithText("Share of the body weight (79.6 kg)").assertExists()
    }

    @Test
    fun `text on a data colour is readable`() {
        val colors = mutableListOf<Pair<androidx.compose.ui.graphics.Color, androidx.compose.ui.graphics.Color>>()
        compose.setContent {
            for (mode in listOf(ThemeMode.LIGHT, ThemeMode.DARK)) GymSyncTheme(mode) {
                val surface = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerLow
                TissueKind.entries.forEach { colors += gdn.stieglitz.gymsync.ui.theme.tissueColor(it) to surface }
                gdn.stieglitz.gymsync.ui.theme.pairColors().toList().forEach { colors += it to surface }
                (1..5).forEach { colors += gdn.stieglitz.gymsync.ui.theme.zoneColor(it, 5) to surface }
            }
        }
        compose.waitForIdle()
        assertTrue(colors.size >= 26)
        for ((c, surface) in colors) {
            val (light, dark) = listOf(c.compositeOver(surface).luminance(), gdn.stieglitz.gymsync.ui.theme.onDataColor(c, surface).luminance()).sortedDescending()
            assertTrue("$c", (light + 0.05f) / (dark + 0.05f) >= 4.5f)
        }
    }

    @Test
    fun `a chosen region shows its own scale in place of the explanation`() {
        show(tab = "Body")
        assertEquals("Level 1: less favourable, Level 7: more favourable", description("region_scale"))
        val height = compose.onNodeWithTag("region_scale").fetchSemanticsNode().size
        val list = line("Left arm").performScrollTo()
        list.performClick()
        assertTrue("Level\u00a04\u00a0of\u00a07. Level 1: below" in description("region_scale"))
        assertEquals(height, compose.onNodeWithTag("region_scale").fetchSemanticsNode().size)
    }

    // ---- Heart, water, sections ----

    @Test
    fun `the own normal range comes before the general one`() {
        show(tab = "Heart")
        assertTrue(top("Your own normal range according to vicoach: 38 to 56 ms") < top("General normal range according to vicoach: 20 to 70 ms"))
        compose.onNode(SemanticsMatcher("bar") { n -> n.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().any { it.startsWith("48 ms, Your own") } }).assertExists()
    }

    @Test
    fun `without an own range the general one is shown alone`() {
        show(BodySamples.before, tab = "Heart")
        compose.onNodeWithText("Your own normal range", substring = true).assertDoesNotExist()
        compose.onNodeWithText("General normal range", substring = true).assertExists()
    }

    @Test
    fun `heart rate, oxygen, muscles and BMI are there`() {
        show(tab = "Heart")
        compose.onNodeWithText("Level 7: below 75 bpm (your value)").assertExists()
        tab("Metabolism")
        compose.onNodeWithText("Level 3: 95 to 100 % (your value)").assertExists()
        tab("Body")
        compose.onNode(hasText("Muscle mass in total") and hasText("36.4 kg")).assertExists()
        compose.onNode(hasText("BMI") and hasText("24.6")).assertExists()
    }

    @Test
    fun `all water has its value, share, change and rating before how it is spread`() {
        show(tab = "Metabolism")
        val order = listOf("Water", "46.2 kg", "58 % of the body weight", "Level 5: 44.8 to 47.6 kg (your value)", "Share of the body water (46.2 kg)", "Water balance")
        assertEquals(order, order.sortedBy { compose.onNodeWithText(it).fetchSemanticsNode().positionInRoot.y })
        compose.onNodeWithText("-0.9 kg since", substring = true).assertExists()
    }

    @Test
    fun `water that was only measured in total has a card without a scale`() {
        val bare = LedgerMeasurement("x", m.source, m.time, waterKg = 46.0)
        show(bare, listOf(bare), tab = "Metabolism")
        compose.onNodeWithText("46 kg").assertExists()
        compose.onNodeWithTag("scale").assertDoesNotExist()
        compose.onNodeWithTag("split").assertDoesNotExist()
        compose.onNodeWithText("ratings on this page", substring = true).assertDoesNotExist()
    }

    @Test
    fun `each section has a tab that says which one is open`() {
        show()
        assertEquals(mapOf("Overview" to true, "Body" to false, "Metabolism" to false, "Heart" to false), tabs())
        for ((tab, content) in listOf("Heart" to "Heart rate variability", "Body" to "Composition", "Metabolism" to "Water", "Overview" to "History")) {
            tab(tab)
            assertEquals(setOf(tab), tabs().filterValues { it }.keys)
            compose.onNodeWithText(content).assertExists()
        }
        compose.onNodeWithText("Water").assertDoesNotExist()
    }

    @Test
    fun `swiping goes to the next tab, but not from a bar`() {
        show(tab = "Metabolism")
        compose.onAllNodesWithTag("split").onFirst().performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(true, tabs()["Metabolism"])
        val title = compose.onNodeWithText("Water").fetchSemanticsNode().positionInRoot.y + 10
        compose.onRoot().performTouchInput { swipe(androidx.compose.ui.geometry.Offset(width * 0.9f, title), androidx.compose.ui.geometry.Offset(width * 0.1f, title)) }
        compose.waitForIdle()
        assertEquals(true, tabs()["Heart"])
    }

    @Test
    fun `a tab keeps what was opened in it`() {
        show(tab = "Body")
        line("Left arm").performScrollTo().performClick()
        tab("Heart"); tab("Body")
        line("Left arm").assertIsSelected()
    }

    @Test
    fun `the open tab stays when a new load adds or removes one before it`() {
        val less = m.copy(waterKg = null, waterInCellsKg = null, waterOutsideCellsKg = null, waterBalance = null, cellFitness = null, oxygenPercent = null)
        var shown by mutableStateOf(m)
        compose.setContent { GymSyncTheme { MeasurementContent(shown, BodySamples.all, now = soon) } }
        tab("Heart")
        for (next in listOf(less, m)) {
            shown = next
            compose.waitForIdle()
            assertEquals(if (next == m) 4 else 3, tabs().size)
            assertEquals(setOf("Heart"), tabs().filterValues { it }.keys)
            compose.onNodeWithText("Heart rate variability").assertExists()
        }
        // The open one itself is gone
        shown = m.copy(heartRate = null, hrvMs = null, trainingZones = null)
        compose.waitForIdle()
        assertEquals(setOf("Metabolism"), tabs().filterValues { it }.keys)
    }

    @Test
    fun `the point chosen in the history outlives a visit to another tab`() {
        show()
        compose.onNodeWithTag("history").performScrollTo().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.15f, height / 2f)) }
        compose.onNodeWithText("Jul 17, 2023: 84 kg").assertExists()
        tab("Heart"); tab("Overview")
        compose.onNodeWithText("Jul 17, 2023: 84 kg").assertExists()
    }

    @Test
    fun `the total muscle mass alone is on the overview, not in an empty tab`() {
        val bare = LedgerMeasurement("x", m.source, m.time, weightKg = 80.0, muscle = m.muscle?.copy(rating = null))
        show(bare, listOf(bare))
        assertEquals(emptyMap<String, Boolean>(), tabs())
        compose.onNodeWithText("36.4 kg").assertExists()
    }

    @Test
    fun `what was not measured has no tab`() {
        val bare = LedgerMeasurement("x", m.source, m.time, weightKg = 80.0)
        show(bare, listOf(bare))
        assertEquals(emptyMap<String, Boolean>(), tabs())
        compose.onNodeWithText("80 kg").assertExists()
    }

    // ---- Rating ----

    @Test
    fun `the limits between the levels follow the scale either way`() {
        val up = listOf(StepRange(null, 2.0), StepRange(2.0, 2.7), StepRange(2.8, null))
        assertEquals(listOf(2.0, 2.8), limits(up))
        assertEquals("the same limits, from the other end", listOf(2.8, 2.0), limits(up.reversed()))
        assertEquals("nothing is made up", listOf(null, null), limits(List(3) { StepRange(null, null) }))
        assertEquals(emptyList<Double?>(), limits(emptyList()))
    }

    @Test
    fun `the first and the highest level are shown, a value without level has no scale`() {
        compose.setContent { GymSyncTheme { Column { RatingScale(Rating(1, 7), "kg"); RatingScale(Rating(7, 7), "kg") } } }
        compose.onNodeWithText("Level\u00a01\u00a0of\u00a07").assertExists()
        compose.onNodeWithText("Level\u00a07\u00a0of\u00a07").assertExists()
        listOf(0 to 7, 8 to 7, 1 to 1, null to 7, 3 to null).forEach { (p, s) -> assertNull("$p of $s", Rating.of(p, s)) }
    }

    @Test
    fun `a tap on a level says which values it stands for`() {
        compose.setContent { GymSyncTheme { Column { RatingScale(checkNotNull(m.visceralFat?.rating), "kg") } } }
        compose.onNodeWithText("Level 4: 1.5 to 2.4 kg (your value)").assertExists()
        fun tap(x: Float) = compose.onNodeWithTag("scale").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * x, height / 2f)) }
        tap(0.05f)
        compose.onNodeWithText("Level 1: above 4.5 kg").assertExists()
        tap(0.95f)
        compose.onNodeWithText("Level 7: below 0.6 kg").assertExists()
        tap(0.95f)
        compose.onNodeWithText("Level 4: 1.5 to 2.4 kg (your value)").assertExists()
        assertTrue("all levels in words", "Level 2: 3.5 to 4.5 kg" in description("scale"))
    }

    @Test
    fun `values that need it say what they mean after a tap`() {
        show()
        for ((tab, title, text) in listOf(Triple("Body", "Composition", "Water is all the water"), Triple("Body", "Visceral fat", "Fat deep in the belly"), Triple("Metabolism", "Cell fitness", "An angle in degrees"))) {
            tab(tab)
            compose.onNodeWithText(text, substring = true).assertDoesNotExist()
            val button = compose.onNodeWithContentDescription("What does this mean? $title").performScrollTo()
            button.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed")).performClick()
            compose.onNodeWithText(text, substring = true).assertExists()
            button.performClick()
            compose.onNodeWithText(text, substring = true).assertDoesNotExist()
        }
    }

    @Test
    fun `without a level only the value shows`() {
        val bare = LedgerMeasurement("x", m.source, m.time, visceralFat = checkNotNull(m.visceralFat).copy(rating = null))
        show(bare, listOf(bare))
        assertEquals(setOf("Overview", "Body"), tabs().keys)
        compose.onNodeWithText("Nothing of this measurement is in Health Connect.").assertExists()
        listOf("Biological age", "Recommendations").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        tab("Body")
        compose.onNodeWithText("1.6 kg").assertExists()
        compose.onAllNodesWithTag("scale").assertCountEquals(0)
        compose.onNodeWithText("The ratings on this page", substring = true).assertDoesNotExist()
        // Everything else is left out instead of being empty
        listOf("Muscles by region", "Composition", "Fat mass").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
    }

    @Test
    fun `an incomplete composition does not pretend to be whole`() {
        val whole = m.composition
        assertEquals(6, compositionShares(whole)!!.size)
        assertNull("more than a whole", compositionShares(whole + (TissueKind.WATER to 90.0)))
        compose.setContent { GymSyncTheme { CompositionBar(whole - TissueKind.FAT_RESERVE) } }
        compose.onNodeWithText("Some shares are missing", substring = true).assertExists()
        compose.onNode(hasText("Fat reserve") and hasText("not measured")).assertExists()
    }

    // ---- History ----

    @Test
    fun `the time axis is to scale, also over years`() {
        val times = BodySamples.all.reversed().map { it.instant.toEpochMilli() }
        val plot = Plot(0f, 1000f, times)
        assertEquals(0f, plot.x(0), 0f)
        assertEquals(1000f, plot.x(2), 0f)
        val share = (times[1] - times[0]).toFloat() / (times[2] - times[0])
        assertEquals(share * 1000, plot.x(1), 0.5f)
        assertEquals(0, plot.nearest(400f))
        assertEquals(1, plot.nearest(850f))
        assertEquals("the same moment", 500f, Plot(0f, 1000f, listOf(5, 5)).x(1), 0f)
    }

    @Test
    fun `a tap in the history shows the nearest point`() {
        show()
        compose.onNodeWithTag("history").performScrollTo().performTouchInput { click(centerLeft.copy(x = width * 0.2f)) }
        compose.onNode(hasText("Jul 17, 2023: 84 kg")).assertExists()
    }

    // ---- Closed sections ----

    @Test
    fun `estimates are closed at first and show no values`() {
        show()
        for ((tab, title) in listOf("Heart" to "Training zones", "Overview" to "Biological age", "Overview" to "Recommendations")) {
            tab(tab)
            compose.onNodeWithText(title).performScrollTo().assertHasClickAction()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Collapsed"))
                .assert(hasText("Assessment by vicoach"))
        }
        listOf("36 years", "Example headline", "How the value is derived is not known").forEach {
            compose.onNodeWithText(it, substring = true).assertDoesNotExist()
        }
        open("Biological age")
        compose.onNodeWithText("Biological age").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Expanded"))
    }

    @Test
    fun `the caveat comes before the content`() {
        show()
        open("Biological age")
        assertTrue(top("How the value is derived is not known") < top("36 years"))
        open("Recommendations")
        assertTrue(top("do not replace medical advice") < top("Example headline"))
        assertTrue("in the order of the service", top("Example headline") < top("Second example"))
        // Plain text: neither interpreted nor clickable
        compose.onNodeWithText("Invented <b>text</b> with a link: https://example.org").assert(!hasClickAction())
        tab("Heart")
        open("Training zones")
        assertTrue(top("do not replace a performance test") < top("95 to 114 bpm"))
    }

    @Test
    fun `after 180 days zones and texts say how old they are`() {
        show(now = m.instant.plusSeconds(181 * 86_400L))
        open("Recommendations"); open("Biological age")
        compose.onAllNodesWithText("This measurement is 5 months old.").assertCountEquals(1)
        tab("Heart"); open("Training zones")
        compose.onAllNodesWithText("This measurement is 5 months old.").assertCountEquals(1)
    }

    @Test
    fun `up to 180 days nothing is said about the age`() {
        show(now = soon)
        open("Recommendations")
        compose.onAllNodesWithText("This measurement is", substring = true).assertCountEquals(0)
        tab("Heart"); open("Training zones")
        compose.onAllNodesWithText("This measurement is", substring = true).assertCountEquals(0)
    }

    @Test
    fun `a zone that is not recommended is named`() {
        compose.setContent { GymSyncTheme { Column { ZoneBand(checkNotNull(m.trainingZones).copy(notRecommended = setOf(ZoneKind.PEAK)), "vicoach") } } }
        compose.onNodeWithText("Not recommended by vicoach").assertExists()
        assertTrue("Regenerative 95 to 114 bpm, Basic, extensive 114 to 133 bpm" in description("zones"))
    }

    // ---- List ----

    @Test
    fun `the list opens a measurement, the newest first`() {
        val opened = mutableListOf<String>()
        val ledger = gdn.stieglitz.gymsync.data.Ledger(measurements = BodySamples.all.reversed().associateBy { it.ledgerId })
        compose.setContent { GymSyncTheme { BodyContent(BodyUi(ledger.measurementsByTime()), BodyActions { opened += it.id }) } }
        fun card(date: String) = compose.onNodeWithText(date).fetchSemanticsNode().positionInRoot.y
        assertTrue(card("Dec 10, 2026") < card("Jul 17, 2023"))
        compose.onNodeWithText("Jul 17, 2023").performClick()
        assertEquals(listOf("m1"), opened)
    }

    private val connected = ServiceUi(ServiceState.CONNECTED, SourceReport(SourceId.VICOACH, SyncOutcome.SUCCESS, SyncCounts(0, 0, 0, 0, 0, 0)), SampleData.report.finishedAtEpochMs)
    private var reloads = 0

    private fun list(ui: BodyUi) = compose.setContent { GymSyncTheme { BodyContent(ui, BodyActions(onReload = { reloads++ })) } }

    @Test
    fun `the button and pulling down load the measurements again`() {
        list(BodyUi(BodySamples.all, connected))
        compose.onNodeWithText("Last checked:", substring = true).assertExists()
        compose.onNodeWithContentDescription("Load measurements again").performClick()
        assertEquals(1, reloads)
        compose.onRoot().performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertEquals(2, reloads)
    }

    @Test
    fun `pulling down does nothing while the title is collapsed`() {
        list(BodyUi(BodySamples.all, connected, canPull = false))
        compose.onRoot().performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertEquals(0, reloads)
    }

    @Test
    fun `a failed reload says why and can be repeated while it waits`() {
        val failed = connected.copy(report = SourceReport(SourceId.VICOACH, SyncOutcome.NETWORK_ERROR, detail = "offline"))
        var ui by mutableStateOf(BodyUi(BodySamples.all, failed))
        compose.setContent { GymSyncTheme { BodyContent(ui, BodyActions(onReload = { reloads++ })) } }
        compose.onNodeWithText("No connection to vicoach", substring = true).assertExists()
        ui = ui.copy(waiting = true)
        compose.onNodeWithText("Waiting to start", substring = true).assertExists()
        compose.onNodeWithContentDescription("Load measurements again").performClick()
        assertEquals(1, reloads)
        ui = ui.copy(retrying = true)
        compose.onNodeWithText("Waiting to start", substring = true).assertDoesNotExist()
        compose.onNodeWithText("No connection to vicoach", substring = true).assertExists()
    }

    @Test
    fun `another service that failed does not hide that vicoach was checked`() {
        list(BodyUi(BodySamples.all, connected, waiting = true, retrying = true))
        compose.onNodeWithText("Last checked:", substring = true).assertExists()
    }

    @Test
    fun `next to the old app nothing can be loaded, and the page says why`() {
        list(BodyUi(BodySamples.all, connected, oldApp = true))
        compose.onNodeWithText("Lanista Sync is still installed").assertExists()
        compose.onNodeWithContentDescription("Load measurements again").assertIsNotEnabled()
        compose.onRoot().performTouchInput { swipeDown() }
        compose.waitForIdle()
        assertEquals(0, reloads)
    }

    @Test
    fun `without a login there is nothing to load again`() {
        list(BodyUi(BodySamples.all, ServiceUi(ServiceState.LOGIN_NEEDED, SourceReport(SourceId.VICOACH, SyncOutcome.AUTH_EXPIRED))))
        compose.onNodeWithText("login expired", substring = true).assertExists()
        compose.onNodeWithContentDescription("Load measurements again").assertDoesNotExist()
    }
}
