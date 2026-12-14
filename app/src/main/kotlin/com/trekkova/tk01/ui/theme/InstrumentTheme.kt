package com.trekkova.tk01.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import com.trekkova.tk01.core.model.BacklightMode

@Immutable
data class InstrumentPalette(
    val lcdBackground: Color,
    val lcdEdgeGlow: Color,
    val primaryInk: Color,
    val secondaryGrid: Color,
    val statusPillBg: Color,
    val statusPillInk: Color,
    val warningPillBg: Color,
    val warningPillInk: Color,
)

object ChassisColors {
    val PolymerBody = Color(0xFF1C1E1D)
    val PolymerRecessed = Color(0xFF121413)
    val BevelHighlight = Color(0xFF2E3230)
    val DropShadow = Color(0xFF0D0E0E)
    val ActionOrange = Color(0xFFE85D1A)
    val ActionOrangePressed = Color(0xFFC94B10)
    val RecordLedGreen = Color(0xFF34D399)
    val LabelLight = Color(0xFFE5E7E3)
    val LabelMuted = Color(0xFFA0A69E)
}

private val TransflectiveDayPalette = InstrumentPalette(
    lcdBackground = Color(0xFFC5CCA8),
    lcdEdgeGlow = Color(0xFFB5BD97),
    primaryInk = Color(0xFF181D16),
    secondaryGrid = Color(0xFF8E9678),
    statusPillBg = Color(0xFF3F4838),
    statusPillInk = Color(0xFFD5DCC0),
    warningPillBg = Color(0xFF181D16),
    warningPillInk = Color(0xFFE85D1A),
)

private val ElCyanPalette = InstrumentPalette(
    lcdBackground = Color(0xFF071917),
    lcdEdgeGlow = Color(0xFF0F332E),
    primaryInk = Color(0xFF38F2C2),
    secondaryGrid = Color(0xFF16594C),
    statusPillBg = Color(0xFF0E342E),
    statusPillInk = Color(0xFF5CF6CE),
    warningPillBg = Color(0xFF38F2C2),
    warningPillInk = Color(0xFF071917),
)

private val NightAmberPalette = InstrumentPalette(
    lcdBackground = Color(0xFF0A0806),
    lcdEdgeGlow = Color(0xFF1A1107),
    primaryInk = Color(0xFFFF9E1B),
    secondaryGrid = Color(0xFF593608),
    statusPillBg = Color(0xFF2B1B06),
    statusPillInk = Color(0xFFFFB24A),
    warningPillBg = Color(0xFFFF9E1B),
    warningPillInk = Color(0xFF0A0806),
)

fun paletteFor(mode: BacklightMode): InstrumentPalette = when (mode) {
    BacklightMode.TRANSFLECTIVE_DAY -> TransflectiveDayPalette
    BacklightMode.EL_CYAN -> ElCyanPalette
    BacklightMode.NIGHT_AMBER -> NightAmberPalette
}

/**
 * Animates between the 3 hardware LCD backlight states with the spec's 180ms phosphor transition.
 * Returns a [State] so heavy Canvas scopes can defer color reads strictly to the Draw phase.
 */
@Composable
fun rememberAnimatedInstrumentPaletteState(mode: BacklightMode): State<InstrumentPalette> {
    val target = paletteFor(mode)
    val spec = tween<Color>(durationMillis = 180, easing = FastOutSlowInEasing)

    val lcdBackground = animateColorAsState(target.lcdBackground, spec, label = "lcdBg")
    val lcdEdgeGlow = animateColorAsState(target.lcdEdgeGlow, spec, label = "lcdGlow")
    val primaryInk = animateColorAsState(target.primaryInk, spec, label = "primaryInk")
    val secondaryGrid = animateColorAsState(target.secondaryGrid, spec, label = "secondaryGrid")
    val statusPillBg = animateColorAsState(target.statusPillBg, spec, label = "statusBg")
    val statusPillInk = animateColorAsState(target.statusPillInk, spec, label = "statusInk")
    val warningPillBg = animateColorAsState(target.warningPillBg, spec, label = "warnBg")
    val warningPillInk = animateColorAsState(target.warningPillInk, spec, label = "warnInk")

    return remember {
        derivedStateOf {
            InstrumentPalette(
                lcdBackground = lcdBackground.value,
                lcdEdgeGlow = lcdEdgeGlow.value,
                primaryInk = primaryInk.value,
                secondaryGrid = secondaryGrid.value,
                statusPillBg = statusPillBg.value,
                statusPillInk = statusPillInk.value,
                warningPillBg = warningPillBg.value,
                warningPillInk = warningPillInk.value,
            )
        }
    }
}
