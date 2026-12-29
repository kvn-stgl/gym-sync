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
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.Rating
import gdn.stieglitz.gymsync.data.StepRange
import gdn.stieglitz.gymsync.data.TissueKind
import gdn.stieglitz.gymsync.data.TrainingZones
import gdn.stieglitz.gymsync.data.ValueRange
import gdn.stieglitz.gymsync.data.ZoneKind
import gdn.stieglitz.gymsync.ui.theme.levelColor
import gdn.stieglitz.gymsync.ui.theme.onDataColor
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

/** Between two groups of a bar, wide enough to tell them apart at a glance */
private val GROUP_GAP = 10.dp

@Composable
fun ratingText(rating: Rating): String = stringResource(R.string.rating_step, rating.position, rating.steps)

/** "2 to 2.7 kg", "above 4.5 kg" */
@Composable
internal fun rangeText(range: StepRange, unit: String): String {
    val min = range.min?.let { Fmt.num(it) }
    val max = range.max?.let { Fmt.num(it) }
    val numbers = when {
        min == null -> stringResource(R.string.range_below, max.orEmpty())
        max == null -> stringResource(R.string.range_above, min)
        min == max -> min
        else -> stringResource(R.string.range_between, min, max)
    }
    return "$numbers $unit"
}

/**
 * The limit between each two levels, so the scale can be read without a tap; null where the service
 * named none. Scales run either way: more muscle is a higher level, more fat a lower one.
 */
internal fun limits(ranges: List<StepRange>): List<Double?> = ranges.zipWithNext { a, b ->
    val aMin = a.min; val aMax = a.max; val bMin = b.min; val bMax = b.max
    when {
        aMin != null && bMax != null && aMin >= bMax -> aMin
        aMax != null && bMin != null && aMax <= bMin -> bMin
        else -> null
    }
}

/**
 * The scale of the service. The steps have the same width, because they are levels and not an axis.
 * Thin and with a marker, so it does not look like a [SegmentBar] of shares. A tap on a level says
 * which values it stands for, if the service named them.
 *
 * @param value what stands above the marker; without it the level
 */
@Composable
fun RatingScale(rating: Rating, serviceName: String, unit: String, modifier: Modifier = Modifier, value: String? = null) {
    val scheme = MaterialTheme.colorScheme
    val ranges = rating.ranges
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    val own = ratingText(rating)
    val levels = ranges.mapIndexed { i, range -> "${stringResource(R.string.rating_level, i + 1)}: ${rangeText(range, unit)}" }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
        ScaleBar(rating.steps, rating, value ?: stringResource(R.string.rating_level, rating.position), (listOf(own) + levels).joinToString(". "),
            selected, enabled = ranges.isNotEmpty()) { selected = it }
        if (ranges.isNotEmpty()) {
            val shown = selected ?: (rating.position - 1)
            val text = if (shown == rating.position - 1) stringResource(R.string.range_own, levels[shown]) else levels[shown]
            Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleSmall)
        }
        Text(if (ranges.isEmpty()) stringResource(R.string.rating_step_by, own, serviceName) else stringResource(R.string.rating_step_by_tap, serviceName),
            style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
}

/**
 * The levels as a thin bar, the limits between them below, and which end is the better one. Always
 * equally high, so nothing jumps when a value appears on it.
 *
 * @param rating where the marker with [value] stands; without it the bar only explains the levels
 */
@Composable
internal fun ScaleBar(steps: Int, rating: Rating?, value: String?, description: String, selected: Int? = null, enabled: Boolean = false, tag: String = "scale", onSelect: (Int?) -> Unit = {}) {
    val scheme = MaterialTheme.colorScheme
    val segments = (0 until steps).map { Segment(it.toFloat() / steps, (it + 1f) / steps, levelColor(it + 1, steps)) }
    val at = rating?.let { (it.position - 0.5f) / steps }
    val between = limits(rating?.ranges.orEmpty()).mapIndexedNotNull { i, limit -> limit?.let { (i + 1f) / steps to Fmt.num(it) } }
    Column {
        // The bar is as high as a finger needs, its texts belong right next to what is drawn
        Column(verticalArrangement = Arrangement.spacedBy(if (enabled) (-10).dp else 0.dp)) {
            BarTexts(listOfNotNull(if (at != null && value != null) at to value else null), MaterialTheme.typography.labelLarge, scheme.onSurface)
            SegmentBar(segments, selected, description, tag, bar = 6.dp, enabled = enabled, overlay = {
                if (at != null) marker(at * size.width - GAP.toPx() / 2, scheme.onSurface, scheme.surfaceContainerLow)
            }, onSelect = onSelect)
            // Without limits the numbers of the levels
            BarTexts(between.ifEmpty { (1..steps).map { (it - 0.5f) / steps to "$it" } }, MaterialTheme.typography.labelSmall, scheme.onSurfaceVariant)
        }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(MaterialTheme.spacing.xs)) {
            Text(stringResource(R.string.rating_worse), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            Text(stringResource(R.string.rating_better), Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, textAlign = TextAlign.End)
        }
    }
}

/** Where a value stands on a scale. */
private fun DrawScope.marker(x: Float, color: Color, surface: Color) {
    val center = Offset(x, size.height / 2)
    drawCircle(surface, 10.dp.toPx(), center)
    drawCircle(color, 8.dp.toPx(), center)
    drawCircle(surface, 3.dp.toPx(), center)
}

/**
 * Short texts above or below a bar, each centred on its share of the width. If they do not fit next to
 * each other, none is shown: the graphic says the same in its description and in the text below it.
 */
@Composable
private fun BarTexts(texts: List<Pair<Float, String>>, style: TextStyle, color: Color) {
    val measurer = rememberTextMeasurer()
    val placed = texts.map { (at, text) -> at to measurer.measure(text, style, maxLines = 1) }
    val height = with(LocalDensity.current) { (placed.maxOfOrNull { it.second.size.height } ?: measurer.measure("0", style).size.height).toDp() }
    Canvas(Modifier.fillMaxWidth().height(height)) {
        val lefts = placed.map { (at, text) -> (at * size.width - text.size.width / 2).coerceAtMost(size.width - text.size.width).coerceAtLeast(0f) }
        val fits = lefts.indices.drop(1).all { lefts[it] >= lefts[it - 1] + placed[it - 1].second.size.width + 4.dp.toPx() }
        if (fits) placed.forEachIndexed { i, (_, text) -> drawText(text, color, Offset(lefts[i], 0f)) }
    }
}

/** Above a bar: what all of it is, or the part that is [chosen], which may be too narrow for its own text. */
@Composable
private fun BarCaption(whole: String, chosen: String?) =
    Text(chosen ?: whole, style = MaterialTheme.typography.titleSmall)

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
fun ValueRow(label: String, value: String, modifier: Modifier = Modifier, swatch: Color? = null, showSwatch: Boolean = swatch != null) {
    LabelValue(modifier.semantics(mergeDescendants = true) {}, label, value, if (showSwatch) { { Swatch(swatch) } } else null)
}

/** Long German words break at a syllable instead of anywhere. */
internal fun TextStyle.hyphenated() = copy(hyphens = Hyphens.Auto, lineBreak = LineBreak.Paragraph)

/** From this font scale on, every value stands below its label, so a list does not switch between both layouts. */
private const val STACK_FROM = 1.3f

@Composable
internal fun LabelValue(modifier: Modifier, label: String, value: String, mark: (@Composable () -> Unit)?, strong: Boolean = false) {
    val spacing = MaterialTheme.spacing
    val name = (if (strong) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium).hyphenated()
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
    strong: Boolean = false,
    details: @Composable () -> Unit = {},
    mark: (@Composable () -> Unit)?,
) {
    val scheme = MaterialTheme.colorScheme
    val background by animateColorAsState(if (selected) scheme.secondaryContainer else scheme.surfaceContainerLow, tween(Motion.SHORT), label = "row")
    Column(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).drawBehind { drawRect(background) }
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = MaterialTheme.spacing.sm, vertical = MaterialTheme.spacing.xs),
        verticalArrangement = Arrangement.Center,
    ) {
        LabelValue(Modifier, label, value, mark, strong)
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
 * @param labels what to write into each part, the first that fits; a part too narrow for all stays empty
 * @param also parts that are marked together, for a line that stands for several
 * @param splitAt first part of the second group, which stands apart; a line above each group spans its parts
 */
@Composable
internal fun SegmentBar(
    segments: List<Segment>,
    selected: Int?,
    description: String,
    tag: String,
    empty: Color? = null,
    bar: Dp = 28.dp,
    enabled: Boolean = true,
    labels: List<List<String>> = emptyList(),
    also: Set<Int> = emptySet(),
    splitAt: Int? = null,
    overlay: DrawScope.() -> Unit = {},
    onSelect: (Int?) -> Unit,
) {
    val frame = MaterialTheme.colorScheme.onSurface
    val marked by rememberUpdatedState(selected)
    val select by rememberUpdatedState(onSelect)
    val groupGap = with(LocalDensity.current) { if (splitAt != null) GROUP_GAP.toPx() else 0f }
    /** The share of the bar at [x] pixels, without the space between the groups */
    fun PointerInputScope.shareAt(x: Float): Float {
        val whole = size.width - groupGap
        val second = splitAt?.let { segments[it].from * whole + groupGap / 2 }
        return (if (second != null && x > second) x - groupGap else x) / whole
    }
    val line = MaterialTheme.colorScheme.outline
    val measurer = rememberTextMeasurer()
    // Set tight, and the shortest text also a little smaller, so narrow parts have their value too
    val labelStyle = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.sp)
    val smallStyle = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.sp)
    val texts = labels.map { options ->
        options.map { measurer.measure(it, labelStyle, maxLines = 1) } + measurer.measure(options.last(), smallStyle, maxLines = 1)
    }
    val grown = segments.indices.map { animateFloatAsState(if (it == selected || it in also) 1f else 0f, tween(Motion.SHORT), label = "segment") }
    Canvas(
        // As high as a finger needs; the bar itself is thinner
        Modifier.fillMaxWidth().height(if (enabled) 48.dp else 20.dp).testTag(tag).semantics { contentDescription = description }
            .pointerInput(segments, enabled) {
                if (enabled) detectTapGestures { p -> segmentAt(segments, shareAt(p.x), 24.dp.toPx() / size.width)?.let { select(if (it == marked) null else it) } }
            }
            // Only sideways, so the page still scrolls from here
            .pointerInput(segments, enabled) {
                if (enabled) detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    segmentAt(segments, shareAt(change.position.x), 0f)?.let { if (it != marked) select(it) }
                }
            },
    ) {
        val whole = size.width - groupGap
        fun left(i: Int, share: Float) = share * whole + if (splitAt != null && i >= splitAt) groupGap else 0f
        fun rect(s: Segment, i: Int, grow: Float): Rect {
            val height = bar.toPx() + 8.dp.toPx() * grow
            val gap = if (i + 1 == splitAt || s.to >= 0.999f) 0f else GAP.toPx()
            return Rect(Offset(left(i, s.from), (size.height - height) / 2), Size((s.to - s.from) * whole - gap, height))
        }
        // What is missing at the end
        if (empty != null) segment(empty, rect(Segment(segments.last().to, 1f, empty), segments.size, 0f), first = false, last = true)
        segments.forEachIndexed { i, s ->
            segment(s.color, rect(s, i, grown[i].value), i == 0 || i == splitAt, i + 1 == splitAt || i == segments.lastIndex && empty == null)
        }
        if (splitAt != null) listOf(0 to splitAt - 1, splitAt to segments.lastIndex).forEach { (first, last) ->
            val y = (size.height - bar.toPx()) / 2 - 8.dp.toPx()
            drawLine(line, Offset(left(first, segments[first].from), y), Offset(left(last, segments[last].to), y), 2.dp.toPx())
        }
        segments.forEachIndexed { i, s ->
            val grow = grown[i].value
            if (grow > 0) rect(s, i, grow).let { drawRoundRect(frame, it.topLeft, it.size, CornerRadius(4.dp.toPx()), Stroke(2.dp.toPx()), alpha = grow) }
        }
        texts.forEachIndexed { i, options ->
            val part = rect(segments[i], i, 0f)
            options.firstOrNull { it.size.width <= part.width - 3.dp.toPx() && it.size.height <= part.height }?.let {
                drawText(it, onDataColor(segments[i].color), Offset(part.center.x - it.size.width / 2, part.center.y - it.size.height / 2))
            }
        }
        overlay()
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
    TissueKind.entries.mapNotNull { k -> composition[k]?.takeIf { it > 0 }?.let { k to it } }.takeIf { shares -> shares.sumOf { it.second } in 0.1..101.0 }

/**
 * What the body is made of, in two groups: without fat and fat. A share that is missing leaves a gap
 * at the end instead of a full bar.
 *
 * @param weightKg weight at the measurement, to say what a share is in kilograms
 * @param fatPercent all fat as the service says it; without it the sum of the parts
 */
@Composable
fun CompositionBar(composition: Map<TissueKind, Double>, weightKg: Double? = null, fatPercent: Double? = null) {
    val scheme = MaterialTheme.colorScheme
    val shares = compositionShares(composition)
    val total = shares?.sumOf { it.second } ?: 0.0
    val incomplete = composition.size < TissueKind.entries.size || total < 99
    // Either one part or a whole group: true is fat
    var selected by rememberSaveable { mutableStateOf<TissueKind?>(null) }
    var group by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val missing = stringResource(R.string.body_not_measured)
    fun text(percent: Double?) = percent?.let { "${Fmt.num1(it)} %" } ?: missing
    val groups = listOf(false, true).associateWith { fat ->
        val parts = TissueKind.entries.filter { it.isFat == fat }
        fatPercent?.let { if (fat) it else 100 - it } ?: parts.mapNotNull(composition::get).takeIf { it.size == parts.size }?.sum()
    }
    val description = groups.keys.map { fat ->
        (listOf("${stringResource(groupLabel(fat))} ${text(groups[fat])}") +
            TissueKind.entries.filter { it.isFat == fat }.map { "${stringResource(it.label())} ${text(composition[it])}" }).joinToString(", ")
    }.joinToString("; ")
    if (shares != null) {
        val whole = maxOf(100.0, total)
        val ends = shares.runningFold(0.0) { sum, (_, share) -> sum + share }
        val segments = shares.mapIndexed { i, (kind, _) ->
            val last = i == shares.lastIndex && !incomplete
            Segment((ends[i] / whole).toFloat(), if (last) 1f else (ends[i + 1] / whole).toFloat(), tissueColor(kind))
        }
        val splitAt = shares.indexOfFirst { it.first.isFat }.takeIf { it > 0 }
        BarCaption(stringResource(R.string.whole_weight) + weightKg?.let { " (${Fmt.num1(it)} kg)" }.orEmpty(),
            selected?.let { "${stringResource(it.label())} ${text(composition[it])}" } ?: group?.let { "${stringResource(groupLabel(it))} ${text(groups[it])}" })
        Column {
            // Larger type has no room for both; the list below has the groups too. The bar says the same to TalkBack.
            if (splitAt != null && LocalDensity.current.fontScale <= STACK_FROM) Row(Modifier.fillMaxWidth().clearAndSetSemantics { }, Arrangement.SpaceBetween) {
                groups.keys.forEach { Text(stringResource(groupLabel(it)), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant) }
            }
            SegmentBar(segments, shares.indexOfFirst { it.first == selected }.takeIf { it >= 0 }, description, "composition",
                empty = scheme.surfaceContainerHighest.takeIf { incomplete },
                labels = shares.map { (kind, share) -> listOf("${stringResource(kind.label())} ${text(share)}", text(share)) },
                also = shares.indices.filter { shares[it].first.isFat == group }.toSet(), splitAt = splitAt) { selected = it?.let { i -> shares[i].first }; group = null }
        }
        if (incomplete) Text(stringResource(R.string.composition_incomplete), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
    }
    val inKg: @Composable (Boolean, Double?) -> Unit = { open, percent ->
        AnimatedVisibility(open && percent != null && weightKg != null) {
            if (percent != null && weightKg != null) RowDetail(stringResource(R.string.share_in_kg, Fmt.num1(weightKg * percent / 100), Fmt.num1(weightKg)))
        }
    }
    Column(Modifier.selectableGroup()) {
        groups.forEach { (fat, percent) ->
            SelectableValue(stringResource(groupLabel(fat)), text(percent), group == fat, { group = if (group == fat) null else fat; selected = null },
                enabled = percent != null && shares != null, strong = true, details = { inKg(group == fat, percent) }, mark = null)
            TissueKind.entries.filter { it.isFat == fat }.forEach { kind ->
                val share = composition[kind]
                SelectableValue(stringResource(kind.label()), text(share), kind == selected, { selected = if (selected == kind) null else kind; group = null },
                    enabled = share != null && shares != null, details = { inKg(kind == selected, share) }) { Swatch(share?.let { tissueColor(kind) }) }
            }
        }
    }
}

@StringRes
private fun groupLabel(fat: Boolean) = if (fat) R.string.fat_mass else R.string.fat_free_mass

/** Below a [SelectableValue], in line with its label. */
@Composable
private fun RowDetail(text: String) =
    Text(text, Modifier.padding(start = 20.dp, top = MaterialTheme.spacing.xs), style = MaterialTheme.typography.bodySmall)

/** The kinds of fat in kilograms. Without all three there is no bar, because its parts would look larger than they are. */
@Composable
fun FatBar(parts: Map<TissueKind, Double>) {
    var selected by rememberSaveable { mutableStateOf<TissueKind?>(null) }
    val missing = stringResource(R.string.body_not_measured)
    val total = parts.values.sum()
    val complete = TissueKind.FAT.all { it in parts } && total > 0
    val texts = TissueKind.FAT.associateWith { kind -> parts[kind]?.let { "${Fmt.num1(it)} kg" } ?: missing }
    if (complete) {
        val shown = TissueKind.FAT.filter { parts.getValue(it) > 0 }
        val ends = shown.runningFold(0.0) { sum, kind -> sum + parts.getValue(kind) }
        val segments = shown.mapIndexed { i, kind -> Segment((ends[i] / total).toFloat(), if (i == shown.lastIndex) 1f else (ends[i + 1] / total).toFloat(), tissueColor(kind)) }
        BarCaption("${stringResource(R.string.whole_fat)} (${Fmt.num1(total)} kg)", selected?.let { "${stringResource(it.label())} ${texts[it]}" })
        SegmentBar(segments, shown.indexOf(selected).takeIf { it >= 0 }, TissueKind.FAT.map { "${stringResource(it.label())} ${texts[it]}" }.joinToString(", "), "fat",
            labels = shown.map { listOf("${stringResource(it.label())} ${texts[it]}", checkNotNull(texts[it])) }) {
            selected = it?.let(shown::get)
        }
    }
    Column(Modifier.selectableGroup()) {
        TissueKind.FAT.forEach { kind ->
            val kg = parts[kind]
            SelectableValue(stringResource(kind.label()), checkNotNull(texts[kind]), kind == selected, { selected = if (selected == kind) null else kind },
                enabled = kg != null && complete,
                details = {
                    AnimatedVisibility(kind == selected && kg != null) {
                        if (kg != null) RowDetail(stringResource(R.string.fat_share, "${Fmt.num1(kg / total * 100)} %"))
                    }
                }) { Swatch(kg?.let { tissueColor(kind) }) }
        }
    }
}

/** Two parts of one [whole] in kilograms. A tap on the bar marks the line and the other way round. */
@Composable
fun SplitBar(
    whole: String,
    left: Pair<String, Double>,
    right: Pair<String, Double>,
    selected: Int?,
    onSelect: (Int?) -> Unit,
) {
    fun text(kg: Double, share: Double) = "${Fmt.num1(kg)} kg, ${Fmt.num1(share)} %"
    val part = (left.second / (left.second + right.second)).toFloat()
    val share = Math.round(left.second / (left.second + right.second) * 1000) / 10.0
    val rows = listOf(left.first to text(left.second, share), right.first to text(right.second, 100 - share))
    val colors = pairColors().toList()
    Column {
        BarCaption("$whole (${Fmt.num1(left.second + right.second)} kg)", selected?.let { "${rows[it].first} ${rows[it].second}" })
        SegmentBar(listOf(Segment(0f, part, colors[0]), Segment(part, 1f, colors[1])), selected,
            rows.joinToString(", ") { "${it.first} ${it.second}" }, "split",
            labels = listOf(left, right).map { (label, kg) -> listOf("$label ${Fmt.num1(kg)} kg", "${Fmt.num1(kg)} kg") }, onSelect = onSelect)
        Column(Modifier.selectableGroup()) {
            rows.forEachIndexed { i, (label, value) ->
                SelectableValue(label, value, i == selected, { onSelect(if (i == selected) null else i) }) { Swatch(colors[i]) }
            }
        }
    }
}

/** A value in front of the range that counts as normal, with its limits. */
@Composable
fun RangeBar(value: Double, normal: ValueRange, text: String, description: String) {
    val scheme = MaterialTheme.colorScheme
    val end = maxOf(normal.max, value) * 1.15
    fun x(v: Double) = (v / end).toFloat()
    Column {
        BarTexts(listOf(x(value) to text), MaterialTheme.typography.labelLarge, scheme.onSurface)
        Canvas(Modifier.fillMaxWidth().height(20.dp).semantics { contentDescription = description }) {
            val bar = 6.dp.toPx()
            val top = (size.height - bar) / 2
            val corner = CornerRadius(4.dp.toPx())
            drawRoundRect(scheme.surfaceContainerHighest, Offset(0f, top), Size(size.width, bar), corner)
            drawRoundRect(scheme.primary.copy(alpha = 0.45f), Offset(x(normal.min) * size.width, top), Size((x(normal.max) - x(normal.min)) * size.width, bar), corner)
            marker((x(value) * size.width).coerceIn(8.dp.toPx(), size.width - 8.dp.toPx()), scheme.onSurface, scheme.surfaceContainerLow)
        }
        BarTexts(listOf(normal.min, normal.max).map { x(it) to Fmt.num1(it) }, MaterialTheme.typography.labelSmall, scheme.onSurfaceVariant)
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
    BarCaption(stringResource(R.string.whole_zones), selected?.let { "${rows[it].second} ${rows[it].third}" })
    SegmentBar(colors.mapIndexed { i, color -> Segment(x(limits[i]), x(limits[i + 1]), color) }, selected, description, "zones",
        labels = kinds.indices.map { listOf(stringResource(R.string.range_between, bpm(limits[it]), bpm(limits[it + 1]))) }) { selected = it }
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
    val reveal = remember(points) { Animatable(0f) }
    LaunchedEffect(points) { reveal.animateTo(1f, Motion.reveal()) }
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val yLabels = remember(axis, style) { axis.ticks.map { it to measurer.measure(Fmt.num1(it), style) } }
    val from = remember(points, style) { measurer.measure(Fmt.date(points.first().time), style) }
    val to = remember(points, style) { measurer.measure(Fmt.date(points.last().time), style) }
    val gutter = yLabels.maxOf { it.second.size.width }

    Canvas(
        Modifier.fillMaxWidth().height(200.dp).testTag("history").semantics { contentDescription = description }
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
