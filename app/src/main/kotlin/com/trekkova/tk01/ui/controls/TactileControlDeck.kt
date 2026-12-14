package com.trekkova.tk01.ui.controls

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trekkova.tk01.DeckUiState
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.RangeScale
import com.trekkova.tk01.core.model.ViewMode
import com.trekkova.tk01.ui.theme.ChassisColors

/**
 * Bottom 35% machined polymer hardware control deck matching docs/references.
 * Isolated via [DeckUiState] so high-frequency GNSS/compass ticks never cause button recomposition.
 */
@Composable
fun TactileControlDeck(
    deckState: DeckUiState,
    simSpeedMultiplier: Int,
    onPressDown: () -> Unit,
    onMarkTap: () -> Unit,
    onMarkLongPress: () -> Unit,
    onZoomStep: (zoomIn: Boolean) -> Unit,
    onCycleTarget: (forward: Boolean) -> Unit,
    onViewModeTap: () -> Unit,
    onViewModeLongPress: () -> Unit,
    onToggleRecording: (Boolean) -> Unit,
    onRangeWheelStep: (zoomIn: Boolean) -> Unit,
    onSelectRangeScale: (RangeScale) -> Unit,
    onFooterLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ChassisColors.PolymerBody)
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // Subtle machined horizontal chassis seam
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(
                    Brush.verticalGradient(
                        listOf(ChassisColors.DropShadow, ChassisColors.BevelHighlight.copy(alpha = 0.6f)),
                    ),
                ),
        )

        Spacer(modifier = Modifier.height(6.dp))

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 1. Bottom-Left: Tall Safety Orange MARK WAYPOINT key
            MarkWaypointHardwareKey(
                activeStampCode = deckState.activeStampType.code,
                onPressDown = onPressDown,
                onTap = onMarkTap,
                onLongPress = onMarkLongPress,
                modifier = Modifier
                    .weight(0.28f)
                    .fillMaxHeight(),
            )

            // 2-4. Bottom-Center: ZOOM -/+, VIEW MODE, REC TRACK
            Column(
                modifier = Modifier
                    .weight(0.45f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ZoomRockerControl(
                    onPressDown = onPressDown,
                    onZoomOut = { onZoomStep(false) },
                    onZoomIn = { onZoomStep(true) },
                    onPrevTarget = { onCycleTarget(false) },
                    onNextTarget = { onCycleTarget(true) },
                    modifier = Modifier
                        .weight(0.92f)
                        .fillMaxWidth(),
                )

                ViewModeHardwareKey(
                    viewMode = deckState.viewMode,
                    profile = deckState.profile,
                    onPressDown = onPressDown,
                    onTap = onViewModeTap,
                    onLongPress = onViewModeLongPress,
                    modifier = Modifier
                        .weight(1.08f)
                        .fillMaxWidth(),
                )

                RecTrackBistableSwitch(
                    isRecording = deckState.isRecording,
                    onToggle = onToggleRecording,
                    modifier = Modifier
                        .weight(0.88f)
                        .fillMaxWidth(),
                )
            }

            // 5. Bottom-Right: Vertical RANGE SCALE knurled rotary wheel
            RangeScaleKnurledWheel(
                selectedScale = deckState.rangeScale,
                onWheelStep = onRangeWheelStep,
                onSelectScale = onSelectRangeScale,
                modifier = Modifier
                    .weight(0.27f)
                    .fillMaxHeight(),
            )
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Bottom chassis status footer (single line; long-press toggles desk Simulator 1x/5x)
        ChassisFooterBar(
            deckState = deckState,
            simSpeedMultiplier = simSpeedMultiplier,
            onLongPress = onFooterLongPress,
        )
    }
}

@Composable
private fun MarkWaypointHardwareKey(
    activeStampCode: String,
    onPressDown: () -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val translationY by animateDpAsState(if (pressed) 3.dp else 0.dp, tween(25), label = "markPress")
    val density = LocalDensity.current

    // Recessed molded well
    Box(
        modifier = modifier
            .background(Color(0xFF101211), RoundedCornerShape(14.dp))
            .border(1.dp, ChassisColors.BevelHighlight.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
            .padding(4.dp),
    ) {
        val flagPath = remember { Path() }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    this.translationY = with(density) { translationY.toPx() }
                }
                .clip(RoundedCornerShape(11.dp))
                .background(
                    Brush.verticalGradient(
                        colors = if (pressed) {
                            listOf(ChassisColors.ActionOrangePressed, Color(0xFFB3400B))
                        } else {
                            listOf(Color(0xFFF2702D), ChassisColors.ActionOrange, ChassisColors.ActionOrangePressed)
                        },
                    ),
                )
                .border(
                    width = 1.dp,
                    brush = Brush.verticalGradient(
                        listOf(Color(0xFFFFA573).copy(alpha = 0.6f), Color(0xFF7E2B06)),
                    ),
                    shape = RoundedCornerShape(11.dp),
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            onPressDown()
                            try {
                                awaitRelease()
                            } finally {
                                pressed = false
                            }
                        },
                        onTap = { onTap() },
                        onLongPress = { onLongPress() },
                    )
                }
                .padding(horizontal = 4.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Canvas(modifier = Modifier.size(34.dp)) {
                    val poleX = size.width * 0.28f
                    val topY = size.height * 0.14f
                    val botY = size.height * 0.88f

                    // Subtle lower highlight for molded deboss look
                    val ink = Color(0xFF5A1E05)
                    val rim = Color(0xFFFFA472).copy(alpha = 0.4f)

                    drawLine(
                        color = rim,
                        start = Offset(poleX + 1.dp.toPx(), topY + 1.dp.toPx()),
                        end = Offset(poleX + 1.dp.toPx(), botY + 1.dp.toPx()),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = ink,
                        start = Offset(poleX, topY),
                        end = Offset(poleX, botY),
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                    )

                    flagPath.reset()
                    flagPath.moveTo(poleX + 2.dp.toPx(), topY + 2.dp.toPx())
                    flagPath.quadraticTo(
                        size.width * 0.52f,
                        topY - 2.dp.toPx(),
                        size.width * 0.84f,
                        topY + size.height * 0.14f,
                    )
                    flagPath.lineTo(size.width * 0.80f, topY + size.height * 0.42f)
                    flagPath.quadraticTo(
                        size.width * 0.50f,
                        topY + size.height * 0.28f,
                        poleX + 2.dp.toPx(),
                        topY + size.height * 0.36f,
                    )
                    flagPath.close()

                    drawPath(
                        path = flagPath,
                        color = ink,
                        style = Stroke(width = 2.6.dp.toPx(), join = StrokeJoin.Round),
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = "MARK\nWAYPOINT",
                    textAlign = TextAlign.Center,
                    lineHeight = 14.sp,
                    style = TextStyle(
                        color = Color(0xFF471603),
                        fontFamily = FontFamily.SansSerif,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 11.5.sp,
                        letterSpacing = 0.3.sp,
                    ),
                )

                Spacer(modifier = Modifier.height(5.dp))

                Box(
                    modifier = Modifier
                        .background(Color(0xFF7B2B06).copy(alpha = 0.32f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(
                        text = activeStampCode,
                        style = TextStyle(
                            color = Color(0xFF3E1202),
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 9.sp,
                        ),
                    )
                }
            }
        }
    }
}

@Composable
private fun ZoomRockerControl(
    onPressDown: () -> Unit,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    onPrevTarget: () -> Unit,
    onNextTarget: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Recessed bezel well housing split rocker
    Row(
        modifier = modifier
            .background(Color(0xFF101211), RoundedCornerShape(10.dp))
            .border(1.dp, ChassisColors.BevelHighlight.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        PolymerButtonHalf(
            label = "ZOOM -",
            roundedStart = true,
            onPressDown = onPressDown,
            onTap = onZoomOut,
            onLongPress = onPrevTarget,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
        PolymerButtonHalf(
            label = "ZOOM +",
            roundedStart = false,
            onPressDown = onPressDown,
            onTap = onZoomIn,
            onLongPress = onNextTarget,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        )
    }
}

@Composable
private fun PolymerButtonHalf(
    label: String,
    roundedStart: Boolean,
    onPressDown: () -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val pressOffset by animateDpAsState(if (pressed) 1.5.dp else 0.dp, tween(25), label = "zoomPress")
    val shape = if (roundedStart) {
        RoundedCornerShape(topStart = 7.dp, bottomStart = 7.dp, topEnd = 2.dp, bottomEnd = 2.dp)
    } else {
        RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 7.dp, bottomEnd = 7.dp)
    }

    Box(
        modifier = modifier
            .offset(y = pressOffset)
            .clip(shape)
            .background(
                Brush.verticalGradient(
                    if (pressed) {
                        listOf(Color(0xFF1C1F1E), Color(0xFF161817))
                    } else {
                        listOf(Color(0xFF333835), Color(0xFF222524), Color(0xFF191C1B))
                    },
                ),
            )
            .border(
                width = 0.8.dp,
                brush = Brush.verticalGradient(
                    listOf(Color(0xFF4B514E), ChassisColors.DropShadow),
                ),
                shape = shape,
            )
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        onPressDown()
                        try {
                            awaitRelease()
                        } finally {
                            pressed = false
                        }
                    },
                    onTap = { onTap() },
                    onLongPress = { onLongPress() },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            maxLines = 1,
            style = TextStyle(
                color = ChassisColors.LabelLight,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.5.sp,
                letterSpacing = 0.3.sp,
            ),
        )
    }
}

@Composable
private fun ViewModeHardwareKey(
    viewMode: ViewMode,
    profile: ActivityProfile,
    onPressDown: () -> Unit,
    onTap: () -> Unit,
    onLongPress: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val pressOffset by animateDpAsState(if (pressed) 1.5.dp else 0.dp, tween(25), label = "viewPress")

    Box(
        modifier = modifier
            .background(Color(0xFF101211), RoundedCornerShape(10.dp))
            .border(1.dp, ChassisColors.BevelHighlight.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(3.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .offset(y = pressOffset)
                .clip(RoundedCornerShape(7.dp))
                .background(
                    Brush.verticalGradient(
                        if (pressed) {
                            listOf(Color(0xFF1B1E1D), Color(0xFF151716))
                        } else {
                            listOf(Color(0xFF323734), Color(0xFF212423), Color(0xFF181B1A))
                        },
                    ),
                )
                .border(
                    width = 0.8.dp,
                    brush = Brush.verticalGradient(listOf(Color(0xFF4B514E), ChassisColors.DropShadow)),
                    shape = RoundedCornerShape(7.dp),
                )
                .pointerInput(Unit) {
                    detectTapGestures(
                        onPress = {
                            pressed = true
                            onPressDown()
                            try {
                                awaitRelease()
                            } finally {
                                pressed = false
                            }
                        },
                        onTap = { onTap() },
                        onLongPress = { onLongPress() },
                    )
                }
                .padding(horizontal = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = "VIEW MODE",
                        style = TextStyle(
                            color = ChassisColors.LabelLight,
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 11.5.sp,
                            letterSpacing = 0.4.sp,
                        ),
                    )
                    Text(
                        text = profile.name,
                        modifier = Modifier
                            .background(Color(0xFF121514), RoundedCornerShape(3.dp))
                            .padding(horizontal = 4.dp, vertical = 0.5.dp),
                        style = TextStyle(
                            color = ChassisColors.RecordLedGreen,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 8.sp,
                        ),
                    )
                }

                Spacer(modifier = Modifier.height(2.dp))

                val modesLine = buildAnnotatedString {
                    ViewMode.entries.forEachIndexed { idx, m ->
                        if (idx > 0) {
                            withStyle(SpanStyle(color = ChassisColors.LabelMuted)) { append(" • ") }
                        }
                        if (m == viewMode) {
                            withStyle(
                                SpanStyle(
                                    color = ChassisColors.LabelLight,
                                    fontWeight = FontWeight.ExtraBold,
                                ),
                            ) {
                                append(m.label)
                            }
                        } else {
                            withStyle(SpanStyle(color = ChassisColors.LabelMuted.copy(alpha = 0.65f))) {
                                append(m.label)
                            }
                        }
                    }
                }
                Text(
                    text = modesLine,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 8.5.sp,
                        letterSpacing = 0.3.sp,
                    ),
                )
            }
        }
    }
}

@Composable
private fun RecTrackBistableSwitch(
    isRecording: Boolean,
    onToggle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumbProgress by animateFloatAsState(
        targetValue = if (isRecording) 1f else 0f,
        animationSpec = tween(140),
        label = "recLatch",
    )
    val ledColor by animateColorAsState(
        targetValue = if (isRecording) ChassisColors.RecordLedGreen else Color(0xFF19352A),
        animationSpec = tween(160),
        label = "recLed",
    )
    var dragAccumulated by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = modifier
            .background(Color(0xFF121413), RoundedCornerShape(22.dp))
            .border(1.dp, ChassisColors.BevelHighlight.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
            .pointerInput(isRecording) {
                detectTapGestures(onTap = { onToggle(!isRecording) })
            }
            .pointerInput(isRecording) {
                detectHorizontalDragGestures(
                    onDragStart = { dragAccumulated = 0f },
                    onHorizontalDrag = { _, dragAmount ->
                        dragAccumulated += dragAmount
                    },
                    onDragEnd = {
                        if (!isRecording && dragAccumulated > 18f) {
                            onToggle(true)
                        } else if (isRecording && dragAccumulated < -18f) {
                            onToggle(false)
                        }
                    },
                )
            }
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Physical sliding toggle slot + thumb
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .height(22.dp)
                    .background(Color(0xFF0B0C0C), RoundedCornerShape(11.dp))
                    .border(1.dp, Color(0xFF282C2A), RoundedCornerShape(11.dp))
                    .padding(2.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .graphicsLayer {
                            translationX = thumbProgress * 22.dp.toPx()
                        }
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color(0xFF565C58), Color(0xFF2E3230), Color(0xFF1E2120)),
                            ),
                        )
                        .border(0.8.dp, Color(0xFF6B726E), CircleShape),
                )
            }

            Text(
                text = "REC TRACK",
                maxLines = 1,
                style = TextStyle(
                    color = ChassisColors.LabelLight,
                    fontFamily = FontFamily.SansSerif,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.5.sp,
                    letterSpacing = 0.4.sp,
                ),
            )

            // Recessed LED indicator with radial emerald bloom when active
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .drawBehind {
                        if (isRecording) {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        ChassisColors.RecordLedGreen.copy(alpha = 0.7f),
                                        Color.Transparent,
                                    ),
                                ),
                                radius = size.maxDimension * 0.9f,
                            )
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .background(ledColor, CircleShape)
                        .border(1.dp, Color(0xFF0A0B0B), CircleShape),
                )
            }
        }
    }
}

@Composable
private fun RangeScaleKnurledWheel(
    selectedScale: RangeScale,
    onWheelStep: (zoomIn: Boolean) -> Unit,
    onSelectScale: (RangeScale) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val notchStepPx = with(density) { 28.dp.toPx() }
    var dragRemainderPx by remember { mutableFloatStateOf(0f) }
    var visualScrollPx by remember { mutableFloatStateOf(0f) }

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = "RANGE SCALE",
            maxLines = 1,
            style = TextStyle(
                color = ChassisColors.LabelLight,
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.SemiBold,
                fontSize = 9.5.sp,
                letterSpacing = 0.3.sp,
            ),
        )

        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Left scale tick marks
            Column(
                modifier = Modifier
                    .weight(0.52f)
                    .fillMaxHeight()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
            ) {
                RangeScale.entries.forEach { scale ->
                    val isSelected = scale == selectedScale
                    Row(
                        modifier = Modifier.pointerInput(scale) {
                            detectTapGestures(onTap = { onSelectScale(scale) })
                        },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = scale.label,
                            maxLines = 1,
                            style = TextStyle(
                                color = if (isSelected) ChassisColors.LabelLight else ChassisColors.LabelMuted,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 9.5.sp,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                        Box(
                            modifier = Modifier
                                .width(if (isSelected) 7.dp else 5.dp)
                                .height(if (isSelected) 2.dp else 1.dp)
                                .background(
                                    if (isSelected) ChassisColors.ActionOrange else ChassisColors.LabelMuted,
                                ),
                        )
                    }
                }
            }

            // Right recessed knurled rotary drum
            Box(
                modifier = Modifier
                    .weight(0.48f)
                    .fillMaxHeight()
                    .background(Color(0xFF0A0B0B), RoundedCornerShape(10.dp))
                    .border(1.dp, ChassisColors.BevelHighlight.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                    .padding(3.dp),
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer()
                        .clip(RoundedCornerShape(7.dp))
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragStart = { dragRemainderPx = 0f },
                                onVerticalDrag = { _, dragAmount ->
                                    dragRemainderPx += dragAmount
                                    visualScrollPx += dragAmount
                                    while (dragRemainderPx >= notchStepPx) {
                                        dragRemainderPx -= notchStepPx
                                        // Dragging wheel down steps toward larger range (zoom out)
                                        onWheelStep(false)
                                    }
                                    while (dragRemainderPx <= -notchStepPx) {
                                        dragRemainderPx += notchStepPx
                                        // Dragging wheel up steps toward closer range (zoom in)
                                        onWheelStep(true)
                                    }
                                },
                            )
                        },
                ) {
                    // Cylindrical wheel lighting gradient
                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color(0xFF121413),
                                Color(0xFF282C2A),
                                Color(0xFF424845),
                                Color(0xFF262A28),
                                Color(0xFF101211),
                            ),
                        ),
                        cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx()),
                    )

                    // Side cylindrical bevel shadow
                    drawLine(
                        color = Color(0xFF070808),
                        start = Offset(1.dp.toPx(), 0f),
                        end = Offset(1.dp.toPx(), size.height),
                        strokeWidth = 2.dp.toPx(),
                    )
                    drawLine(
                        color = Color(0xFF070808),
                        start = Offset(size.width - 1.dp.toPx(), 0f),
                        end = Offset(size.width - 1.dp.toPx(), size.height),
                        strokeWidth = 2.dp.toPx(),
                    )

                    // Scrolling horizontal knurled grooves
                    val ribSpacing = 7.dp.toPx()
                    val phase = ((visualScrollPx % ribSpacing) + ribSpacing) % ribSpacing
                    var y = phase
                    while (y < size.height) {
                        val edgeFactor = 1f - kotlin.math.abs((y / size.height) - 0.5f) * 1.4f
                        val alpha = edgeFactor.coerceIn(0.25f, 0.9f)
                        drawLine(
                            color = Color(0xFF0B0C0C).copy(alpha = alpha),
                            start = Offset(3.dp.toPx(), y),
                            end = Offset(size.width - 3.dp.toPx(), y),
                            strokeWidth = 2.2.dp.toPx(),
                        )
                        drawLine(
                            color = Color(0xFF565D5A).copy(alpha = alpha * 0.65f),
                            start = Offset(3.dp.toPx(), y + 2.dp.toPx()),
                            end = Offset(size.width - 3.dp.toPx(), y + 2.dp.toPx()),
                            strokeWidth = 1.dp.toPx(),
                        )
                        y += ribSpacing
                    }
                }
            }
        }
    }
}

@Composable
private fun ChassisFooterBar(
    deckState: DeckUiState,
    simSpeedMultiplier: Int,
    onLongPress: () -> Unit,
) {
    val simSuffix = if (simSpeedMultiplier > 0) " • SIM ${simSpeedMultiplier}x" else ""
    val compassLabel = when {
        deckState.compassNeedsCalibration -> "CAL NEEDED"
        deckState.compassSource == CompassSource.GPS_COG &&
            !deckState.isMovingForCog &&
            simSpeedMultiplier == 0 -> "GPS-COG (WALK)"
        else -> deckState.compassSource.footerLabel
    }
    val footerText = "BACKLIGHT: ${deckState.backlightMode.footerLabel} • COMPASS: $compassLabel • WAYPOINTS: ${deckState.waypointCount}/100$simSuffix"

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pointerInput(Unit) {
                detectTapGestures(onLongPress = { onLongPress() })
            }
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = footerText,
            maxLines = 1,
            softWrap = false,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = ChassisColors.LabelLight.copy(alpha = 0.85f),
                fontFamily = FontFamily.SansSerif,
                fontWeight = FontWeight.Medium,
                fontSize = 8.5.sp,
                letterSpacing = 0.2.sp,
            ),
        )
    }
}
