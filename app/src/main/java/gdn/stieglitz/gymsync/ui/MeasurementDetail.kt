package gdn.stieglitz.gymsync.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.data.BodyPart
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.MeasurementAdvice
import gdn.stieglitz.gymsync.data.RatedValue
import gdn.stieglitz.gymsync.ui.theme.color
import gdn.stieglitz.gymsync.ui.theme.spacing
import java.time.Instant
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where the sections end, among their starts */
private const val END = 0

/** From this age on, estimates and texts say how old they are. */
private const val OLD_DAYS = 180L

/** One body measurement, compared with the one before it in [all]. */
@Composable
fun MeasurementContent(m: LedgerMeasurement, all: List<LedgerMeasurement>, modifier: Modifier = Modifier, now: Instant = Instant.now()) {
    val spacing = MaterialTheme.spacing
    val previous = m.previousIn(all)
    val service = stringResource(m.source.nameRes)
    // A different measurement starts at the top with everything closed
    key(m.ledgerId) {
        val scroll = rememberScrollState()
        val scope = rememberCoroutineScope()
        val starts = remember { mutableStateMapOf<Int, Int>() }
        val sections = listOfNotNull<Pair<Int, @Composable ColumnScope.() -> Unit>>(
            if (m.muscle != null || m.muscleParts.isNotEmpty() || m.composition.isNotEmpty() || m.fatMass != null || m.fatParts.isNotEmpty() || m.visceralFat != null)
                R.string.section_body to { BodySection(m, previous, service) } else null,
            if (m.waterInCellsKg != null || m.waterOutsideCellsKg != null || m.waterBalance != null || m.cellFitness != null || m.oxygenPercent != null)
                R.string.section_metabolism to { MetabolismSection(m, previous, service) } else null,
            if (m.heartRate != null || m.hrvMs != null) R.string.section_heart to { HeartCard(m, previous, service) } else null,
        )
        // The section below the marks; none once the page is past the last one
        val line = with(LocalDensity.current) { 120.dp.roundToPx() }
        val names = sections.map { it.first }
        // The mark tapped last, and where the page came to rest (null: still on the way). It counts until the page
        // moves again: the sections near the end do not get up to the marks
        var jump by remember { mutableStateOf<Pair<Int, Int?>?>(null) }
        val current by remember(names, line) {
            derivedStateOf {
                val y = scroll.value + line
                val tapped = jump?.takeIf { (_, rest) -> rest == null || rest == scroll.value }?.first
                when {
                    tapped != null -> tapped
                    (starts[END] ?: Int.MAX_VALUE) <= y -> null
                    // A short last section never gets up to the marks
                    scroll.value > 0 && !scroll.canScrollForward && (starts[names.lastOrNull()] ?: 0) >= scroll.value -> names.last()
                    else -> names.lastOrNull { (starts[it] ?: Int.MAX_VALUE) <= y } ?: names.firstOrNull()
                }
            }
        }
        Column(modifier.fillMaxSize()) {
            // Stays while the page scrolls. With one section there is nowhere to jump to
            if (sections.size > 1) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = spacing.lg), Arrangement.spacedBy(spacing.sm)) {
                names.forEach { name ->
                    val selected = name == current
                    val visible = remember { BringIntoViewRequester() }
                    // With large type the marks do not all fit
                    LaunchedEffect(selected) { if (selected) visible.bringIntoView() }
                    FilterChip(selected, onClick = { starts[name]?.let { y -> scope.launch {
                        val mine = Pair<Int, Int?>(name, null)
                        jump = mine
                        // Another tap may have taken over meanwhile
                        try { scroll.animateScrollTo(y) } finally { if (jump === mine) jump = name to scroll.value }
                    } } }, label = { Text(stringResource(name)) },
                        modifier = Modifier.bringIntoViewRequester(visible))
                }
            }
            Column(
                Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal = spacing.lg),
                verticalArrangement = Arrangement.spacedBy(spacing.lg),
            ) {
                Head(m, previous)
                if (historyValues(all).isNotEmpty()) DetailCard(R.string.history_title) { HistoryChart(all, m.ledgerId) }
                if (m.isRated()) Text(listOfNotNull(stringResource(R.string.ratings_by, service), if (m.scales().any { it.ranges.isNotEmpty() }) stringResource(R.string.ratings_tap) else null).joinToString(" "),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                sections.forEach { (name, content) ->
                    Column(Modifier.onPlaced { starts[name] = it.positionInParent().y.roundToInt() }, Arrangement.spacedBy(spacing.lg), content = content)
                }
                Column(Modifier.onPlaced { starts[END] = it.positionInParent().y.roundToInt() }, Arrangement.spacedBy(spacing.lg)) { Estimates(m, service, now) }
                Text(
                    if (m.inHealthConnect.isEmpty()) stringResource(R.string.body_not_in_hc) else stringResource(R.string.body_in_hc, typeNames(m.inHealthConnect)),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(spacing.lg))
            }
        }
    }
}

/** The measurement of the same service before this one. */
internal fun LedgerMeasurement.previousIn(all: List<LedgerMeasurement>) =
    all.filter { it.source == source && it.instant < instant }.maxByOrNull { it.instant }

/** What the sections show as a [RatingScale]; those with ranges can be tapped. The biological age says itself whose estimate it is. */
private fun LedgerMeasurement.scales() = listOfNotNull(muscle?.rating, fatMass?.rating, visceralFat?.rating, waterBalance, cellFitness?.rating,
    oxygenRating.takeIf { oxygenPercent != null }, heartRating.takeIf { heartRate != null }, hrvRating.takeIf { hrvMs != null })

/** The scale of the regions belongs to the figure: it is rated too, but a tap on it does nothing. */
private fun LedgerMeasurement.isRated() = scales().isNotEmpty() || muscleParts.values.any { it.rating != null }

@Composable
private fun BodySection(m: LedgerMeasurement, previous: LedgerMeasurement?, service: String) {
    if (m.muscleParts.isNotEmpty() || m.muscle?.rating != null) MusclesCard(m, previous)
    if (m.composition.isNotEmpty()) DetailCard(R.string.composition_title, about = stringResource(R.string.composition_text)) {
        CompositionBar(m.composition, m.weightKg, m.bodyFatPercent)
        m.bmi?.let { ValueRow(stringResource(R.string.body_bmi), Fmt.num1(it), modifier = Modifier.padding(horizontal = MaterialTheme.spacing.sm)) }
    }
    if (m.fatMass != null || m.fatParts.isNotEmpty()) DetailCard(R.string.fat_mass) {
        m.fatMass?.let {
            ValueWithChange("${Fmt.num1(it.value)} kg", it.value, previous?.fatMass?.value, "kg", previous)
        }
        if (m.fatParts.isNotEmpty()) FatBar(m.fatParts)
        m.fatMass?.rating?.let { RatingScale(it, "kg") }
    }
    m.visceralFat?.let { RatedCard(R.string.body_visceral_fat, R.string.visceral_fat_text, it, Fmt.num(it.value), "kg", service, previous?.visceralFat?.value, previous, digits = 2) }
}

@Composable
private fun MetabolismSection(m: LedgerMeasurement, previous: LedgerMeasurement?, service: String) {
    WaterCard(m, previous)
    m.cellFitness?.let { RatedCard(R.string.body_cell_fitness, R.string.cell_fitness_text, it, Fmt.num1(it.value), "°", service, previous?.cellFitness?.value, previous) }
    m.oxygenPercent?.let { DetailCard(R.string.body_oxygen) { Rated(RatedValue(it, m.oxygenRating), Fmt.num1(it), "%", previous?.oxygenPercent, previous) } }
}

/** @param about what the content means, behind an info button and closed at first, so the card stays small */
@Composable
private fun DetailCard(@StringRes title: Int, text: String? = null, about: String? = null, content: @Composable ColumnScope.() -> Unit) {
    val spacing = MaterialTheme.spacing
    SectionCard {
        Column(Modifier.fillMaxWidth().padding(horizontal = spacing.lg).padding(bottom = spacing.md), verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
            if (about == null) SectionTitle(stringResource(title)) else Explained(title, about)
            if (text != null) Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun Explained(@StringRes title: Int, about: String) {
    var open by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (open) R.string.state_expanded else R.string.state_collapsed)
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionTitle(stringResource(title), Modifier.weight(1f))
            IconButton(onClick = { open = !open }, Modifier.semantics { stateDescription = state }) {
                Icon(Icons.Outlined.Info, stringResource(R.string.what_it_means, stringResource(title)), tint = MaterialTheme.colorScheme.primary)
            }
        }
        AnimatedVisibility(open) { Text(about, Modifier.padding(bottom = MaterialTheme.spacing.sm), style = MaterialTheme.typography.bodyMedium) }
    }
}

// ---- Head ----

@Composable
private fun Head(m: LedgerMeasurement, previous: LedgerMeasurement?) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    // The same surface as the status on the overview
    Surface(shape = MaterialTheme.shapes.extraLarge, color = scheme.primaryContainer) {
        Column(Modifier.background(Brush.verticalGradient(listOf(scheme.primaryContainer, scheme.surfaceContainerHigh.copy(alpha = 0.6f)))).fillMaxWidth().padding(spacing.xl), verticalArrangement = Arrangement.spacedBy(spacing.md)) {
            Text("${Fmt.date(m.time)}, ${Fmt.time(m.time)}", style = MaterialTheme.typography.titleMedium, color = scheme.onPrimaryContainer)
            HeadValue(R.string.body_weight, m.weightKg, previous?.weightKg, "kg", large = true)
            // Side by side only where both fit
            BoxWithConstraints {
                val narrow = maxWidth < 260.dp * LocalDensity.current.fontScale
                if (narrow) Column(verticalArrangement = Arrangement.spacedBy(spacing.md)) {
                    HeadValue(R.string.body_fat, m.bodyFatPercent, previous?.bodyFatPercent, "%")
                    HeadValue(R.string.body_muscle, m.muscle?.value, previous?.muscle?.value, "kg")
                } else Row(horizontalArrangement = Arrangement.spacedBy(spacing.lg)) {
                    HeadValue(R.string.body_fat, m.bodyFatPercent, previous?.bodyFatPercent, "%", Modifier.weight(1f))
                    HeadValue(R.string.body_muscle, m.muscle?.value, previous?.muscle?.value, "kg", Modifier.weight(1f))
                }
            }
            Text(
                previous?.let { stringResource(R.string.body_compared_with, Fmt.date(it.time)) } ?: stringResource(R.string.body_no_previous),
                style = MaterialTheme.typography.bodySmall, color = scheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun HeadValue(@StringRes label: Int, value: Double?, before: Double?, unit: String, modifier: Modifier = Modifier, large: Boolean = false) {
    val color = MaterialTheme.colorScheme.onPrimaryContainer
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = color)
        Text(value?.let { "${Fmt.num1(it)} $unit" } ?: stringResource(R.string.body_not_measured),
            style = if (large) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineSmall, color = color)
        if (value != null && before != null) Text(changeText(value, before, unit), style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

/** Difference of the numbers as shown, with as many [digits], so it can be checked by hand. */
@Composable
internal fun changeText(value: Double, before: Double, unit: String, digits: Int = 1): String {
    val scale = if (digits == 0) 1 else if (digits == 1) 10 else 100
    val steps = Math.round(value * scale) - Math.round(before * scale)
    if (steps == 0L) return stringResource(R.string.body_unchanged)
    return "${if (steps > 0) "+" else "-"}${Fmt.num(abs(steps).toDouble() / scale)} ${if (unit == "%") stringResource(R.string.percentage_points) else unit}"
}

/** A value and next to it, or below if there is no room, how it changed. */
@Composable
internal fun ValueWithChange(text: String, value: Double, before: Double?, unit: String, previous: LedgerMeasurement?, digits: Int = 1) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.sm)) {
        Text(text, Modifier.alignByBaseline(), style = MaterialTheme.typography.headlineSmall)
        Change(value, before, unit, previous, Modifier.alignByBaseline(), digits)
    }

/** How a value changed since the measurement [previous], if that had it. */
@Composable
private fun Change(value: Double, before: Double?, unit: String, previous: LedgerMeasurement?, modifier: Modifier = Modifier, digits: Int = 1) {
    if (before == null || previous == null) return
    Text(stringResource(R.string.part_change, changeText(value, before, unit, digits), Fmt.date(previous.time)),
        modifier, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

// ---- Muscles ----

/** As in the figure, which is seen from the front: the right side of the person first. */
private val PART_ORDER = listOf(BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM, BodyPart.TRUNK, BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG)

@StringRes
private fun BodyPart.label() = when (this) {
    BodyPart.LEFT_ARM -> R.string.part_left_arm
    BodyPart.RIGHT_ARM -> R.string.part_right_arm
    BodyPart.TRUNK -> R.string.part_trunk
    BodyPart.LEFT_LEG -> R.string.part_left_leg
    BodyPart.RIGHT_LEG -> R.string.part_right_leg
}

@Composable
private fun MusclesCard(m: LedgerMeasurement, previous: LedgerMeasurement?) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    var selected by rememberSaveable { mutableStateOf<BodyPart?>(null) }
    // Figure, list and bars share one choice; the place below the figure tells about it
    val select: (BodyPart) -> Unit = { part -> selected = part.takeIf { it != selected } }
    val missing = stringResource(R.string.body_not_measured)
    val texts = BodyPart.entries.associateWith { part ->
        m.muscleParts[part]?.let { v -> listOfNotNull("${Fmt.num1(v.value)} kg", v.rating?.let { ratingText(it) }).joinToString(", ") } ?: missing
    }
    val description = stringResource(R.string.figure_description, PART_ORDER.map { "${stringResource(it.label())} ${texts[it]}" }.joinToString("; "))
    // Without a rating a region has a neutral fill, not the colour of a level
    val colors = m.muscleParts.mapValues { (_, v) -> v.rating?.color() ?: scheme.surfaceContainerHighest }

    DetailCard(R.string.muscles_title) {
        m.muscle?.let { total ->
            ValueRow(stringResource(R.string.muscles_total), "${Fmt.num1(total.value)} kg")
            total.rating?.let { RatingScale(it, "kg") }
        }
        if (m.muscleParts.isEmpty()) return@DetailCard
        Text(stringResource(R.string.muscles_hint), Modifier.padding(top = spacing.sm), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
        Figure(m, colors, selected, description, Modifier.align(Alignment.CenterHorizontally), select)
        // Always there, so nothing below it jumps when a region is chosen
        Box(
            Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(scheme.surfaceContainerHigh).heightIn(min = 88.dp)
                .padding(spacing.md).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
            contentAlignment = Alignment.CenterStart,
        ) {
            AnimatedContent(selected, transitionSpec = Motion.swapUp(), label = "region") { part ->
                if (part == null) Text(stringResource(R.string.region_hint), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                else Column(Modifier.fillMaxWidth()) {
                    LabelValue(Modifier, stringResource(part.label()), checkNotNull(texts[part]), null)
                    PartDetails(part, m, previous)
                }
            }
        }
        m.muscleParts.values.mapNotNull { it.rating?.steps }.distinct().singleOrNull()?.let { steps ->
            // The scale of the chosen region; without one it explains the colours
            val chosen = selected?.let(m.muscleParts::get)?.takeIf { it.rating != null }
            val levels = chosen?.rating?.ranges.orEmpty().mapIndexed { i, range -> "${stringResource(R.string.rating_level, i + 1)}: ${rangeText(range, "kg")}" }
            ScaleBar(steps, chosen?.rating, tag = "region_scale",
                description = chosen?.rating?.let { (listOf(ratingText(it)) + levels).joinToString(". ") }
                    ?: "${stringResource(R.string.rating_level, 1)}: ${stringResource(R.string.rating_worse)}, ${stringResource(R.string.rating_level, steps)}: ${stringResource(R.string.rating_better)}")
        }
        Column(Modifier.selectableGroup()) {
            PART_ORDER.forEach { part ->
                val value = m.muscleParts[part]
                SelectableValue(stringResource(part.label()), checkNotNull(texts[part]), part == selected, { select(part) }, enabled = value != null) {
                    Spacer(Modifier.size(12.dp).clip(CircleShape).background(value?.rating?.color() ?: scheme.surfaceContainerHighest))
                }
            }
        }
        Sides(R.string.compare_arms, m, BodyPart.RIGHT_ARM, BodyPart.LEFT_ARM, selected, select)
        Sides(R.string.compare_legs, m, BodyPart.RIGHT_LEG, BodyPart.LEFT_LEG, selected, select)
    }
}

/** Height at which the values stand next to the figure, as a share of it: beside the arms, the trunk and the legs. */
private const val ARM_AT = 0.36f
private const val TRUNK_AT = 0.33f
private const val LEG_AT = 0.72f

/** The figure with the weight of each region. The figure's description says the same, so the numbers are hidden from TalkBack. */
@Composable
private fun Figure(m: LedgerMeasurement, colors: Map<BodyPart, Color>, selected: BodyPart?, description: String, modifier: Modifier, onSelect: (BodyPart) -> Unit) {
    val spacing = MaterialTheme.spacing
    // Larger type has no room beside the figure; the list below has every number
    val numbers = LocalDensity.current.fontScale <= 1.3f
    Column(modifier.widthIn(max = 320.dp).fillMaxWidth()) {
        // Seen from the front: the right side of the person is on the left
        Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(R.string.side_right, R.string.side_left).forEach {
                Text(stringResource(it), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
            }
        }
        Box(Modifier.fillMaxWidth()) {
            BodyFigure(colors, selected, description, Modifier.align(Alignment.TopCenter).width(180.dp), onSelect = onSelect)
            if (numbers) Box(Modifier.matchParentSize().clearAndSetSemantics { }) {
                val value: @Composable (BodyPart, Float, Float) -> Unit = { part, x, y ->
                    m.muscleParts[part]?.let {
                        val chip = part == BodyPart.TRUNK
                        Column(
                            // The number is as good a target as the region it belongs to
                            Modifier.align(BiasAlignment(x, 2 * y - 1)).clip(MaterialTheme.shapes.small).clickable { onSelect(part) }
                                .then(if (part == selected) Modifier.background(MaterialTheme.colorScheme.secondaryContainer) else Modifier)
                                .then(if (chip) Modifier else Modifier.padding(horizontal = spacing.xs, vertical = spacing.sm))
                                .then(if (chip) Modifier.clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerLow).padding(horizontal = spacing.sm, vertical = spacing.xs) else Modifier),
                            horizontalAlignment = if (x < 0) Alignment.Start else if (x > 0) Alignment.End else Alignment.CenterHorizontally,
                        ) {
                            Text("${Fmt.num1(it.value)} kg", style = MaterialTheme.typography.titleSmall)
                            it.rating?.let { r -> Text(stringResource(R.string.rating_level, r.position), style = MaterialTheme.typography.labelSmall) }
                        }
                    }
                }
                value(BodyPart.RIGHT_ARM, -1f, ARM_AT); value(BodyPart.LEFT_ARM, 1f, ARM_AT)
                value(BodyPart.TRUNK, 0f, TRUNK_AT)
                value(BodyPart.RIGHT_LEG, -1f, LEG_AT); value(BodyPart.LEFT_LEG, 1f, LEG_AT)
            }
        }
    }
}

/** Share of all muscles and change since the measurement before, as far as both are known. */
@Composable
private fun PartDetails(part: BodyPart, m: LedgerMeasurement, previous: LedgerMeasurement?, modifier: Modifier = Modifier) {
    val rated = m.muscleParts[part] ?: return
    val value = rated.value
    val total = m.muscle?.value
    val before = previous?.muscleParts?.get(part)?.value
    val details = listOfNotNull(
        rated.rating?.let { r -> r.ranges.getOrNull(r.position - 1)?.let { "${stringResource(R.string.rating_level, r.position)}: ${rangeText(it, "kg")}" } },
        // Of the muscles, not of the body: the percentages of the service mean the latter
        if (total != null && total >= value) stringResource(R.string.part_share, "${Fmt.num1(value / total * 100)} %") else null,
        if (before != null) stringResource(R.string.part_change, changeText(value, before, "kg"), Fmt.date(previous.time)) else null,
    )
    if (details.isNotEmpty()) Text(details.joinToString(" · "), modifier.padding(top = MaterialTheme.spacing.xs), style = MaterialTheme.typography.bodySmall)
}

/** Both sides next to each other, ordered as in the figure, only if both were measured. Numbers without any interpretation. */
@Composable
private fun Sides(@StringRes title: Int, m: LedgerMeasurement, right: BodyPart, left: BodyPart, selected: BodyPart?, onSelect: (BodyPart) -> Unit) {
    val rightKg = m.muscleParts[right]?.value ?: return
    val leftKg = m.muscleParts[left]?.value ?: return
    val sides = listOf(right, left)
    Spacer(Modifier.height(MaterialTheme.spacing.sm))
    // The same choice as in the figure: whoever taps the right arm here sees it there too
    SplitBar(stringResource(title), stringResource(R.string.side_right) to rightKg, stringResource(R.string.side_left) to leftKg,
        sides.indexOf(selected).takeIf { it >= 0 }, { i -> (i?.let(sides::get) ?: selected)?.let(onSelect) }, lines = false)
}

// ---- Values with a rating, water, heart ----

@Composable
private fun RatedCard(@StringRes title: Int, @StringRes about: Int, value: RatedValue, number: String, unit: String, service: String, before: Double?, previous: LedgerMeasurement?, digits: Int = 1) =
    DetailCard(title, about = stringResource(about, service)) { Rated(value, number, unit, before, previous, digits) }

@Composable
private fun Rated(value: RatedValue, number: String, unit: String, before: Double? = null, previous: LedgerMeasurement? = null, digits: Int = 1) {
    ValueWithChange("$number $unit", value.value, before, unit, previous, digits)
    value.rating?.let { RatingScale(it, unit) }
}

/** Water outside the cells in percent of all water. */
private fun LedgerMeasurement.outsideShare(): Double? {
    val inside = waterInCellsKg ?: return null
    val outside = waterOutsideCellsKg ?: return null
    return outside / (inside + outside) * 100
}

@Composable
private fun WaterCard(m: LedgerMeasurement, previous: LedgerMeasurement?) {
    val inside = m.waterInCellsKg
    val outside = m.waterOutsideCellsKg
    if (inside == null && outside == null && m.waterBalance == null) return
    DetailCard(R.string.water_title) {
        var selected by rememberSaveable { mutableStateOf<Int?>(null) }
        val missing = stringResource(R.string.body_not_measured)
        if (inside != null && outside != null) SplitBar(stringResource(R.string.whole_water), stringResource(R.string.water_inside) to inside, stringResource(R.string.water_outside) to outside, selected, { selected = it })
        else if (inside != null || outside != null) {
            ValueRow(stringResource(R.string.water_inside), inside?.let { "${Fmt.num1(it)} kg" } ?: missing)
            ValueRow(stringResource(R.string.water_outside), outside?.let { "${Fmt.num1(it)} kg" } ?: missing)
        }
        m.waterBalance?.let {
            Text(stringResource(R.string.water_balance), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = MaterialTheme.spacing.sm))
            // What vicoach rates here is the water outside the cells as a share of all water
            m.outsideShare()?.let { share ->
                Text(stringResource(R.string.water_balance_text), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                ValueWithChange("${Fmt.num1(share)} %", share, previous?.outsideShare(), "%", previous)
            }
            RatingScale(it, "%")
        }
    }
}

@Composable
private fun HeartCard(m: LedgerMeasurement, previous: LedgerMeasurement?, service: String) {
    val missing = stringResource(R.string.body_not_measured)
    DetailCard(R.string.heart_title) {
        val rate = m.heartRate?.let { stringResource(R.string.bpm, Fmt.num(Math.round(it).toDouble())) }
        ValueRow(stringResource(R.string.metric_heart_rate), rate ?: missing)
        m.heartRate?.let { Change(it, previous?.heartRate, stringResource(R.string.unit_bpm), previous, digits = 0) }
        if (rate != null) m.heartRating?.let { RatingScale(it, stringResource(R.string.unit_bpm)) }
        val hrv = m.hrvMs?.let { "${Fmt.num1(it)} ms" }
        ValueRow(stringResource(R.string.body_hrv), hrv ?: missing, modifier = Modifier.padding(top = MaterialTheme.spacing.sm))
        if (m.hrvMs == null || hrv == null) return@DetailCard
        Change(m.hrvMs, previous?.hrvMs, "ms", previous)
        m.hrvRating?.let { RatingScale(it, "ms") }
        // The own range says more about a person than that of everybody, so the bar shows it if there is one
        val texts = listOfNotNull(
            m.hrvOwnNormal?.let { stringResource(R.string.hrv_own_normal, service, Fmt.num1(it.min), Fmt.num1(it.max)) },
            m.hrvNormal?.let { stringResource(R.string.hrv_normal, service, Fmt.num1(it.min), Fmt.num1(it.max)) },
        )
        (m.hrvOwnNormal ?: m.hrvNormal)?.let { RangeBar(m.hrvMs, it, "$hrv, ${texts.first()}") }
        texts.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

// ---- What the service concludes: closed at first, the caveat before the content ----

@Composable
private fun Estimates(m: LedgerMeasurement, service: String, now: Instant) {
    val by = stringResource(R.string.estimate_by, service)
    val date = Fmt.date(m.time)
    val color = MaterialTheme.colorScheme.surfaceContainerLow
    m.bioAge?.let {
        ExpandableCard(stringResource(R.string.bio_age_title), sub = by, color = color) {
            Caveat(stringResource(R.string.bio_age_note, service))
            Rated(it, Fmt.num1(it.value), stringResource(R.string.years))
        }
    }
    m.trainingZones?.let {
        ExpandableCard(stringResource(R.string.zones_title), sub = by, color = color) {
            Caveat(stringResource(R.string.zones_note, service, date), ageText(m, now))
            ZoneBand(it, service)
        }
    }
    m.advice?.let {
        ExpandableCard(stringResource(R.string.advice_title), sub = by, color = color) {
            Caveat(stringResource(R.string.advice_note, service, date), ageText(m, now))
            it.items.forEachIndexed { i, item ->
                if (i > 0) HorizontalDivider()
                AdviceItem(item)
            }
        }
    }
}

/** Plain text on purpose: whatever the service sends is shown as it is and never interpreted. */
@Composable
private fun AdviceItem(item: MeasurementAdvice.Item) {
    Column(verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
        if (item.title.isNotEmpty()) Text(item.title, style = MaterialTheme.typography.titleSmall)
        if (item.what.isNotEmpty()) Text(item.what, style = MaterialTheme.typography.bodyMedium)
        if (item.how.isNotEmpty()) Text(item.how, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Caveat(text: String, age: String? = null) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = scheme.secondaryContainer) {
        Row(Modifier.padding(spacing.md)) {
            Icon(Icons.Filled.Info, null, Modifier.size(20.dp), tint = scheme.onSecondaryContainer)
            Spacer(Modifier.width(spacing.sm))
            Column(verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                if (age != null) Text(age, style = MaterialTheme.typography.titleSmall, color = scheme.onSecondaryContainer)
                Text(text, style = MaterialTheme.typography.bodySmall.hyphenated(), color = scheme.onSecondaryContainer)
            }
        }
    }
}

/** null while the measurement is recent. */
@Composable
private fun ageText(m: LedgerMeasurement, now: Instant): String? {
    if (ChronoUnit.DAYS.between(m.instant, now) <= OLD_DAYS) return null
    val from = m.instant.atOffset(ZoneOffset.UTC)
    val to = now.atOffset(ZoneOffset.UTC)
    val years = ChronoUnit.YEARS.between(from, to).toInt()
    if (years >= 2) return pluralStringResource(R.plurals.old_years, years, years)
    val months = ChronoUnit.MONTHS.between(from, to).toInt()
    return pluralStringResource(R.plurals.old_months, months, months)
}
