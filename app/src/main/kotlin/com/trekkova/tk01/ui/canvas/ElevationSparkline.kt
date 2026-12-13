package com.trekkova.tk01.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.ui.theme.InstrumentPalette
import kotlin.math.roundToInt

/**
 * Bottom LCD terrain elevation sparkline panel with cumulative ascent, descent, and total distance
 * using pre-allocated Paths for 120Hz zero-allocation drawing.
 */
@Composable
fun ElevationSparkline(
    state: InstrumentUiState,
    palette: InstrumentPalette,
    modifier: Modifier = Modifier,
) {
    val strokePath = remember { Path() }
    val fillPath = remember { Path() }

    val statsText = "▲ +${state.totalAscentMeters.roundToInt()}m • ▼ -${state.totalDescentMeters.roundToInt()}m | ${
        Formatters.formatTotalDistanceKm(state.totalDistanceMeters)
    } TOTAL DISTANCE"

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(46.dp)
            .border(
                width = 1.dp,
                color = palette.primaryInk.copy(alpha = 0.72f),
                shape = RoundedCornerShape(6.dp),
            )
            .padding(horizontal = 6.dp, vertical = 3.dp),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val topPad = 15.dp.toPx()
            val bottomPad = 2.dp.toPx()
            val usableH = (h - topPad - bottomPad).coerceAtLeast(6f)

            val count = state.sparklineCount
            val samples = state.sparklineAltitudes

            strokePath.reset()
            fillPath.reset()

            if (count < 2 || samples.size < 2) {
                val baseY = h - bottomPad - usableH * 0.25f
                strokePath.moveTo(0f, baseY)
                strokePath.lineTo(w, baseY)
                fillPath.moveTo(0f, h - bottomPad)
                fillPath.lineTo(0f, baseY)
                fillPath.lineTo(w, baseY)
                fillPath.lineTo(w, h - bottomPad)
                fillPath.close()
            } else {
                var minAlt = samples[0]
                var maxAlt = samples[0]
                for (i in 1 until count) {
                    val v = samples[i]
                    if (v < minAlt) minAlt = v
                    if (v > maxAlt) maxAlt = v
                }
                val span = (maxAlt - minAlt).coerceAtLeast(4f)
                val stepX = w / (count - 1).toFloat()

                val firstNorm = (samples[0] - minAlt) / span
                val firstY = h - bottomPad - firstNorm * usableH
                strokePath.moveTo(0f, firstY)
                fillPath.moveTo(0f, h - bottomPad)
                fillPath.lineTo(0f, firstY)

                for (i in 1 until count) {
                    val x = i * stepX
                    val norm = (samples[i] - minAlt) / span
                    val y = h - bottomPad - norm * usableH
                    strokePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                fillPath.lineTo(w, h - bottomPad)
                fillPath.close()
            }

            drawPath(
                path = fillPath,
                color = palette.primaryInk.copy(alpha = 0.16f),
            )
            drawPath(
                path = strokePath,
                color = palette.primaryInk.copy(alpha = 0.88f),
                style = Stroke(
                    width = 1.8.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }

        Text(
            text = statsText,
            modifier = Modifier.align(Alignment.TopEnd),
            maxLines = 1,
            softWrap = false,
            style = TextStyle(
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 8.5.sp,
                fontFeatureSettings = "tnum",
            ),
        )
    }
}
