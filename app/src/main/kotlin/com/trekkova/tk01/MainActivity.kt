package com.trekkova.tk01

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.GeoFix
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.core.model.RangeScale
import com.trekkova.tk01.core.reducer.InstrumentAction
import com.trekkova.tk01.core.reducer.InstrumentReducer
import com.trekkova.tk01.platform.debug.SimulatedRoutePlayer
import com.trekkova.tk01.platform.feedback.TactileFeedbackEngine
import com.trekkova.tk01.ui.canvas.LcdInstrumentScreen
import com.trekkova.tk01.ui.theme.ChassisColors
import com.trekkova.tk01.ui.theme.rememberAnimatedInstrumentPalette
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private lateinit var feedbackEngine: TactileFeedbackEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.rgb(0x1C, 0x1E, 0x1D)),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.rgb(0x1C, 0x1E, 0x1D)),
        )
        super.onCreate(savedInstanceState)
        feedbackEngine = TactileFeedbackEngine(this)

        setContent {
            val view = LocalView.current
            val reducer = remember { seedPreviewReducer() }
            val simulator = remember { SimulatedRoutePlayer().apply { speedMultiplier = 3 } }
            var uiState by remember { mutableStateOf(reducer.state) }
            var simRunning by remember { mutableStateOf(false) }

            LaunchedEffect(simRunning) {
                if (!simRunning) return@LaunchedEffect
                reducer.dispatch(InstrumentAction.ToggleRecording(true))
                simulator.streamRoute().collect { tick ->
                    reducer.dispatch(InstrumentAction.GnssFixReceived(tick.fix))
                    val res = reducer.dispatch(
                        InstrumentAction.HeadingSampleReceived(tick.headingDeg, CompassSource.MAGNETOMETER),
                    )
                    uiState = res.state
                }
            }

            LaunchedEffect(Unit) {
                while (true) {
                    delay(1_000L)
                    if (simRunning) {
                        uiState = reducer.dispatch(InstrumentAction.TickClock(System.currentTimeMillis())).state
                    }
                }
            }

            val palette = rememberAnimatedInstrumentPalette(uiState.backlightMode)

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ChassisColors.PolymerBody)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                LcdInstrumentScreen(
                    state = uiState,
                    palette = palette,
                    onCycleBacklight = {
                        feedbackEngine.onBacklightTap(view)
                        uiState = reducer.dispatch(InstrumentAction.CycleBacklight).state
                    },
                    modifier = Modifier.weight(0.65f),
                )

                Spacer(modifier = Modifier.height(10.dp))

                // M3 temporary lower deck placeholder (full machined deck arrives in Milestone 4)
                M3PreviewDeck(
                    state = uiState,
                    simRunning = simRunning,
                    onToggleSim = {
                        feedbackEngine.onRecordLatch()
                        simRunning = !simRunning
                    },
                    onCycleViewMode = {
                        feedbackEngine.onControlClick(view)
                        uiState = reducer.dispatch(InstrumentAction.CycleViewMode).state
                    },
                    onZoomStep = { zoomIn ->
                        feedbackEngine.onControlClick(view)
                        uiState = reducer.dispatch(
                            if (zoomIn) InstrumentAction.ZoomIn else InstrumentAction.ZoomOut,
                        ).state
                    },
                    onDropMark = {
                        feedbackEngine.onMarkWaypoint(view)
                        uiState = reducer.dispatch(InstrumentAction.MarkWaypointTap(System.currentTimeMillis())).state
                    },
                    modifier = Modifier.weight(0.35f),
                )
            }
        }
    }

    override fun onDestroy() {
        feedbackEngine.release()
        super.onDestroy()
    }

    private fun seedPreviewReducer(): InstrumentReducer {
        val reducer = InstrumentReducer()
        reducer.dispatch(InstrumentAction.SetRangeScale(RangeScale.M500))
        reducer.dispatch(InstrumentAction.ToggleRecording(true))
        val samples = SimulatedRoutePlayer().buildRoutePoints().take(85)
        val baseTime = System.currentTimeMillis() - samples.size * 1_000L
        samples.forEachIndexed { idx, pt ->
            reducer.dispatch(
                InstrumentAction.GnssFixReceived(
                    GeoFix(
                        latitude = pt.lat,
                        longitude = pt.lon,
                        altitudeMeters = pt.alt,
                        accuracyMeters = pt.accuracy,
                        speedMps = pt.speedMps,
                        bearingDeg = 135f,
                        timestampEpochMs = baseTime + idx * 1_000L,
                        satellitesUsed = 14,
                        hasBarometerAltitude = true,
                    ),
                ),
            )
            if (idx == 12) {
                reducer.dispatch(InstrumentAction.MarkWaypointLongPress) // SPOT -> SNAG
                reducer.dispatch(InstrumentAction.MarkWaypointLongPress) // SNAG -> LAUNCH
                reducer.dispatch(InstrumentAction.MarkWaypointLongPress) // LAUNCH -> BIKE
                reducer.dispatch(InstrumentAction.MarkWaypointTap(baseTime + idx * 1_000L))
            }
            if (idx == 55) {
                reducer.dispatch(InstrumentAction.MarkWaypointLongPress) // BIKE -> SPOT
                reducer.dispatch(InstrumentAction.MarkWaypointTap(baseTime + idx * 1_000L))
            }
        }
        reducer.dispatch(InstrumentAction.HeadingSampleReceived(135.0, CompassSource.MAGNETOMETER))
        return reducer
    }
}

@Composable
private fun M3PreviewDeck(
    state: InstrumentUiState,
    simRunning: Boolean,
    onToggleSim: () -> Unit,
    onCycleViewMode: () -> Unit,
    onZoomStep: (Boolean) -> Unit,
    onDropMark: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(ChassisColors.PolymerRecessed, RoundedCornerShape(12.dp))
            .border(1.dp, ChassisColors.BevelHighlight, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "M3 LCD PREVIEW • TAP GLASS FOR BACKLIGHT • M4 BUILDS FULL DECK",
            color = ChassisColors.LabelMuted,
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PreviewChip("MARK ${state.activeStampType.code}", ChassisColors.ActionOrange, onDropMark, Modifier.weight(1f))
            PreviewChip("VIEW: ${state.viewMode.label}", ChassisColors.BevelHighlight, onCycleViewMode, Modifier.weight(1f))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PreviewChip("ZOOM -", ChassisColors.BevelHighlight, { onZoomStep(false) }, Modifier.weight(1f))
            PreviewChip("ZOOM +", ChassisColors.BevelHighlight, { onZoomStep(true) }, Modifier.weight(1f))
            PreviewChip(
                if (simRunning) "SIM: LIVE 3x" else "SIM: PAUSED",
                if (simRunning) ChassisColors.RecordLedGreen.copy(alpha = 0.35f) else ChassisColors.BevelHighlight,
                onToggleSim,
                Modifier.weight(1.2f),
            )
        }

        Text(
            text = "BACKLIGHT: ${state.backlightMode.footerLabel} • COMPASS: ${state.compassSource.footerLabel} • WAYPOINTS: ${state.waypoints.size}/100",
            color = ChassisColors.LabelLight,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium,
            fontSize = 10.sp,
        )
    }
}

@Composable
private fun PreviewChip(
    label: String,
    bg: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .background(bg, RoundedCornerShape(8.dp))
            .border(1.dp, ChassisColors.DropShadow, RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = ChassisColors.LabelLight,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 11.sp,
        )
    }
}
