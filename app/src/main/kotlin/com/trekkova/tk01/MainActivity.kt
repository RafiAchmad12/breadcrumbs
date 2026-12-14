package com.trekkova.tk01

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.trekkova.tk01.ui.canvas.LcdInstrumentScreen
import com.trekkova.tk01.ui.controls.TactileControlDeck
import com.trekkova.tk01.ui.theme.ChassisColors
import com.trekkova.tk01.ui.theme.rememberAnimatedInstrumentPaletteState

class MainActivity : ComponentActivity() {
    private val viewModel: InstrumentViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.rgb(0x1C, 0x1E, 0x1D)),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.rgb(0x1C, 0x1E, 0x1D)),
        )
        super.onCreate(savedInstanceState)

        setContent {
            val context = LocalContext.current
            val view = LocalView.current

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions(),
            ) { results ->
                val locationGranted =
                    results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                        results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
                viewModel.onLocationPermissionsResult(locationGranted)
            }

            LaunchedEffect(Unit) {
                val missing = buildList {
                    val fine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                    val coarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (fine != PackageManager.PERMISSION_GRANTED && coarse != PackageManager.PERMISSION_GRANTED) {
                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val notif = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
                        if (notif != PackageManager.PERMISSION_GRANTED) {
                            add(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                }
                if (missing.isNotEmpty()) {
                    permissionLauncher.launch(missing.toTypedArray())
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ChassisColors.PolymerBody)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                // Top 65%: Isolated LCD scope (only this pane updates on GNSS/compass ticks)
                LcdViewportHost(
                    viewModel = viewModel,
                    onCycleBacklight = { viewModel.onBacklightTap(view) },
                    modifier = Modifier.weight(0.65f),
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Bottom 35%: Isolated tactile deck scope (never recomposes on GNSS/clock ticks)
                TactileDeckHost(
                    viewModel = viewModel,
                    modifier = Modifier.weight(0.35f),
                )
            }
        }
    }
}

@Composable
private fun LcdViewportHost(
    viewModel: InstrumentViewModel,
    onCycleBacklight: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiStateHolder = viewModel.uiState.collectAsState()
    val deckState by viewModel.deckState.collectAsState()
    val paletteHolder = rememberAnimatedInstrumentPaletteState(deckState.backlightMode)
    LcdInstrumentScreen(
        stateHolder = uiStateHolder,
        viewMode = deckState.viewMode,
        backlightMode = deckState.backlightMode,
        paletteHolder = paletteHolder,
        onCycleBacklight = onCycleBacklight,
        modifier = modifier,
    )
}

@Composable
private fun TactileDeckHost(
    viewModel: InstrumentViewModel,
    modifier: Modifier = Modifier,
) {
    val view = LocalView.current
    val deckState by viewModel.deckState.collectAsState()
    val simSpeed by viewModel.simSpeedMultiplier.collectAsState()
    TactileControlDeck(
        deckState = deckState,
        simSpeedMultiplier = simSpeed,
        onPressDown = { viewModel.onPressDown(view) },
        onMarkTap = { viewModel.onMarkTap(view) },
        onMarkLongPress = { viewModel.onMarkLongPress() },
        onZoomStep = { zoomIn -> viewModel.onZoomStep(zoomIn, view) },
        onCycleTarget = { forward -> viewModel.onCycleTarget(forward) },
        onViewModeTap = { viewModel.onViewModeTap(view) },
        onViewModeLongPress = { viewModel.onViewModeLongPress() },
        onToggleRecording = { recording -> viewModel.onToggleRecording(recording) },
        onRangeWheelStep = { zoomIn -> viewModel.onRangeWheelStep(zoomIn) },
        onSelectRangeScale = { scale -> viewModel.onSelectRangeScale(scale) },
        onFooterLongPress = { viewModel.onCycleSimulatorMode() },
        modifier = modifier,
    )
}
