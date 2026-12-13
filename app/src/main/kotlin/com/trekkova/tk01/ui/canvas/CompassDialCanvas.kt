package com.trekkova.tk01.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.ui.theme.InstrumentPalette
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private val COMPASS_ANGLES = floatArrayOf(0f, 45f, 90f, 135f, 180f, 225f, 270f, 315f)
private val COMPASS_LABELS = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

/**
 * Large directional vector compass display (`ViewMode.COMPASS`) using the same monochrome LCD bezel
 * and zero-allocation Canvas drawing primitives.
 */
@Composable
fun CompassDialCanvas(
    state: InstrumentUiState,
    palette: InstrumentPalette,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()
    val vectorPath = remember { Path() }

    val cardinalLayouts = remember(palette.primaryInk) {
        COMPASS_LABELS.mapIndexed { idx, label ->
            val primary = idx % 2 == 0
            textMeasurer.measure(
                text = label,
                style = TextStyle(
                    color = palette.primaryInk,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
                    fontSize = if (primary) 17.sp else 11.sp,
                ),
            )
        }
    }

    val targetNameText = when {
        state.reverseBacktrackActive && state.backtrackIndex != null ->
            "BACKTRACK (${(state.backtrackIndex ?: 0) + 1}/${state.trailCount})"
        else -> state.activeTarget?.label ?: "NO TARGET"
    }
    val targetNameLayout = remember(targetNameText, palette.primaryInk) {
        textMeasurer.measure(
            text = "TARGET: $targetNameText",
            style = TextStyle(
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
            ),
        )
    }

    val targetDistText = Formatters.formatDistance(state.targetDistanceMeters)
    val targetDistLayout = remember(targetDistText, palette.primaryInk) {
        textMeasurer.measure(
            text = targetDistText,
            style = TextStyle(
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                fontFeatureSettings = "tnum",
            ),
        )
    }

    val headingText = "HDG ${Formatters.formatHeading(state.smoothedHeadingDeg)}"
    val headingLayout = remember(headingText, palette.primaryInk) {
        textMeasurer.measure(
            text = headingText,
            style = TextStyle(
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                fontFeatureSettings = "tnum",
            ),
        )
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.52f
        val minDim = min(size.width, size.height)
        val outerR = minDim * 0.415f
        val innerR = outerR - 12.dp.toPx()

        drawCircle(
            color = palette.primaryInk,
            radius = outerR,
            center = Offset(cx, cy),
            style = Stroke(width = 1.8.dp.toPx()),
        )
        drawCircle(
            color = palette.primaryInk,
            radius = innerR,
            center = Offset(cx, cy),
            style = Stroke(width = 1.2.dp.toPx()),
        )
        drawCircle(
            color = palette.secondaryGrid,
            radius = innerR * 0.52f,
            center = Offset(cx, cy),
            style = Stroke(width = 1.dp.toPx()),
        )

        val headingOffset = -state.smoothedHeadingDeg
        for (deg in 0 until 360 step 5) {
            val rad = Math.toRadians(deg.toDouble() + headingOffset - 90.0)
            val cosA = cos(rad).toFloat()
            val sinA = sin(rad).toFloat()
            val major = deg % 30 == 0
            val tickInner = if (major) innerR else outerR - 6.dp.toPx()
            drawLine(
                color = if (major) palette.primaryInk else palette.primaryInk.copy(alpha = 0.65f),
                start = Offset(cx + cosA * tickInner, cy + sinA * tickInner),
                end = Offset(cx + cosA * outerR, cy + sinA * outerR),
                strokeWidth = if (major) 2.dp.toPx() else 1.dp.toPx(),
            )
        }

        val labelR = outerR + 14.dp.toPx()
        for (i in COMPASS_ANGLES.indices) {
            val rad = Math.toRadians(COMPASS_ANGLES[i].toDouble() + headingOffset - 90.0)
            val lx = cx + cos(rad).toFloat() * labelR
            val ly = cy + sin(rad).toFloat() * labelR
            val layout = cardinalLayouts[i]
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(lx - layout.size.width * 0.5f, ly - layout.size.height * 0.5f),
            )
        }

        // Fixed lubber index tick at 12 o'clock
        drawLine(
            color = palette.primaryInk,
            start = Offset(cx, cy - outerR - 5.dp.toPx()),
            end = Offset(cx, cy - innerR + 6.dp.toPx()),
            strokeWidth = 2.6.dp.toPx(),
            cap = StrokeCap.Round,
        )

        // Giant target vector arrow (only when a target or backtrack point is active)
        val arrowDeg = state.relativeArrowDeg
        if (arrowDeg != null) {
            rotate(degrees = arrowDeg, pivot = Offset(cx, cy)) {
                val tipY = cy - innerR * 0.80f
                val tailY = cy + innerR * 0.50f
                drawLine(
                    color = palette.primaryInk,
                    start = Offset(cx, tailY),
                    end = Offset(cx, tipY + 12.dp.toPx()),
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                vectorPath.reset()
                vectorPath.moveTo(cx, tipY)
                vectorPath.lineTo(cx + 14.dp.toPx(), tipY + 24.dp.toPx())
                vectorPath.lineTo(cx, tipY + 16.dp.toPx())
                vectorPath.lineTo(cx - 14.dp.toPx(), tipY + 24.dp.toPx())
                vectorPath.close()
                drawPath(vectorPath, color = palette.primaryInk)
            }
        } else {
            // Neutral center crosshairs when no target is selected
            drawLine(
                color = palette.secondaryGrid,
                start = Offset(cx - 14.dp.toPx(), cy),
                end = Offset(cx + 14.dp.toPx(), cy),
                strokeWidth = 1.4.dp.toPx(),
            )
            drawLine(
                color = palette.secondaryGrid,
                start = Offset(cx, cy - 14.dp.toPx()),
                end = Offset(cx, cy + 14.dp.toPx()),
                strokeWidth = 1.4.dp.toPx(),
            )
        }

        drawCircle(
            color = palette.lcdBackground,
            radius = 5.dp.toPx(),
            center = Offset(cx, cy),
        )
        drawCircle(
            color = palette.primaryInk,
            radius = 5.dp.toPx(),
            center = Offset(cx, cy),
            style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round),
        )

        // Top-left target label + bottom-right heading & distance
        drawText(
            textLayoutResult = targetNameLayout,
            topLeft = Offset(6.dp.toPx(), 4.dp.toPx()),
        )
        drawText(
            textLayoutResult = targetDistLayout,
            topLeft = Offset(6.dp.toPx(), 6.dp.toPx() + targetNameLayout.size.height),
        )
        drawText(
            textLayoutResult = headingLayout,
            topLeft = Offset(size.width - headingLayout.size.width - 6.dp.toPx(), size.height - headingLayout.size.height - 4.dp.toPx()),
        )
    }
}
