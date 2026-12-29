package gdn.stieglitz.gymsync.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import gdn.stieglitz.gymsync.R
import gdn.stieglitz.gymsync.data.Ledger
import gdn.stieglitz.gymsync.data.LedgerMeasurement
import gdn.stieglitz.gymsync.data.LedgerStatus
import gdn.stieglitz.gymsync.ui.theme.spacing

/** Newest first. */
fun Ledger.measurementsByTime(): List<LedgerMeasurement> = measurements.values.sortedByDescending { it.instant }

@Composable
fun BodyScreen(vm: MainViewModel, onOpen: (LedgerMeasurement) -> Unit) {
    val ledger by vm.ledger.collectAsStateWithLifecycle()
    BodyContent(ledger.measurementsByTime(), onOpen)
}

/** Every body measurement, newest first. */
@Composable
fun BodyContent(measurements: List<LedgerMeasurement>, onOpen: (LedgerMeasurement) -> Unit) {
    val spacing = MaterialTheme.spacing
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = spacing.lg, end = spacing.lg, bottom = spacing.xl),
        verticalArrangement = Arrangement.spacedBy(spacing.sm),
    ) {
        if (measurements.isEmpty()) item { EmptyState(R.drawable.avd_empty, stringResource(R.string.body_empty)) }
        items(measurements, key = { it.ledgerId }) { MeasurementCard(it, Modifier.animateItem()) { onOpen(it) } }
    }
}

/** In the preview: what would arrive, without a way into the details. */
internal fun LazyListScope.measurements(measurements: List<LedgerMeasurement>) {
    if (measurements.isEmpty()) return
    item(key = "measurements") { SectionTitle(stringResource(R.string.body_measurements)) }
    items(measurements, key = { "b-${it.ledgerId}" }) { MeasurementCard(it, Modifier.animateItem(), MaterialTheme.colorScheme.surfaceContainerHigh) }
}

@Composable
fun MeasurementCard(
    m: LedgerMeasurement,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick: (() -> Unit)? = null,
) {
    val spacing = MaterialTheme.spacing
    val scheme = MaterialTheme.colorScheme
    val content: @Composable () -> Unit = {
        Row(Modifier.padding(spacing.lg), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
                Text(Fmt.date(m.time), style = MaterialTheme.typography.titleMedium)
                Text("${Fmt.time(m.time)} · ${stringResource(m.source.nameRes)}", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                m.weightKg?.let { Text("${Fmt.num1(it)} kg", style = MaterialTheme.typography.headlineSmall) }
                // Each value stays with its name when the line breaks
                FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing.lg)) {
                    listOfNotNull(
                        m.bodyFatPercent?.let { "${stringResource(R.string.body_fat)} ${Fmt.num1(it)}\u00a0%" },
                        m.muscle?.let { "${stringResource(R.string.body_muscle)} ${Fmt.num1(it.value)}\u00a0kg" },
                    ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant) }
                }
                if (m.status == LedgerStatus.PREVIEW) {
                    if (m.inHealthConnect.isNotEmpty()) Text(stringResource(R.string.body_to_hc, typeNames(m.inHealthConnect)), style = MaterialTheme.typography.bodySmall)
                    StatusPill(m.status)
                }
            }
            if (onClick != null) {
                Spacer(Modifier.width(spacing.sm))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = scheme.onSurfaceVariant)
            }
        }
    }
    val shape = MaterialTheme.shapes.large
    if (onClick != null) Surface(onClick, modifier.fillMaxWidth(), shape = shape, color = color, content = content)
    else Surface(modifier.fillMaxWidth(), shape = shape, color = color, content = content)
}

/** Types in the order of the detail view; the keys are those of ExtraRecords. */
private val TYPE_NAMES = linkedMapOf(
    "weight" to R.string.body_weight, "bodyFat" to R.string.body_fat, "bodyWater" to R.string.body_water, "leanMass" to R.string.body_lean_mass,
    "heartRate" to R.string.metric_heart_rate, "oxygen" to R.string.body_oxygen, "hrv" to R.string.body_hrv,
)

@Composable
internal fun typeNames(types: Set<String>): String {
    val names: List<Int> = TYPE_NAMES.filterKeys { it in types }.values.toList()
    return names.map { stringResource(it) }.joinToString(", ")
}
