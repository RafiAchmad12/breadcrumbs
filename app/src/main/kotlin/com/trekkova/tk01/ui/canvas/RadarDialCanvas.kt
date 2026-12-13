package com.trekkova.tk01.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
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
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val MAX_RENDER_BREADCRUMBS = 512
private const val MAX_WAYPOINT_LABELS = 32

private val CARDINAL_ANGLES = floatArrayOf(0f, 45f, 90f, 135f, 180f, 225f, 270f, 315f)
private val CARDINAL_NAMES = arrayOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")

/**
 * 120Hz zero-allocation Heading-Up breadcrumb radar dial matching docs/references mockups.
 * Reuses pre-allocated FloatArray coordinates, Paths, and cached TextLayoutResults.
 */
@Composable
fun RadarDialCanvas(
    state: InstrumentUiState,
    palette: InstrumentPalette,
    modifier: Modifier = Modifier,
) {
    val textMeasurer = rememberTextMeasurer()

    // Pre-allocated render buffers & reusable Paths (zero GC inside DrawScope)
    val projectedTrailXY = remember { FloatArray(MAX_RENDER_BREADCRUMBS * 2) }
    val targetXY = remember { FloatArray(2) }
    val occupiedLabelRects = remember { FloatArray(MAX_WAYPOINT_LABELS * 4) }
    val trailPath = remember { Path() }
    val clipCirclePath = remember { Path() }
    val arrowPath = remember { Path() }
    val youPath = remember { Path() }
    val cornerArrowPath = remember { Path() }
    val dashedTrailEffect = remember { PathEffect.dashPathEffect(floatArrayOf(10f, 7f), 0f) }
    val dashedUncertaintyEffect = remember { PathEffect.dashPathEffect(floatArrayOf(12f, 9f), 0f) }

    val cardinalLayouts = remember(palette.primaryInk, palette.secondaryGrid) {
        CARDINAL_NAMES.mapIndexed { idx, label ->
            val isPrimary = idx % 2 == 0
            textMeasurer.measure(
                text = label,
                style = TextStyle(
                    color = palette.primaryInk,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = if (isPrimary) FontWeight.Bold else FontWeight.Medium,
                    fontSize = if (isPrimary) 16.sp else 11.sp,
                ),
            )
        }
    }

    val youLayout = remember(palette.primaryInk) {
        textMeasurer.measure(
            text = "YOU",
            style = TextStyle(
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 10.sp,
            ),
        )
    }

    val headingTitleLayout = remember(palette.primaryInk) {
        textMeasurer.measure(
            text = "HEADING",
            style = TextStyle(
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Medium,
                fontSize = 9.sp,
            ),
        )
    }

    val headingValueText = Formatters.formatHeading(state.smoothedHeadingDeg)
    val headingValueLayout = remember(headingValueText, palette.primaryInk) {
        textMeasurer.measure(
            text = headingValueText,
            style = TextStyle(
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                fontFeatureSettings = "tnum",
            ),
        )
    }

    val ringLabels = remember(state.rangeScale, palette.primaryInk) {
        ringLabelsFor(state.rangeScale).map { text ->
            textMeasurer.measure(
                text = text,
                style = TextStyle(
                    color = palette.primaryInk.copy(alpha = 0.85f),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.sp,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }

    val waypointLayouts = remember(state.waypoints, palette.primaryInk) {
        state.waypoints.map { wp ->
            textMeasurer.measure(
                text = wp.label,
                style = TextStyle(
                    color = palette.primaryInk,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                ),
            )
        }
    }

    val shaftCalloutText = remember(state.targetDistanceMeters, state.targetBearingDeg) {
        val d = state.targetDistanceMeters
        val b = state.targetBearingDeg
        if (d != null && b != null) {
            "${Formatters.formatDistance(d)} • ${Formatters.formatBearing(b)}"
        } else {
            null
        }
    }
    val shaftCalloutLayout = remember(shaftCalloutText, palette.primaryInk) {
        shaftCalloutText?.let {
            textMeasurer.measure(
                text = it,
                style = TextStyle(
                    color = palette.primaryInk,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 9.sp,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width * 0.5f
        val cy = size.height * 0.52f
        val minDim = min(size.width, size.height)
        val bezelOuterR = minDim * 0.415f
        val bezelBandPx = 11.dp.toPx()
        val radarRadiusPx = bezelOuterR - bezelBandPx

        val headingRadOffset = -state.smoothedHeadingDeg

        // 1. Rotating 360-degree outer bezel ring & ticks
        drawCircle(
            color = palette.primaryInk,
            radius = bezelOuterR,
            center = Offset(cx, cy),
            style = Stroke(width = 1.6.dp.toPx()),
        )
        drawCircle(
            color = palette.primaryInk,
            radius = radarRadiusPx,
            center = Offset(cx, cy),
            style = Stroke(width = 1.2.dp.toPx()),
        )

        val fineTickInner = bezelOuterR - bezelBandPx * 0.42f
        val medTickInner = bezelOuterR - bezelBandPx * 0.68f
        val majorTickInner = radarRadiusPx
        for (deg in 0 until 360 step 2) {
            val screenAngleRad = Math.toRadians(deg.toDouble() + headingRadOffset - 90.0)
            val cosA = cos(screenAngleRad).toFloat()
            val sinA = sin(screenAngleRad).toFloat()
            val isMajor = deg % 30 == 0
            val isMed = deg % 10 == 0
            val innerR = when {
                isMajor -> majorTickInner
                isMed -> medTickInner
                else -> fineTickInner
            }
            val strokeW = when {
                isMajor -> 1.8.dp.toPx()
                isMed -> 1.1.dp.toPx()
                else -> 0.7.dp.toPx()
            }
            drawLine(
                color = if (isMajor || isMed) palette.primaryInk else palette.primaryInk.copy(alpha = 0.6f),
                start = Offset(cx + cosA * innerR, cy + sinA * innerR),
                end = Offset(cx + cosA * bezelOuterR, cy + sinA * bezelOuterR),
                strokeWidth = strokeW,
            )
        }

        // 2. Cardinal & intercardinal labels rotated by -smoothedHeadingDeg
        val labelRingR = bezelOuterR + 13.dp.toPx()
        for (i in CARDINAL_ANGLES.indices) {
            val angleRad = Math.toRadians(CARDINAL_ANGLES[i].toDouble() + headingRadOffset - 90.0)
            val lx = cx + cos(angleRad).toFloat() * labelRingR
            val ly = cy + sin(angleRad).toFloat() * labelRingR
            val layout = cardinalLayouts[i]
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(lx - layout.size.width * 0.5f, ly - layout.size.height * 0.5f),
            )
        }

        // 3. Concentric range rings & crosshairs
        val ringStroke = 1.dp.toPx()
        val ringFractions = floatArrayOf(0.33f, 0.66f, 1.0f)
        for (idx in 0..1) {
            drawCircle(
                color = palette.secondaryGrid,
                radius = radarRadiusPx * ringFractions[idx],
                center = Offset(cx, cy),
                style = Stroke(width = ringStroke),
            )
        }
        drawLine(
            color = palette.secondaryGrid.copy(alpha = 0.85f),
            start = Offset(cx - radarRadiusPx, cy),
            end = Offset(cx + radarRadiusPx, cy),
            strokeWidth = ringStroke,
        )
        drawLine(
            color = palette.secondaryGrid.copy(alpha = 0.85f),
            start = Offset(cx, cy - radarRadiusPx),
            end = Offset(cx, cy + radarRadiusPx),
            strokeWidth = ringStroke,
        )

        // Range ring labels along upper-right diagonal
        val labelRad = Math.toRadians(-48.0)
        val diagCos = cos(labelRad).toFloat()
        val diagSin = sin(labelRad).toFloat()
        for (idx in 0..2) {
            val r = radarRadiusPx * ringFractions[idx] - 7.dp.toPx()
            val rl = ringLabels[idx]
            drawText(
                textLayoutResult = rl,
                topLeft = Offset(
                    cx + diagCos * r - rl.size.width * 0.5f,
                    cy + diagSin * r - rl.size.height * 0.5f,
                ),
            )
        }

        val fix = state.currentFix
        // Track occupied label boxes (start with center YOU label zone so waypoints never collide with YOU)
        var occupiedCount = 0
        val youTriH = 9.dp.toPx()
        val youLabelTop = cy + youTriH + 2.dp.toPx()
        occupiedLabelRects[0] = cx - youLayout.size.width * 0.6f - 4.dp.toPx()
        occupiedLabelRects[1] = cy - youTriH - 4.dp.toPx()
        occupiedLabelRects[2] = cx + youLayout.size.width * 0.6f + 4.dp.toPx()
        occupiedLabelRects[3] = youLabelTop + youLayout.size.height + 4.dp.toPx()
        occupiedCount = 1

        if (fix != null) {
            // 4. Stale or degraded-accuracy GNSS uncertainty circle (Spec Section 2.4)
            if (state.isFixStale || state.isDegradedAccuracy) {
                val uncertaintyPx = (fix.accuracyMeters * (radarRadiusPx / state.rangeScale.meters.toFloat()))
                    .coerceIn(12.dp.toPx(), radarRadiusPx * 0.95f)
                drawCircle(
                    color = palette.primaryInk.copy(alpha = 0.75f),
                    radius = uncertaintyPx,
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.5.dp.toPx(), pathEffect = dashedUncertaintyEffect),
                )
            }

            // 5. Clipped breadcrumb trail & waypoints
            clipCirclePath.reset()
            clipCirclePath.addOval(
                androidx.compose.ui.geometry.Rect(
                    cx - radarRadiusPx,
                    cy - radarRadiusPx,
                    cx + radarRadiusPx,
                    cy + radarRadiusPx,
                ),
            )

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

                    // Ensure final breadcrumb connects right up to current position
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
                    drawPath(
                        path = trailPath,
                        color = palette.primaryInk,
                        style = Stroke(
                            width = 2.2.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round,
                            pathEffect = dashedTrailEffect,
                        ),
                    )
                }

                // Non-target waypoint dots inside radar circle (de-conflicted against YOU & prior labels)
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
                        drawCircle(
                            color = palette.primaryInk,
                            radius = 3.5.dp.toPx(),
                            center = Offset(wx, wy),
                        )
                        val wl = waypointLayouts[i]
                        val lw = wl.size.width.toFloat()
                        val lh = wl.size.height.toFloat()
                        val pad = 6.dp.toPx()
                        // Try right, left, above, below offsets to avoid overlapping YOU or another waypoint
                        val candX = floatArrayOf(wx + pad, wx - pad - lw, wx - lw * 0.5f, wx - lw * 0.5f)
                        val candY = floatArrayOf(wy - lh * 0.5f, wy - lh * 0.5f, wy - pad - lh, wy + pad)
                        for (c in 0..3) {
                            val lx = candX[c]
                            val ly = candY[c]
                            if (!overlapsOccupied(occupiedLabelRects, occupiedCount, lx, ly, lx + lw, ly + lh)) {
                                drawText(textLayoutResult = wl, topLeft = Offset(lx, ly))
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

            // 6. Active target waypoint (or HIKE reverse backtrack breadcrumb) flag & vector arrow
            val isBacktrack = state.reverseBacktrackActive &&
                state.backtrackIndex != null &&
                state.trailCount > 0
            val targetIndex = if (isBacktrack) -1 else state.waypoints.indexOfFirst { it.id == state.activeTargetId }
            val hasTarget = isBacktrack || targetIndex >= 0
            if (hasTarget) {
                val targetLat: Double
                val targetLon: Double
                val wpLayout: androidx.compose.ui.text.TextLayoutResult?
                if (isBacktrack) {
                    val bIdx = (state.backtrackIndex ?: 0).coerceIn(0, state.trailCount - 1)
                    targetLat = state.trailLatitudes[bIdx]
                    targetLon = state.trailLongitudes[bIdx]
                    wpLayout = null
                } else {
                    val target = state.waypoints[targetIndex]
                    targetLat = target.latitude
                    targetLon = target.longitude
                    wpLayout = waypointLayouts[targetIndex]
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

                // Target flag-on-circle pin
                val pinBaseRadius = 5.dp.toPx()
                drawCircle(
                    color = palette.primaryInk,
                    radius = pinBaseRadius,
                    center = Offset(pinX, pinY),
                    style = Stroke(width = 1.6.dp.toPx()),
                )
                val poleTopY = pinY - 13.dp.toPx()
                drawLine(
                    color = palette.primaryInk,
                    start = Offset(pinX, pinY),
                    end = Offset(pinX, poleTopY),
                    strokeWidth = 1.8.dp.toPx(),
                )
                arrowPath.reset()
                arrowPath.moveTo(pinX, poleTopY)
                arrowPath.lineTo(pinX + 9.dp.toPx(), poleTopY + 3.5.dp.toPx())
                arrowPath.lineTo(pinX, poleTopY + 7.dp.toPx())
                arrowPath.close()
                drawPath(arrowPath, color = palette.primaryInk)

                if (wpLayout != null) {
                    val tlw = wpLayout.size.width.toFloat()
                    val tlh = wpLayout.size.height.toFloat()
                    val targetLabelX = (pinX - tlw * 0.5f).coerceIn(8f, size.width - tlw - 8f)
                    val targetLabelYBelow = (pinY + 8.dp.toPx()).coerceAtMost(size.height - tlh - 4f)
                    val targetLabelYAbove = (poleTopY - tlh - 4.dp.toPx()).coerceAtLeast(4f)
                    val finalTargetY = if (
                        overlapsOccupied(
                            occupiedLabelRects,
                            occupiedCount,
                            targetLabelX,
                            targetLabelYBelow,
                            targetLabelX + tlw,
                            targetLabelYBelow + tlh,
                        )
                    ) {
                        targetLabelYAbove
                    } else {
                        targetLabelYBelow
                    }
                    drawText(
                        textLayoutResult = wpLayout,
                        topLeft = Offset(targetLabelX, finalTargetY),
                    )
                }

                // Vector arrow from YOU toward active target
                val arrowStart = 12.dp.toPx()
                val arrowEnd = (clampedDist - 12.dp.toPx()).coerceAtLeast(arrowStart + 14.dp.toPx())
                if (distPx > 18.dp.toPx()) {
                    val sx = cx + ux * arrowStart
                    val sy = cy + uy * arrowStart
                    val ex = cx + ux * arrowEnd
                    val ey = cy + uy * arrowEnd

                    drawLine(
                        color = palette.primaryInk,
                        start = Offset(sx, sy),
                        end = Offset(ex, ey),
                        strokeWidth = 3.2.dp.toPx(),
                        cap = StrokeCap.Round,
                    )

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

                    // Shaft distance/bearing label
                    if (shaftCalloutLayout != null && arrowEnd - arrowStart > 36.dp.toPx()) {
                        val midX = (sx + ex) * 0.5f + px * 8.dp.toPx()
                        val midY = (sy + ey) * 0.5f + py * 8.dp.toPx()
                        var angleDeg = Math.toDegrees(kotlin.math.atan2(uy.toDouble(), ux.toDouble())).toFloat()
                        if (angleDeg > 90f || angleDeg < -90f) angleDeg += 180f
                        rotate(degrees = angleDeg, pivot = Offset(midX, midY)) {
                            drawText(
                                textLayoutResult = shaftCalloutLayout,
                                topLeft = Offset(
                                    midX - shaftCalloutLayout.size.width * 0.5f,
                                    midY - shaftCalloutLayout.size.height * 0.5f,
                                ),
                            )
                        }
                    }
                }
            }
        }

        // 7. Center YOU arrowhead (always upright at 12 o'clock)
        val triH = 9.dp.toPx()
        val triW = 6.5.dp.toPx()
        youPath.reset()
        youPath.moveTo(cx, cy - triH)
        youPath.lineTo(cx + triW, cy + triH * 0.7f)
        youPath.lineTo(cx, cy + triH * 0.35f)
        youPath.lineTo(cx - triW, cy + triH * 0.7f)
        youPath.close()
        drawPath(youPath, color = palette.lcdBackground)
        drawPath(youPath, color = palette.primaryInk, style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round))

        drawText(
            textLayoutResult = youLayout,
            topLeft = Offset(cx - youLayout.size.width * 0.5f, cy + triH + 2.dp.toPx()),
        )

        // 8. Bottom-right corner HEADING indicator matching mockup
        val cornerCenterX = size.width - 44.dp.toPx()
        val cornerBaseY = size.height - 40.dp.toPx()
        cornerArrowPath.reset()
        cornerArrowPath.moveTo(cornerCenterX, cornerBaseY - 12.dp.toPx())
        cornerArrowPath.lineTo(cornerCenterX + 5.5.dp.toPx(), cornerBaseY + 2.dp.toPx())
        cornerArrowPath.lineTo(cornerCenterX, cornerBaseY - 1.dp.toPx())
        cornerArrowPath.lineTo(cornerCenterX - 5.5.dp.toPx(), cornerBaseY + 2.dp.toPx())
        cornerArrowPath.close()
        drawPath(cornerArrowPath, color = palette.primaryInk)

        drawText(
            textLayoutResult = headingTitleLayout,
            topLeft = Offset(cornerCenterX - headingTitleLayout.size.width * 0.5f, cornerBaseY + 4.dp.toPx()),
        )
        drawText(
            textLayoutResult = headingValueLayout,
            topLeft = Offset(
                cornerCenterX - headingValueLayout.size.width * 0.5f,
                cornerBaseY + 4.dp.toPx() + headingTitleLayout.size.height,
            ),
        )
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
