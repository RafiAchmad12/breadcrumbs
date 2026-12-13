package com.trekkova.tk01.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trekkova.tk01.core.model.BacklightMode
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.core.model.ViewMode
import com.trekkova.tk01.ui.theme.ChassisColors
import com.trekkova.tk01.ui.theme.InstrumentPalette

/**
 * Top 65% passive monochrome LCD instrument viewport inside a recessed matte polymer bezel.
 * The ONLY touch interaction permitted here is a single tap to cycle hardware backlight mode.
 */
@Composable
fun LcdInstrumentScreen(
    state: InstrumentUiState,
    palette: InstrumentPalette,
    onCycleBacklight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(ChassisColors.PolymerRecessed, RoundedCornerShape(16.dp))
            .border(1.dp, ChassisColors.BevelHighlight, RoundedCornerShape(16.dp))
            .padding(6.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(11.dp))
                .drawBehind {
                    if (state.backlightMode == BacklightMode.EL_CYAN) {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(palette.lcdBackground, palette.lcdEdgeGlow),
                                center = Offset(size.width * 0.5f, size.height * 0.45f),
                                radius = size.maxDimension * 0.65f,
                            ),
                        )
                    } else {
                        drawRect(color = palette.lcdBackground)
                    }
                }
                .border(1.5.dp, ChassisColors.DropShadow, RoundedCornerShape(11.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    onClick = onCycleBacklight,
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            LcdHeaderBar(state = state, palette = palette)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                when (state.viewMode) {
                    ViewMode.TRAIL -> RadarDialCanvas(state = state, palette = palette)
                    ViewMode.COMPASS -> CompassDialCanvas(state = state, palette = palette)
                    ViewMode.TRIP -> TripStatsPanel(state = state, palette = palette)
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            TelemetryBar(state = state, palette = palette)
            Spacer(modifier = Modifier.height(4.dp))
            ElevationSparkline(state = state, palette = palette)
        }
    }
}

@Composable
private fun LcdHeaderBar(
    state: InstrumentUiState,
    palette: InstrumentPalette,
) {
    val fix = state.currentFix
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "TREKKOVA TK-01 • WAYFINDER",
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
                style = TextStyle(
                    color = palette.primaryInk,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    letterSpacing = 0.4.sp,
                ),
            )
            Box(
                modifier = Modifier
                    .border(1.dp, palette.primaryInk, RoundedCornerShape(10.dp))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) {
                Text(
                    text = if (fix != null) "±${Formatters.formatAccuracy(fix.accuracyMeters)}" else "±--.-m",
                    style = TextStyle(
                        color = palette.primaryInk,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.5.sp,
                        fontFeatureSettings = "tnum",
                    ),
                )
            }
        }

        Spacer(modifier = Modifier.height(3.dp))

        val showWarning = !state.isLocationProviderEnabled || state.isFixStale || state.isDegradedAccuracy
        val pillBg = if (showWarning) palette.warningPillBg else palette.statusPillBg
        val pillInk = if (showWarning) palette.warningPillInk else palette.statusPillInk
        val satLabel = if (state.satellitesInView > 0) {
            "${state.satellitesUsed}/${state.satellitesInView} SATS"
        } else {
            "${state.satellitesUsed} SATS"
        }
        val statusText = when {
            !state.isLocationProviderEnabled -> "GPS DISABLED • ENABLE DEVICE LOCATION"
            state.isFixStale -> "LAST FIX: ${state.lastFixAgeSeconds}s AGO • GNSS SIGNAL STALLED"
            fix == null -> "OFFLINE GPS: SEARCHING ($satLabel) • ${state.profile.name}"
            state.isDegradedAccuracy -> "WEAK GPS (±${Formatters.formatAccuracy(fix.accuracyMeters)}) • $satLabel"
            else -> {
                val trackStr = if (state.isRecording) "ACTIVE" else "STANDBY"
                "OFFLINE GPS: 3D FIX ($satLabel) • TRACKING: $trackStr"
            }
        }

        Box(
            modifier = Modifier
                .background(pillBg, RoundedCornerShape(4.dp))
                .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text(
                text = statusText,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = pillInk,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.5.sp,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }
}
