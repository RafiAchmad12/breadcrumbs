package com.trekkova.tk01.ui.canvas

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.ui.theme.InstrumentPalette

/**
 * 3x2 bordered telemetry readout grid matching docs/references:
 * DISTANCE | BEARING | ETA
 * SPEED    | ELEVATION | ACCURACY
 */
@Composable
fun TelemetryBar(
    state: InstrumentUiState,
    palette: InstrumentPalette,
    modifier: Modifier = Modifier,
) {
    val fix = state.currentFix
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TelemetryBox(
                label = "DISTANCE",
                value = Formatters.formatDistance(state.targetDistanceMeters),
                palette = palette,
                modifier = Modifier.weight(1f),
            )
            TelemetryBox(
                label = "BEARING",
                value = Formatters.formatBearing(state.targetBearingDeg),
                palette = palette,
                modifier = Modifier.weight(1f),
            )
            TelemetryBox(
                label = "ETA",
                value = Formatters.formatEta(state.etaSeconds),
                palette = palette,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            TelemetryBox(
                label = "SPEED",
                value = Formatters.formatSpeedKmh(fix?.speedMps),
                palette = palette,
                modifier = Modifier.weight(1f),
            )
            TelemetryBox(
                label = "ELEVATION",
                value = Formatters.formatElevation(state.currentElevationMeters ?: fix?.altitudeMeters),
                palette = palette,
                modifier = Modifier.weight(1f),
            )
            TelemetryBox(
                label = "ACCURACY",
                value = Formatters.formatAccuracy(fix?.accuracyMeters),
                palette = palette,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun TelemetryBox(
    label: String,
    value: String,
    palette: InstrumentPalette,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .background(
                color = palette.primaryInk.copy(alpha = 0.05f),
                shape = RoundedCornerShape(6.dp),
            )
            .border(
                width = 1.dp,
                color = palette.primaryInk.copy(alpha = 0.72f),
                shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 5.dp, vertical = 3.5.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(
            text = "$label: $value",
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 9.sp,
                fontFeatureSettings = "tnum",
            ),
        )
    }
}
