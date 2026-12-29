package gdn.stieglitz.gymsync.ui

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.Rating
import gdn.stieglitz.gymsync.data.TissueKind
import gdn.stieglitz.gymsync.data.TrainingZones
import gdn.stieglitz.gymsync.data.ValueRange
import gdn.stieglitz.gymsync.data.ZoneKind
import gdn.stieglitz.gymsync.ui.theme.levelColor
import gdn.stieglitz.gymsync.ui.theme.pairColors
import gdn.stieglitz.gymsync.ui.theme.spacing
import gdn.stieglitz.gymsync.ui.theme.tissueColor
import gdn.stieglitz.gymsync.ui.theme.zoneColor
import kotlin.math.abs

/*
 * Graphics of a body measurement. Each has the values it shows as text next to it or as its
 * contentDescription, so nothing depends on seeing a colour.
 */

private val GAP = 2.dp

/** 0 to 1 once per [key], starting when [revealWhenSeen] says so; at once with system animations off. */
@Composable
internal fun rememberReveal(key: Any?): Reveal = remember(key) { Reveal() }.also { reveal ->
    LaunchedEffect(reveal, reveal.seen) { if (reveal.seen) reveal.progress.animateTo(1f, Motion.reveal()) }
}

internal class Reveal {
    var seen by mutableStateOf(false)
    val progress = Animatable(0f)
    val value get() = progress.value
}

/** The page is laid out as a whole, so without this a graphic further down would be done before anybody scrolls to it. */
internal fun Modifier.revealWhenSeen(reveal: Reveal) = onGloballyPositioned {
    if (!reveal.seen && seenEnough(it.boundsInWindow().height, it.size.height, it.findRootCoordinates().size.height)) reveal.seen = true
}

/** Half of the graphic, or a quarter of the window: in split screen a tall graphic never fits by half. */
internal fun seenEnough(visible: Float, height: Int, window: Int) = visible > 0 && visible >= minOf(height / 2f, window / 4f)

@Composable
fun ratingText(rating: Rating): String = stringResource(R.string.rating_step, rating.position, rating.steps)

/** The scale of the service: steps of the same width, because it does not say where their limits are. */
@Composable
fun RatingScale(rating: Rating, serviceName: String, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val text = ratingText(rating)
    val colors = (1..rating.steps).map { levelColor(it, rating.steps) }
    val reveal = rememberReveal(rating)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
        Canvas(Modifier.fillMaxWidth().height(20.dp).testTag("scale").revealWhenSeen(reveal).semantics { contentDescription = text }) {
            val gap = GAP.toPx()
            val step = (size.width - gap * (rating.steps - 1)) / rating.steps
            val bar = 8.dp.toPx()
            val top = (size.height - bar) / 2
            colors.forEachIndexed { i, color ->
                segment(color, Rect(Offset(i * (step + gap), top), Size(step, bar)), i == 0, i == colors.lastIndex)
            }
            val center = Offset((rating.position - 1) * reveal.value * (step + gap) + step / 2, size.height / 2)
            drawCircle(scheme.surfaceContainerLow, 10.dp.toPx(), center)
            drawCircle(scheme.onSurface, 8.dp.toPx(), center)
            drawCircle(scheme.surfaceContainerLow, 3.dp.toPx(), center)
        }
        Text(stringResource(R.string.rating_step_by, text, serviceName), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
}

/** Rounded only at the outer ends of a bar. */
private fun DrawScope.segment(color: Color, rect: Rect, first: Boolean, last: Boolean) {
    if (rect.width <= 0) return
    val r = CornerRadius(4.dp.toPx())
    val none = CornerRadius.Zero
    drawPath(Path().apply { addRoundRect(RoundRect(rect, if (first) r else none, if (last) r else none, if (last) r else none, if (first) r else none)) }, color)
}

@Composable
private fun Swatch(color: Color?) {
    val shape = RoundedCornerShape(3.dp)
    Box(Modifier.size(12.dp).clip(shape).background(color ?: MaterialTheme.colorScheme.surfaceContainerHighest))
}

/** Name on the left, value on the right; with large type the value stands below. One stop for TalkBack. */
@Composable
fun ValueRow(label: String, value: String, swatch: Color? = null, showSwatch: Boolean = swatch != null) {
    LabelValue(Modifier.semantics(mergeDescendants = true) {}, label, value, if (showSwatch) { { Swatch(swatch) } } else null)
}

/** Long German words break at a syllable instead of anywhere. */
internal fun TextStyle.hyphenated() = copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph)

/** From this font scale on, every value stands below its label, so a list does not switch between both layouts. */
private const val STACK_FROM = 1.3f

@Composable
internal fun LabelValue(modifier: Modifier, label: String, value: String, mark: (@Composable () -> Unit)?) {
    val spacing = MaterialTheme.spacing
    val name = MaterialTheme.typography.bodyMedium.hyphenated()
    val number = MaterialTheme.typography.titleSmall
    val stacked = LocalDensity.current.fontScale > STACK_FROM
    Row(modifier.fillMaxWidth().padding(vertical = if (stacked) spacing.xs else 0.dp), verticalAlignment = Alignment.CenterVertically) {
        if (mark != null) { mark(); Spacer(Modifier.width(spacing.sm)) }
        if (stacked) Column { Text(label, style = name); Text(value, style = number) }
        else {
            Text(label, Modifier.weight(1f).padding(end = spacing.md), style = name)
            Text(value, style = number)
        }
    }
}

/** A line that belongs to a part of a graphic: a tap marks both. [details] open below it. */
@Composable
internal fun SelectableValue(
    label: String,
    value: String,
    selected: Boolean,
    onClick: () -> Unit,
    enabled: Boolean = true,
    details: @Composable () -> Unit = {},
    mark: @Composable () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val background by animateColorAsState(if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow, tween(Motion.SHORT), label = "row")
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).drawBehind { drawRect(background) }
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = MaterialTheme.spacing.sm, vertical = MaterialTheme.spacing.xs),
        verticalArrangement = Arrangement.Center,
    ) {
        LabelValue(Modifier, label, value, mark)
        details()
    }
}

/** Part of a bar, from and to as a share of its width. */
internal data class Segment(val from: Float, val to: Float, val color: Color)

/** The segment at [x], a share of the width. One narrower than [min] is easier to hit than it looks, at the cost of a wide neighbour. */
internal fun segmentAt(segments: List<Segment>, x: Float, min: Float): Int? {
    fun Segment.thin() = to - from < min
    val hit = segments.indexOfFirst { x >= it.from && x < it.to }
    if (hit >= 0 && segments[hit].thin()) return hit
    return segments.indices.filter { segments[it].thin() && abs(x - (segments[it].from + segments[it].to) / 2) <= min / 2 }
        .minByOrNull { abs(x - (segments[it].from + segments[it].to) / 2) } ?: hit.takeIf { it >= 0 }
}

/**
 * A bar whose parts can be tapped, or explored by dragging. The marked part grows and gets a frame,
 * like a region of the body figure; the others keep their colour, because it carries meaning.
 *
 * @param revealFrom where the bar starts to grow, as a share of its width
 */
@Composable
internal fun SegmentBar(
    segments: List<Segment>,
    selected: Int?,
    description: String,
    tag: String,
    revealKey: Any?,
    empty: Color? = null,
    revealFrom: Float = 0f,
    onSelect: (Int?) -> Unit,
) {
    val frame = MaterialTheme.colorScheme.onSurface
    val reveal = rememberReveal(revealKey)
    val marked by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val grown = segments.indices.map { animateFloatAsState(if (it == selected) 1f else 0f, tween(Motion.SHORT), label = "segment") }
    Canvas(
        // As high as a finger needs; the bar itself is thinner
        Modifier.fillMaxWidth().height(48.dp).testTag(tag).revealWhenSeen(reveal).semantics { contentDescription = description }
            .pointerInput(segments) {
                detectTapGestures { p -> segmentAt(segments, p.x / size.width, 24.dp.toPx() / size.width)?.let { select(if (it == marked) null else it) } }
            }
            // Only sideways, so the page still scrolls from here
            .pointerInput(segments) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    segmentAt(segments, change.position.x / size.width, 0f)?.let { if (it != marked) select(it) }
                }
            },
    ) {
        val r = reveal.value
        fun rect(s: Segment, i: Int, grow: Float): Rect {
            val height = 24.dp.toPx() + 8.dp.toPx() * grow
            val gap = if (i < segments.lastIndex || s.to < 0.999f) GAP.toPx() else 0f
            return Rect(Offset(s.from * size.width, (size.height - height) / 2), Size((s.to - s.from) * size.width - gap, height))
        }
        // The frame of a part at the edge may stand out a little, so the clip only holds while the bar grows
        clipRect(left = if (r < 1) size.width * revealFrom * (1 - r) else -GAP.toPx(), right = if (r < 1) size.width * (revealFrom + (1 - revealFrom) * r) else size.width + GAP.toPx()) {
            if (empty != null) segment(empty, rect(Segment(0f, 1f, empty), segments.size, 0f), first = true, last = true)
            segments.forEachIndexed { i, s -> segment(s.color, rect(s, i, grown[i].value), i == 0, i == segments.lastIndex && empty == null) }
            segments.forEachIndexed { i, s ->
                val grow = grown[i].value
                if (grow > 0) rect(s, i, grow).let { drawRoundRect(frame, it.topLeft, it.size, CornerRadius(4.dp.toPx()), Stroke(2.dp.toPx()), alpha = grow) }
            }
        }
    }
}

@StringRes
private fun TissueKind.label() = when (this) {
    TissueKind.WATER -> R.string.tissue_water
    TissueKind.MUSCLE_PROTEIN -> R.string.tissue_muscle_protein
    TissueKind.PASSIVE_TISSUE -> R.string.tissue_passive
    TissueKind.ESSENTIAL_FAT -> R.string.tissue_essential_fat
    TissueKind.FAT_RESERVE -> R.string.tissue_fat_reserve
    TissueKind.EXCESS_FAT -> R.string.tissue_excess_fat
}

/** Shares of [CompositionBar] in percent, null if they are more than a whole and a bar would lie. */
internal fun compositionShares(composition: Map<TissueKind, Double>): List<Pair<TissueKind, Double>>? =
    TissueKind.entries.mapNotNull { k -> composition[k]?.let { k to it } }.takeIf { shares -> shares.sumOf { it.second } in 0.1..101.0 }

/**
 * What the body is made of. A share that is missing leaves a gap at the end instead of a full bar.
 *
 * @param weightKg weight at the measurement, to say what a share is in kilograms
 */
@Composable
fun CompositionBar(composition: Map<TissueKind, Double>, weightKg: Double? = null) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val shares = compositionShares(composition)
    val total = shares?.sumOf { it.second } ?: 0.0
    val incomplete = composition.size < TissueKind.entries.size || total < 99
    var selected by rememberSaveable { mutableStateOf<TissueKind?>(null) }
    val texts = TissueKind.entries.associateWith { k ->
        composition[k]?.let { "${Fmt.num1(it)} %" } ?: stringResource(R.string.body_not_measured)
    }
    val description = TissueKind.entries.map { "${stringResource(it.label())} ${texts[it]}" }.joinToString(", ")
    if (shares != null) {
        val whole = maxOf(100.0, total)
        val ends = shares.runningFold(0.0) { sum, (_, share) -> sum + share }
        val segments = shares.mapIndexed { i, (kind, _) ->
            val last = i == shares.lastIndex && !incomplete
            Segment((ends[i] / whole).toFloat(), if (last) 1f else (ends[i + 1] / whole).toFloat(), tissueColor(kind))
        }
        SegmentBar(segments, shares.indexOfFirst { it.first == selected }.takeIf { it >= 0 }, description, "composition", composition,
            empty = scheme.surfaceContainerHighest.takeIf { incomplete }) { selected = it?.let { i -> shares[i].first } }
        if (incomplete) Text(stringResource(R.string.composition_incomplete), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
    Column(Modifier.selectableGroup()) {
        TissueKind.entries.forEach { kind ->
            val share = composition[kind]
            SelectableValue(stringResource(kind.label()), checkNotNull(texts[kind]), kind == selected, { selected = if (selected == kind) null else kind },
                enabled = share != null && shares != null,
                details = {
                    AnimatedVisibility(kind == selected && share != null && weightKg != null) {
                        if (share != null && weightKg != null) Text(
                            stringResource(R.string.share_in_kg, Fmt.num1(weightKg * share / 100), Fmt.num1(weightKg)),
                            Modifier.padding(start = 20.dp, top = spacing.xs), style = MaterialTheme.typography.bodySmall)
                    }
                }) { Swatch(share?.let { tissueColor(kind) }) }
        }
    }
}

/** Two parts of one whole. A tap on the bar marks the line and the other way round. */
@Composable
fun SplitBar(
    left: Pair<String, Double>,
    right: Pair<String, Double>,
    selected: Int?,
    onSelect: (Int?) -> Unit,
    text: (Double, share: Double) -> String,
) {
    val part = (left.second / (left.second + right.second)).toFloat()
    val share = Math.round(left.second / (left.second + right.second) * 1000) / 10.0
    val rows = listOf(left.first to text(left.second, share), right.first to text(right.second, 100 - share))
    val colors = pairColors().toList()
    Column {
        SegmentBar(listOf(Segment(0f, part, colors[0]), Segment(part, 1f, colors[1])), selected,
            rows.joinToString(", ") { "${it.first} ${it.second}" }, "split", left to right, revealFrom = part, onSelect = onSelect)
        Column(Modifier.selectableGroup()) {
            rows.forEachIndexed { i, (label, value) ->
                SelectableValue(label, value, i == selected, { onSelect(if (i == selected) null else i) }) { Swatch(colors[i]) }
            }
        }
    }
}

/** A value in front of the range that counts as normal. */
@Composable
fun RangeBar(value: Double, normal: ValueRange, description: String) {
    val scheme = MaterialTheme.colorScheme
    Canvas(Modifier.fillMaxWidth().height(20.dp).semantics { contentDescription = description }) {
        val end = maxOf(normal.max, value) * 1.15
        fun x(v: Double) = (v / end).toFloat() * size.width
        val bar = 8.dp.toPx()
        val top = (size.height - bar) / 2
        val corner = CornerRadius(4.dp.toPx())
        drawRoundRect(scheme.surfaceContainerHighest, Offset(0f, top), Size(size.width, bar), corner)
        drawRoundRect(scheme.primary.copy(alpha = 0.45f), Offset(x(normal.min), top), Size(x(normal.max) - x(normal.min), bar), corner)
        val center = Offset(x(value).coerceIn(8.dp.toPx(), size.width - 8.dp.toPx()), size.height / 2)
        drawCircle(scheme.surfaceContainerLow, 10.dp.toPx(), center)
        drawCircle(scheme.onSurface, 8.dp.toPx(), center)
        drawCircle(scheme.surfaceContainerLow, 3.dp.toPx(), center)
    }
}

@StringRes
internal fun ZoneKind.label() = when (this) {
    ZoneKind.REGENERATIVE -> R.string.zone_regenerative
    ZoneKind.BASIC_EXTENSIVE -> R.string.zone_basic_extensive
    ZoneKind.BASIC_INTENSIVE -> R.string.zone_basic_intensive
    ZoneKind.DEVELOPMENT -> R.string.zone_development
    ZoneKind.PEAK -> R.string.zone_peak
}

/** Heart rate zones on one band, to scale; each starts where the one before ends. */
@Composable
fun ZoneBand(zones: TrainingZones, serviceName: String) {
    val kinds = ZoneKind.entries.zip(zones.upTo)
    val limits = listOf(zones.from) + zones.upTo
    fun bpm(v: Double) = Fmt.num(Math.round(v).toDouble())
    val rows = kinds.mapIndexed { i, (kind, _) ->
        val range = stringResource(R.string.zone_range, bpm(limits[i]), bpm(limits[i + 1]))
        Triple(kind, stringResource(kind.label()), range)
    }
    val colors = kinds.indices.map { zoneColor(it + 1, kinds.size) }
    val description = rows.joinToString(", ") { "${it.second} ${it.third}" }
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    val span = limits.last() - limits.first()
    fun x(v: Double) = ((v - limits.first()) / span).toFloat()
    SegmentBar(colors.mapIndexed { i, color -> Segment(x(limits[i]), x(limits[i + 1]), color) }, selected, description, "zones", zones) { selected = it }
    Column(Modifier.selectableGroup()) {
        rows.forEachIndexed { i, (kind, label, range) ->
            SelectableValue(label, range, i == selected, { selected = if (selected == i) null else i }, details = {
                if (kind in zones.notRecommended) Text(stringResource(R.string.zone_not_recommended, serviceName), Modifier.padding(start = 20.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }) { Swatch(colors[i]) }
        }
    }
}

/** What the history can show. */
enum class HistoryValue(@StringRes val label: Int, val unit: String, val of: (LedgerMeasurement) -> Double?) {
    WEIGHT(R.string.body_weight, "kg", { it.weightKg }),
    BODY_FAT(R.string.body_fat, "%", { it.bodyFatPercent }),
    MUSCLE(R.string.body_muscle, "kg", { it.muscle?.value }),
    VISCERAL_FAT(R.string.body_visceral_fat, "kg", { it.visceralFat?.value }),
}

/** What at least two of the [measurements] have; one point is no history. */
internal fun historyValues(measurements: List<LedgerMeasurement>) =
    HistoryValue.entries.filter { v -> measurements.count { v.of(it) != null } > 1 }

/**
 * All measurements over time. The axis is to scale, because years can lie between two of them, and
 * the lines are straight: nobody knows what happened in between.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HistoryChart(measurements: List<LedgerMeasurement>, currentId: String) {
    val spacing = MaterialTheme.spacing
    val available = historyValues(measurements)
    var picked by rememberSaveable { mutableStateOf(available.first()) }
    val value = picked.takeIf { it in available } ?: available.first()
    Column(verticalArrangement = Arrangement.spacedBy(spacing.sm)) {
        FlowRow(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(spacing.sm)) {
            available.forEach { v ->
                FilterChip(selected = v == value, onClick = { picked = v }, label = { Text(stringResource(v.label)) },
                    modifier = Modifier.semantics { role = Role.RadioButton })
            }
        }
        key(value) { HistoryPlot(value, measurements.filter { value.of(it) != null }.sortedBy { it.instant }, currentId) }
    }
}

@Composable
private fun HistoryPlot(value: HistoryValue, points: List<LedgerMeasurement>, currentId: String) {
    val scheme = MaterialTheme.colorScheme
    val values = remember(points) { points.map { checkNotNull(value.of(it)) } }
    val times = remember(points) { points.map { it.instant.toEpochMilli() } }
    val axis = remember(points) { ChartAxis.of(values, fromZero = false, minStep = 0.1) }
    var selected by remember(points) { mutableStateOf(points.indexOfFirst { it.ledgerId == currentId }.takeIf { it >= 0 } ?: points.lastIndex) }
    fun text(i: Int) = "${Fmt.date(points[i].time)}: ${Fmt.num1(values[i])} ${value.unit}"

    Text(text(selected), style = MaterialTheme.typography.titleSmall)
    val description = stringResource(R.string.history_description, stringResource(value.label), points.indices.joinToString("; ", transform = ::text))
    val reveal = rememberReveal(points)
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val yLabels = remember(axis, style) { axis.ticks.map { it to measurer.measure(Fmt.num1(it), style) } }
    val from = remember(points, style) { measurer.measure(Fmt.date(points.first().time), style) }
    val to = remember(points, style) { measurer.measure(Fmt.date(points.last().time), style) }
    val gutter = yLabels.maxOf { it.second.size.width }

    Canvas(
        Modifier.fillMaxWidth().height(200.dp).testTag("history").revealWhenSeen(reveal).semantics { contentDescription = description }
            .pointerInput(points, gutter) {
                val plot = Plot(gutter + 8.dp.toPx() + DOT.toPx(), size.width - DOT.toPx(), times)
                detectTapGestures { selected = plot.nearest(it.x) }
            }
            // Only sideways, so the page still scrolls from here
            .pointerInput(points, gutter) {
                val plot = Plot(gutter + 8.dp.toPx() + DOT.toPx(), size.width - DOT.toPx(), times)
                detectHorizontalDragGestures { change, _ -> change.consume(); selected = plot.nearest(change.position.x) }
            },
    ) {
        val edge = gutter + 8.dp.toPx()
        val plot = Plot(edge + DOT.toPx(), size.width - DOT.toPx(), times)
        val labelHeight = yLabels.first().second.size.height
        val top = labelHeight / 2f
        val height = size.height - labelHeight * 1.5f - 8.dp.toPx()
        fun y(v: Double) = top + ((axis.max - v) / (axis.max - axis.min)).toFloat() * height
        yLabels.forEach { (v, label) ->
            drawLine(scheme.outlineVariant, Offset(edge, y(v)), Offset(size.width, y(v)), 1.dp.toPx())
            drawText(label, topLeft = Offset(gutter - label.size.width.toFloat(), y(v) - label.size.height / 2f))
        }
        drawText(from, topLeft = Offset(edge, size.height - from.size.height))
        // Large type on a narrow display: the first date and the list of values have to do
        if (edge + from.size.width + 8.dp.toPx() + to.size.width <= size.width)
            drawText(to, topLeft = Offset(size.width - to.size.width, size.height - to.size.height))

        fun at(i: Int) = Offset(plot.x(i), y(values[i]))
        drawLine(scheme.outline, Offset(at(selected).x, top), Offset(at(selected).x, top + height), 1.dp.toPx())
        clipRect(right = size.width * reveal.value) {
            val line = Path().apply { points.indices.forEach { i -> if (i == 0) moveTo(at(i).x, at(i).y) else lineTo(at(i).x, at(i).y) } }
            drawPath(line, scheme.primary, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            points.indices.forEach { i ->
                val radius = if (i == selected) DOT.toPx() else 4.dp.toPx()
                drawCircle(scheme.surfaceContainerLow, radius + 2.dp.toPx(), at(i))
                drawCircle(scheme.primary, radius, at(i))
                if (i == selected) drawCircle(scheme.surfaceContainerLow, 2.5.dp.toPx(), at(i))
            }
        }
    }
    Text(stringResource(R.string.history_hint), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
}

private val DOT = 6.dp

/** Where the points lie between [left] and [right], to scale. */
internal class Plot(private val left: Float, private val right: Float, private val times: List<Long>) {
    fun x(i: Int): Float {
        val span = times.last() - times.first()
        return if (span == 0L) (left + right) / 2 else left + ((times[i] - times.first()).toDouble() / span).toFloat() * (right - left)
    }
    fun nearest(x: Float): Int = times.indices.minBy { abs(x(it) - x) }
}
