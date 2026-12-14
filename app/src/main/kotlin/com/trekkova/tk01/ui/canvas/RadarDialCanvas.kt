package com.trekkova.tk01.ui.canvas

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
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
import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.core.model.RangeScale
import com.trekkova.tk01.ui.theme.InstrumentPalette
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

private const val MAX_RENDER_BREADCRUMBS = 512
private const val MAX_WAYPOINT_LABELS = 32

private val CARDINAL_ANGLES = floatArrayOf(0f, 45f, 90f, 135f, 180f, 225f, 270f, 315f)
private val CARDINAL_NAMES = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

/**
 * High-performance 90Hz/120Hz Heading-Up breadcrumb radar dial.
 *
 * Key optimizations vs naive Canvas drawing:
 * 1. Pre-builds all 180 bezel degree ticks into 2 cached [Path]s inside [drawWithCache]
 *    (2 Skia drawPath calls rotated by `-heading` instead of 180 trig+drawLine calls/frame).
 * 2. Defers [stateHolder] reads into `onDrawBehind` inside a `graphicsLayer()` so heading
 *    and GNSS updates skip Composition and Layout completely (0 recompositions).
 * 3. Pre-allocates FloatArray coordinate/collision buffers and reuses Paths (0 GC churn).
 */
@Composable
fun RadarDialCanvas(
    stateHolder: State<InstrumentUiState>,
    paletteHolder: State<InstrumentPalette>,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()

    val projectedTrailXY = remember { FloatArray(MAX_RENDER_BREADCRUMBS * 2) }
    val targetXY = remember { FloatArray(2) }
    val occupiedLabelRects = remember { FloatArray(MAX_WAYPOINT_LABELS * 4) }
    val trailPath = remember { Path() }
    val arrowPath = remember { Path() }
    val dashedTrailEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f) }
    val dashedUncertaintyEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f) }

    // Pre-measure static strings ONCE (color is passed dynamically in drawText — zero re-measure on theme change!)
    val cardinalLayouts = remember(textMeasurer) {
        CARDINAL_NAMES.mapIndexed { idx, label ->
            val isPrimary = idx % 2 == 0
            textMeasurer.measure(
                text = label,
                style = TextStyle(
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = if (isPrimary) FontWeight.Bold else FontWeight.Medium,
                    fontSize = if (isPrimary) 16.sp else 11.sp,
                ),
            )
        }
    }

    val youLayout = remember(textMeasurer) {
        textMeasurer.measure(
            text = "YOU",
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
            ),
        )
    }

    val headingTitleLayout = remember(textMeasurer) {
        textMeasurer.measure(
            text = "HEADING",
            style = TextStyle(
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                fontSize = 9.sp,
            ),
        )
    }

    val dynamicCache = remember(textMeasurer) {
        RadarDynamicTextCache(textMeasurer)
    }

    Spacer(
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer()
            .drawWithCache {
                val cx = size.width * 0.5f
                val cy = size.height * 0.52f
                val minDim = min(size.width, size.height)
                val bezelOuterR = minDim * 0.415f
                val bezelBandPx = 11.dp.toPx()
                val radarRadiusPx = bezelOuterR - bezelBandPx
                val labelRingR = bezelOuterR + 13.dp.toPx()

                // Pre-build rotating 360-deg bezel ticks ONCE per size change (2 Paths total!)
                val majorTicksPath = Path()
                val minorTicksPath = Path()
                val fineInner = bezelOuterR - bezelBandPx * 0.42f
                val medInner = bezelOuterR - bezelBandPx * 0.68f
                for (deg in 0 until 360 step 2) {
                    val rad = Math.toRadians(deg.toDouble() - 90.0)
                    val cosA = cos(rad).toFloat()
                    val sinA = sin(rad).toFloat()
                    val ox = cx + cosA * bezelOuterR
                    val oy = cy + sinA * bezelOuterR
                    when {
                        deg % 30 == 0 -> {
                            majorTicksPath.moveTo(cx + cosA * radarRadiusPx, cy + sinA * radarRadiusPx)
                            majorTicksPath.lineTo(ox, oy)
                        }

                        deg % 10 == 0 -> {
                            majorTicksPath.moveTo(cx + cosA * medInner, cy + sinA * medInner)
                            majorTicksPath.lineTo(ox, oy)
                        }

                        else -> {
                            minorTicksPath.moveTo(cx + cosA * fineInner, cy + sinA * fineInner)
                            minorTicksPath.lineTo(ox, oy)
                        }
                    }
                }

                // Pre-build static center YOU chevron, corner arrow, and radar clip circle ONCE
                val triH = 9.dp.toPx()
                val triW = 6.5.dp.toPx()
                val youPath = Path().apply {
                    moveTo(cx, cy - triH)
                    lineTo(cx + triW, cy + triH * 0.7f)
                    lineTo(cx, cy + triH * 0.35f)
                    lineTo(cx - triW, cy + triH * 0.7f)
                    close()
                }
                val cornerCenterX = size.width - 44.dp.toPx()
                val cornerBaseY = size.height - 40.dp.toPx()
                val cornerArrowPath = Path().apply {
                    moveTo(cornerCenterX, cornerBaseY - 12.dp.toPx())
                    lineTo(cornerCenterX + 5.5.dp.toPx(), cornerBaseY + 2.dp.toPx())
                    lineTo(cornerCenterX, cornerBaseY - 1.dp.toPx())
                    lineTo(cornerCenterX - 5.5.dp.toPx(), cornerBaseY + 2.dp.toPx())
                    close()
                }
                val clipCirclePath = Path().apply {
                    addOval(Rect(cx - radarRadiusPx, cy - radarRadiusPx, cx + radarRadiusPx, cy + radarRadiusPx))
                }

                val outerStroke = Stroke(width = 1.6.dp.toPx())
                val innerBezelStroke = Stroke(width = 1.2.dp.toPx())
                val majorTickStroke = Stroke(width = 1.5.dp.toPx())
                val minorTickStroke = Stroke(width = 0.7.dp.toPx())
                val ringStrokePx = 1.dp.toPx()
                val ringStroke = Stroke(width = ringStrokePx)
                val uncertaintyStroke = Stroke(width = 1.5.dp.toPx(), pathEffect = dashedUncertaintyEffect)
                val trailStroke = Stroke(
                    width = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                    pathEffect = dashedTrailEffect,
                )
                val pinCircleStroke = Stroke(width = 1.6.dp.toPx())
                val youStroke = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round)
                val diagCos = cos(Math.toRadians(-48.0)).toFloat()
                val diagSin = sin(Math.toRadians(-48.0)).toFloat()

                onDrawBehind {
                    val state = stateHolder.value
                    val palette = paletteHolder.value
                    val headingOffset = -state.smoothedHeadingDeg.toFloat()

                    // 1. Bezel rings + pre-baked ticks rotated in 2 drawPath calls
                    drawCircle(palette.primaryInk, bezelOuterR, Offset(cx, cy), style = outerStroke)
                    drawCircle(palette.primaryInk, radarRadiusPx, Offset(cx, cy), style = innerBezelStroke)
                    rotate(degrees = headingOffset, pivot = Offset(cx, cy)) {
                        drawPath(minorTicksPath, palette.primaryInk.copy(alpha = 0.58f), style = minorTickStroke)
                        drawPath(majorTicksPath, palette.primaryInk, style = majorTickStroke)
                    }

                    // 2. Cardinal labels rotated upright around rim
                    for (i in CARDINAL_ANGLES.indices) {
                        val angleRad = Math.toRadians(CARDINAL_ANGLES[i].toDouble() + headingOffset - 90.0)
                        val lx = cx + cos(angleRad).toFloat() * labelRingR
                        val ly = cy + sin(angleRad).toFloat() * labelRingR
                        val layout = cardinalLayouts[i]
                        drawText(
                            textLayoutResult = layout,
                            color = palette.primaryInk,
                            topLeft = Offset(lx - layout.size.width * 0.5f, ly - layout.size.height * 0.5f),
                        )
                    }

                    // 3. Concentric range rings & crosshairs
                    drawCircle(palette.secondaryGrid, radarRadiusPx * 0.33f, Offset(cx, cy), style = ringStroke)
                    drawCircle(palette.secondaryGrid, radarRadiusPx * 0.66f, Offset(cx, cy), style = ringStroke)
                    drawLine(
                        palette.secondaryGrid.copy(alpha = 0.85f),
                        Offset(cx - radarRadiusPx, cy),
                        Offset(cx + radarRadiusPx, cy),
                        ringStrokePx,
                    )
                    drawLine(
                        palette.secondaryGrid.copy(alpha = 0.85f),
                        Offset(cx, cy - radarRadiusPx),
                        Offset(cx, cy + radarRadiusPx),
                        ringStrokePx,
                    )

                    val ringLabels = dynamicCache.ringLabels(state.rangeScale)
                    val fracs = floatArrayOf(0.33f, 0.66f, 1.0f)
                    val ringInk = palette.primaryInk.copy(alpha = 0.85f)
                    for (idx in 0..2) {
                        val r = radarRadiusPx * fracs[idx] - 7.dp.toPx()
                        val rl = ringLabels[idx]
                        drawText(
                            textLayoutResult = rl,
                            color = ringInk,
                            topLeft = Offset(
                                cx + diagCos * r - rl.size.width * 0.5f,
                                cy + diagSin * r - rl.size.height * 0.5f,
                            ),
                        )
                    }

                    // Reserve center YOU bounding box to prevent waypoint overlap
                    var occupiedCount = 1
                    val youLabelTop = cy + triH + 2.dp.toPx()
                    occupiedLabelRects[0] = cx - youLayout.size.width * 0.6f - 4.dp.toPx()
                    occupiedLabelRects[1] = cy - triH - 4.dp.toPx()
                    occupiedLabelRects[2] = cx + youLayout.size.width * 0.6f + 4.dp.toPx()
                    occupiedLabelRects[3] = youLabelTop + youLayout.size.height + 4.dp.toPx()

                    val fix = state.currentFix
                    if (fix != null) {
                        // 4. Stale / degraded uncertainty circle
                        if (state.isFixStale || state.isDegradedAccuracy) {
                            val uncertaintyPx = (fix.accuracyMeters * (radarRadiusPx / state.rangeScale.meters.toFloat()))
                                .coerceIn(12.dp.toPx(), radarRadiusPx * 0.95f)
                            drawCircle(
                                color = palette.primaryInk.copy(alpha = 0.72f),
                                radius = uncertaintyPx,
                                center = Offset(cx, cy),
                                style = uncertaintyStroke,
                            )
                        }

                        // 5. Clipped trail + non-target waypoints
                        clipPath(clipCirclePath) {
                            val count = state.trailCount
                            if (count >= 2) {
                                val step = if (count > MAX_RENDER_BREADCRUMBS) {
                                    (count + MAX_RENDER_BREADCRUMBS - 1) / MAX_RENDER_BREADCRUMBS
                                } else {
                                    1
                                }
                                var outCount = 0
                                var idx = 0
                                while (idx < count && outCount < MAX_RENDER_BREADCRUMBS) {
                                    NavigationMath.projectToCanvasInto(
                                        latPointDeg = state.trailLatitudes[idx],
                                        lonPointDeg = state.trailLongitudes[idx],
                                        latUserDeg = fix.latitude,
                                        lonUserDeg = fix.longitude,
                                        rangeScaleMeters = state.rangeScale.meters,
                                        radarRadiusPx = radarRadiusPx,
                                        smoothedHeadingDeg = state.smoothedHeadingDeg,
                                        centerX = cx,
                                        centerY = cy,
                                        outXY = projectedTrailXY,
                                        offset = outCount * 2,
                                    )
                                    outCount++
                                    idx += step
                                }
                                if ((count - 1) % step != 0 && outCount < MAX_RENDER_BREADCRUMBS) {
                                    NavigationMath.projectToCanvasInto(
                                        latPointDeg = state.trailLatitudes[count - 1],
                                        lonPointDeg = state.trailLongitudes[count - 1],
                                        latUserDeg = fix.latitude,
                                        lonUserDeg = fix.longitude,
                                        rangeScaleMeters = state.rangeScale.meters,
                                        radarRadiusPx = radarRadiusPx,
                                        smoothedHeadingDeg = state.smoothedHeadingDeg,
                                        centerX = cx,
                                        centerY = cy,
                                        outXY = projectedTrailXY,
                                        offset = outCount * 2,
                                    )
                                    outCount++
                                }

                                trailPath.reset()
                                trailPath.moveTo(projectedTrailXY[0], projectedTrailXY[1])
                                for (p in 1 until outCount) {
                                    trailPath.lineTo(projectedTrailXY[p * 2], projectedTrailXY[p * 2 + 1])
                                }
                                drawPath(trailPath, palette.primaryInk, style = trailStroke)
                            }

                            for (i in state.waypoints.indices) {
                                val wp = state.waypoints[i]
                                if (wp.id == state.activeTargetId) continue
                                NavigationMath.projectToCanvasInto(
                                    latPointDeg = wp.latitude,
                                    lonPointDeg = wp.longitude,
                                    latUserDeg = fix.latitude,
                                    lonUserDeg = fix.longitude,
                                    rangeScaleMeters = state.rangeScale.meters,
                                    radarRadiusPx = radarRadiusPx,
                                    smoothedHeadingDeg = state.smoothedHeadingDeg,
                                    centerX = cx,
                                    centerY = cy,
                                    outXY = targetXY,
                                )
                                val wx = targetXY[0]
                                val wy = targetXY[1]
                                if (hypot((wx - cx).toDouble(), (wy - cy).toDouble()) <= radarRadiusPx + 8f) {
                                    drawCircle(palette.primaryInk, 3.5.dp.toPx(), Offset(wx, wy))
                                    val wl = dynamicCache.waypointLabel(wp.label)
                                    val lw = wl.size.width.toFloat()
                                    val lh = wl.size.height.toFloat()
                                    val pad = 6.dp.toPx()
                                    val candX = floatArrayOf(wx + pad, wx - pad - lw, wx - lw * 0.5f, wx - lw * 0.5f)
                                    val candY = floatArrayOf(wy - lh * 0.5f, wy - lh * 0.5f, wy - pad - lh, wy + pad)
                                    for (c in 0..3) {
                                        val lx = candX[c]
                                        val ly = candY[c]
                                        if (!overlapsOccupied(occupiedLabelRects, occupiedCount, lx, ly, lx + lw, ly + lh)) {
                                            drawText(wl, color = palette.primaryInk, topLeft = Offset(lx, ly))
                                            if (occupiedCount < MAX_WAYPOINT_LABELS) {
                                                val base = occupiedCount * 4
                                                occupiedLabelRects[base] = lx
                                                occupiedLabelRects[base + 1] = ly
                                                occupiedLabelRects[base + 2] = lx + lw
                                                occupiedLabelRects[base + 3] = ly + lh
                                                occupiedCount++
                                            }
                                            break
                                        }
                                    }
                                }
                            }
                        }

                        // 6. Active target (or HIKE backtrack breadcrumb) pin & vector arrow
                        val isBacktrack = state.reverseBacktrackActive &&
                            state.backtrackIndex != null &&
                            state.trailCount > 0
                        val targetWp = if (isBacktrack) null else state.activeTarget
                        if (isBacktrack || targetWp != null) {
                            val targetLat: Double
                            val targetLon: Double
                            val labelStr: String
                            if (isBacktrack) {
                                val bIdx = (state.backtrackIndex ?: 0).coerceIn(0, state.trailCount - 1)
                                targetLat = state.trailLatitudes[bIdx]
                                targetLon = state.trailLongitudes[bIdx]
                                labelStr = "BACKTRACK"
                            } else {
                                targetLat = targetWp!!.latitude
                                targetLon = targetWp.longitude
                                labelStr = targetWp.label
                            }

                            NavigationMath.projectToCanvasInto(
                                latPointDeg = targetLat,
                                lonPointDeg = targetLon,
                                latUserDeg = fix.latitude,
                                lonUserDeg = fix.longitude,
                                rangeScaleMeters = state.rangeScale.meters,
                                radarRadiusPx = radarRadiusPx,
                                smoothedHeadingDeg = state.smoothedHeadingDeg,
                                centerX = cx,
                                centerY = cy,
                                outXY = targetXY,
                            )
                            val dx = targetXY[0] - cx
                            val dy = targetXY[1] - cy
                            val distPx = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                            val clampedDist = distPx.coerceAtMost(radarRadiusPx - 8.dp.toPx())
                            val ux = if (distPx > 1f) dx / distPx else 0f
                            val uy = if (distPx > 1f) dy / distPx else -1f
                            val pinX = cx + ux * clampedDist
                            val pinY = cy + uy * clampedDist

                            drawCircle(palette.primaryInk, 5.dp.toPx(), Offset(pinX, pinY), style = pinCircleStroke)
                            val poleTopY = pinY - 13.dp.toPx()
                            drawLine(palette.primaryInk, Offset(pinX, pinY), Offset(pinX, poleTopY), 1.8.dp.toPx())
                            arrowPath.reset()
                            arrowPath.moveTo(pinX, poleTopY)
                            arrowPath.lineTo(pinX + 9.dp.toPx(), poleTopY + 3.5.dp.toPx())
                            arrowPath.lineTo(pinX, poleTopY + 7.dp.toPx())
                            arrowPath.close()
                            drawPath(arrowPath, color = palette.primaryInk)

                            val wl = dynamicCache.waypointLabel(labelStr)
                            val tlw = wl.size.width.toFloat()
                            val tlh = wl.size.height.toFloat()
                            val tx = (pinX - tlw * 0.5f).coerceIn(8f, size.width - tlw - 8f)
                            val tyBelow = (pinY + 8.dp.toPx()).coerceAtMost(size.height - tlh - 4f)
                            val tyAbove = (poleTopY - tlh - 4.dp.toPx()).coerceAtLeast(4f)
                            val ty = if (overlapsOccupied(occupiedLabelRects, occupiedCount, tx, tyBelow, tx + tlw, tyBelow + tlh)) {
                                tyAbove
                            } else {
                                tyBelow
                            }
                            drawText(wl, color = palette.primaryInk, topLeft = Offset(tx, ty))

                            val arrowStart = 12.dp.toPx()
                            val arrowEnd = (clampedDist - 12.dp.toPx()).coerceAtLeast(arrowStart + 14.dp.toPx())
                            if (distPx > 18.dp.toPx()) {
                                val sx = cx + ux * arrowStart
                                val sy = cy + uy * arrowStart
                                val ex = cx + ux * arrowEnd
                                val ey = cy + uy * arrowEnd

                                drawLine(palette.primaryInk, Offset(sx, sy), Offset(ex, ey), 3.2.dp.toPx(), StrokeCap.Round)

                                val headLen = 9.dp.toPx()
                                val headHalfW = 5.dp.toPx()
                                val px = -uy
                                val py = ux
                                arrowPath.reset()
                                arrowPath.moveTo(ex + ux * 3.dp.toPx(), ey + uy * 3.dp.toPx())
                                arrowPath.lineTo(ex - ux * headLen + px * headHalfW, ey - uy * headLen + py * headHalfW)
                                arrowPath.lineTo(ex - ux * headLen - px * headHalfW, ey - uy * headLen - py * headHalfW)
                                arrowPath.close()
                                drawPath(arrowPath, color = palette.primaryInk)

                                val d = state.targetDistanceMeters
                                val b = state.targetBearingDeg
                                if (d != null && b != null && arrowEnd - arrowStart > 36.dp.toPx()) {
                                    val callout = dynamicCache.shaftLabel(
                                        "${Formatters.formatDistance(d)} • ${Formatters.formatBearing(b)}",
                                    )
                                    val midX = (sx + ex) * 0.5f + px * 8.dp.toPx()
                                    val midY = (sy + ey) * 0.5f + py * 8.dp.toPx()
                                    var angleDeg = Math.toDegrees(atan2(uy.toDouble(), ux.toDouble())).toFloat()
                                    if (angleDeg > 90f || angleDeg < -90f) angleDeg += 180f
                                    rotate(degrees = angleDeg, pivot = Offset(midX, midY)) {
                                        drawText(
                                            callout,
                                            color = palette.primaryInk,
                                            topLeft = Offset(
                                                midX - callout.size.width * 0.5f,
                                                midY - callout.size.height * 0.5f,
                                            ),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 7. Center YOU arrowhead (fixed upright)
                    drawPath(youPath, color = palette.lcdBackground)
                    drawPath(youPath, color = palette.primaryInk, style = youStroke)
                    drawText(youLayout, color = palette.primaryInk, topLeft = Offset(cx - youLayout.size.width * 0.5f, youLabelTop))

                    // 8. Bottom-right corner HEADING readout
                    drawPath(cornerArrowPath, color = palette.primaryInk)
                    drawText(
                        headingTitleLayout,
                        color = palette.primaryInk,
                        topLeft = Offset(cornerCenterX - headingTitleLayout.size.width * 0.5f, cornerBaseY + 4.dp.toPx()),
                    )
                    val headingVal = dynamicCache.headingValue(Formatters.formatHeading(state.smoothedHeadingDeg))
                    drawText(
                        headingVal,
                        color = palette.primaryInk,
                        topLeft = Offset(
                            cornerCenterX - headingVal.size.width * 0.5f,
                            cornerBaseY + 4.dp.toPx() + headingTitleLayout.size.height,
                        ),
                    )
                }
            },
    )
}

private class RadarDynamicTextCache(
    private val measurer: androidx.compose.ui.text.TextMeasurer,
) {
    private val wpCache = HashMap<String, TextLayoutResult>(16)
    private val ringCache = HashMap<RangeScale, List<TextLayoutResult>>(5)
    private var lastHeadingStr: String? = null
    private var lastHeadingLayout: TextLayoutResult? = null
    private var lastShaftStr: String? = null
    private var lastShaftLayout: TextLayoutResult? = null

    private val wpStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 10.sp,
    )
    private val ringStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 9.sp,
        fontFeatureSettings = "tnum",
    )
    private val headingStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 14.sp,
        fontFeatureSettings = "tnum",
    )
    private val shaftStyle = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Bold,
        fontSize = 9.sp,
        fontFeatureSettings = "tnum",
    )

    fun ringLabels(scale: RangeScale): List<TextLayoutResult> {
        return ringCache.getOrPut(scale) {
            ringLabelsFor(scale).map { measurer.measure(it, ringStyle) }
        }
    }

    fun waypointLabel(text: String): TextLayoutResult {
        return wpCache.getOrPut(text) { measurer.measure(text, wpStyle) }
    }

    fun headingValue(text: String): TextLayoutResult {
        if (text == lastHeadingStr && lastHeadingLayout != null) return lastHeadingLayout!!
        return measurer.measure(text, headingStyle).also {
            lastHeadingStr = text
            lastHeadingLayout = it
        }
    }

    fun shaftLabel(text: String): TextLayoutResult {
        if (text == lastShaftStr && lastShaftLayout != null) return lastShaftLayout!!
        return measurer.measure(text, shaftStyle).also {
            lastShaftStr = text
            lastShaftLayout = it
        }
    }
}

private fun ringLabelsFor(scale: RangeScale): List<String> = when (scale) {
    RangeScale.M50 -> listOf("15m", "35m", "50m")
    RangeScale.M100 -> listOf("35m", "70m", "100m")
    RangeScale.M250 -> listOf("85m", "170m", "250m")
    RangeScale.M500 -> listOf("165m", "335m", "500m")
    RangeScale.M1000 -> listOf("330m", "665m", "1km")
}

private fun overlapsOccupied(
    rects: FloatArray,
    count: Int,
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
): Boolean {
    for (i in 0 until count) {
        val b = i * 4
        if (left < rects[b + 2] && right > rects[b] && top < rects[b + 3] && bottom > rects[b + 1]) {
            return true
        }
    }
    return false
}
