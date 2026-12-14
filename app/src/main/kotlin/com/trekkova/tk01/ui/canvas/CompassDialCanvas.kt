package com.trekkova.tk01.ui.canvas

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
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
 * 90Hz/120Hz large directional vector compass (`ViewMode.COMPASS`) using pre-baked tick Paths
 * and deferred draw-phase state reads inside `graphicsLayer()`.
 */
@Composable
fun CompassDialCanvas(
    stateHolder: State<InstrumentUiState>,
    paletteHolder: State<InstrumentPalette>,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()

    val cardinalLayouts = remember(textMeasurer) {
        COMPASS_LABELS.mapIndexed { idx, label ->
            val primary = idx % 2 == 0
            textMeasurer.measure(
                text = label,
                style = TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
                    fontSize = if (primary) 17.sp else 11.sp,
                ),
            )
        }
    }

    val dynamicCache = remember(textMeasurer) {
        CompassDynamicTextCache(textMeasurer)
    }

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer()
            .drawWithCache {
                val cx = size.width * 0.5f
                val cy = size.height * 0.52f
                val minDim = min(size.width, size.height)
                val outerR = minDim * 0.415f
                val innerR = outerR - 12.dp.toPx()
                val labelR = outerR + 14.dp.toPx()

                val majorTicksPath = Path()
                val minorTicksPath = Path()
                for (deg in 0 until 360 step 5) {
                    val rad = Math.toRadians(deg.toDouble() - 90.0)
                    val cosA = cos(rad).toFloat()
                    val sinA = sin(rad).toFloat()
                    val ox = cx + cosA * outerR
                    val oy = cy + sinA * outerR
                    if (deg % 30 == 0) {
                        majorTicksPath.moveTo(cx + cosA * innerR, cy + sinA * innerR)
                        majorTicksPath.lineTo(ox, oy)
                    } else {
                        val tInner = outerR - 6.dp.toPx()
                        minorTicksPath.moveTo(cx + cosA * tInner, cy + sinA * tInner)
                        minorTicksPath.lineTo(ox, oy)
                    }
                }

                val tipY = cy - innerR * 0.80f
                val tailY = cy + innerR * 0.50f
                val vectorHeadPath = Path().apply {
                    moveTo(cx, tipY)
                    lineTo(cx + 14.dp.toPx(), tipY + 24.dp.toPx())
                    lineTo(cx, tipY + 16.dp.toPx())
                    lineTo(cx - 14.dp.toPx(), tipY + 24.dp.toPx())
                    close()
                }

                val outerStroke = Stroke(width = 1.8.dp.toPx())
                val innerStroke = Stroke(width = 1.2.dp.toPx())
                val gridStroke = Stroke(width = 1.dp.toPx())
                val majorTickStroke = Stroke(width = 2.dp.toPx())
                val minorTickStroke = Stroke(width = 1.dp.toPx())
                val hubStroke = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round)

                onDrawBehind {
                    val state = stateHolder.value
                    val palette = paletteHolder.value
                    val headingOffset = -state.smoothedHeadingDeg.toFloat()

                    drawCircle(palette.primaryInk, outerR, Offset(cx, cy), style = outerStroke)
                    drawCircle(palette.primaryInk, innerR, Offset(cx, cy), style = innerStroke)
                    drawCircle(palette.secondaryGrid, innerR * 0.52f, Offset(cx, cy), style = gridStroke)

                    rotate(degrees = headingOffset, pivot = Offset(cx, cy)) {
                        drawPath(minorTicksPath, palette.primaryInk.copy(alpha = 0.6f), style = minorTickStroke)
                        drawPath(majorTicksPath, palette.primaryInk, style = majorTickStroke)
                    }

                    for (i in COMPASS_ANGLES.indices) {
                        val rad = Math.toRadians(COMPASS_ANGLES[i].toDouble() + headingOffset - 90.0)
                        val lx = cx + cos(rad).toFloat() * labelR
                        val ly = cy + sin(rad).toFloat() * labelR
                        val layout = cardinalLayouts[i]
                        drawText(
                            layout,
                            color = palette.primaryInk,
                            topLeft = Offset(lx - layout.size.width * 0.5f, ly - layout.size.height * 0.5f),
                        )
                    }

                    // Fixed lubber index at 12 o'clock
                    drawLine(
                        palette.primaryInk,
                        Offset(cx, cy - outerR - 5.dp.toPx()),
                        Offset(cx, cy - innerR + 6.dp.toPx()),
                        2.6.dp.toPx(),
                        StrokeCap.Round,
                    )

                    val arrowDeg = state.relativeArrowDeg
                    if (arrowDeg != null) {
                        rotate(degrees = arrowDeg, pivot = Offset(cx, cy)) {
                            drawLine(
                                palette.primaryInk,
                                Offset(cx, tailY),
                                Offset(cx, tipY + 12.dp.toPx()),
                                4.dp.toPx(),
                                StrokeCap.Round,
                            )
                            drawPath(vectorHeadPath, color = palette.primaryInk)
                        }
                    } else {
                        drawLine(palette.secondaryGrid, Offset(cx - 14.dp.toPx(), cy), Offset(cx + 14.dp.toPx(), cy), 1.4.dp.toPx())
                        drawLine(palette.secondaryGrid, Offset(cx, cy - 14.dp.toPx()), Offset(cx, cy + 14.dp.toPx()), 1.4.dp.toPx())
                    }

                    drawCircle(palette.lcdBackground, 5.dp.toPx(), Offset(cx, cy))
                    drawCircle(palette.primaryInk, 5.dp.toPx(), Offset(cx, cy), style = hubStroke)

                    val targetName = when {
                        state.reverseBacktrackActive && state.backtrackIndex != null ->
                            "TARGET: BACKTRACK (${(state.backtrackIndex ?: 0) + 1}/${state.trailCount})"
                        else -> "TARGET: ${state.activeTarget?.label ?: "NO TARGET"}"
                    }
                    val targetNameLayout = dynamicCache.targetName(targetName)
                    val targetDistLayout = dynamicCache.targetDist(Formatters.formatDistance(state.targetDistanceMeters))
                    val headingLayout = dynamicCache.heading("HDG ${Formatters.formatHeading(state.smoothedHeadingDeg)}")

                    drawText(targetNameLayout, color = palette.primaryInk, topLeft = Offset(6.dp.toPx(), 4.dp.toPx()))
                    drawText(targetDistLayout, color = palette.primaryInk, topLeft = Offset(6.dp.toPx(), 6.dp.toPx() + targetNameLayout.size.height))
                    drawText(
                        headingLayout,
                        color = palette.primaryInk,
                        topLeft = Offset(
                            size.width - headingLayout.size.width - 6.dp.toPx(),
                            size.height - headingLayout.size.height - 4.dp.toPx(),
                        ),
                    )
                }
            },
    )
}

private class CompassDynamicTextCache(
    private val measurer: androidx.compose.ui.text.TextMeasurer,
) {
    private var lastName: String? = null
    private var lastNameLayout: TextLayoutResult? = null
    private var lastDist: String? = null
    private var lastDistLayout: TextLayoutResult? = null
    private var lastHdg: String? = null
    private var lastHdgLayout: TextLayoutResult? = null

    private val nameStyle = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 10.sp)
    private val distStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        fontFeatureSettings = "tnum",
    )
    private val hdgStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 12.sp,
        fontFeatureSettings = "tnum",
    )

    fun targetName(s: String): TextLayoutResult {
        if (s == lastName && lastNameLayout != null) return lastNameLayout!!
        return measurer.measure(s, nameStyle).also { lastName = s; lastNameLayout = it }
    }

    fun targetDist(s: String): TextLayoutResult {
        if (s == lastDist && lastDistLayout != null) return lastDistLayout!!
        return measurer.measure(s, distStyle).also { lastDist = s; lastDistLayout = it }
    }

    fun heading(s: String): TextLayoutResult {
        if (s == lastHdg && lastHdgLayout != null) return lastHdgLayout!!
        return measurer.measure(s, hdgStyle).also { lastHdg = s; lastHdgLayout = it }
    }
}
