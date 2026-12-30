package gdn.stieglitz.gymsync.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import gdn.stieglitz.gymsync.data.Rating
import gdn.stieglitz.gymsync.data.TissueKind

/*
 * Colours that carry data. Not from the colour scheme, because the shares have to stay apart, also for
 * colour-blind people and with wallpaper colours: blues for what is free of fat, warm tones for fat.
 * Neighbours in the bar were checked for protan, deutan and tritan vision on surfaceContainerLow, light
 * and dark. No text is written in them (on them: [onDataColor]), and every share has its name and value
 * next to it.
 */

private val LightTissue = mapOf(
    TissueKind.WATER to Color(0xFF2F78B7),
    TissueKind.MUSCLE_PROTEIN to Color(0xFF62ADE9),
    TissueKind.PASSIVE_TISSUE to Color(0xFF3558B0),
    TissueKind.ESSENTIAL_FAT to Color(0xFFD99A20),
    TissueKind.FAT_RESERVE to Color(0xFFA8481C),
    TissueKind.EXCESS_FAT to Color(0xFFE8875C),
)

private val DarkTissue = mapOf(
    TissueKind.WATER to Color(0xFF3470BE),
    TissueKind.MUSCLE_PROTEIN to Color(0xFF5FA3DE),
    TissueKind.PASSIVE_TISSUE to Color(0xFF5064CC),
    TissueKind.ESSENTIAL_FAT to Color(0xFFC88C1A),
    TissueKind.FAT_RESERVE to Color(0xFFB04A24),
    TissueKind.EXCESS_FAT to Color(0xFFDA7F56),
)

private val dark: Boolean @Composable get() = MaterialTheme.colorScheme.surface.luminance() < 0.5f

@Composable
fun tissueColor(kind: TissueKind): Color = (if (dark) DarkTissue else LightTissue).getValue(kind)

/** Black or white, whichever is easier to read on [color], which may let the [surface] through: always a contrast of at least 4.5. */
fun onDataColor(color: Color, surface: Color): Color = if (color.compositeOver(surface).luminance() > 0.179f) Color.Black else Color.White

/** Two parts of one whole that carry no rating, so not in the hue of [levelColor]: strong and faint blue. */
@Composable
fun pairColors(): Pair<Color, Color> =
    if (dark) Color(0xFF3D7FD0) to Color(0xFF9CC2EE) else Color(0xFF2F78B7) to Color(0xFF8DB9DE)

/**
 * One hue from faint to strong for [step] of [steps]. Never red or green: how good a value is only
 * the service decides, and the level is always written next to it.
 */
@Composable
fun levelColor(step: Int, steps: Int): Color {
    return ramp(MaterialTheme.colorScheme.primary, step, steps)
}

/** Training zones from easy to hard. Blue, because the hue of [levelColor] means better or worse. */
@Composable
fun zoneColor(step: Int, steps: Int): Color = ramp(pairColors().first, step, steps)

/** The first step is still clearly there: it is a result, not a missing one. */
private fun ramp(color: Color, step: Int, steps: Int) = lerp(color.copy(alpha = 0.3f), color, (step - 1f) / (steps - 1f))

@Composable
fun Rating.color(): Color = levelColor(position, steps)
