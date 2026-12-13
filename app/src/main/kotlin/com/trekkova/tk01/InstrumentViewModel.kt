package com.trekkova.tk01

import android.app.Application
import android.view.View
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.BacklightMode
import com.trekkova.tk01.core.model.CompassSource
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.core.model.RangeScale
import com.trekkova.tk01.core.model.StampType
import com.trekkova.tk01.core.model.ViewMode
import com.trekkova.tk01.platform.TrekkovaNavigationEngine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@Immutable
data class DeckUiState(
    val activeStampType: StampType = StampType.SPOT,
    val viewMode: ViewMode = ViewMode.TRAIL,
    val profile: ActivityProfile = ActivityProfile.FISH,
    val isRecording: Boolean = false,
    val rangeScale: RangeScale = RangeScale.M250,
    val backlightMode: BacklightMode = BacklightMode.TRANSFLECTIVE_DAY,
    val compassSource: CompassSource = CompassSource.MAGNETOMETER,
    val compassNeedsCalibration: Boolean = false,
    val isMovingForCog: Boolean = false,
    val waypointCount: Int = 0,
)

private fun InstrumentUiState.toDeckUiState(): DeckUiState = DeckUiState(
    activeStampType = activeStampType,
    viewMode = viewMode,
    profile = profile,
    isRecording = isRecording,
    rangeScale = rangeScale,
    backlightMode = backlightMode,
    compassSource = compassSource,
    compassNeedsCalibration = compassNeedsCalibration,
    isMovingForCog = (currentFix?.speedMps ?: 0f) >= ActivityProfile.GPS_COG_MIN_SPEED_MPS,
    waypointCount = waypoints.size,
)

/** Thin lifecycle adapter isolating high-frequency LCD updates from lower-deck controls. */
class InstrumentViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val engine = TrekkovaNavigationEngine.getInstance(application)

    val uiState: StateFlow<InstrumentUiState> = engine.uiState
    val simSpeedMultiplier: StateFlow<Int> = engine.simSpeedMultiplier

    val deckState: StateFlow<DeckUiState> = engine.uiState
        .map { it.toDeckUiState() }
        .distinctUntilChanged()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.Eagerly,
            initialValue = engine.uiState.value.toDeckUiState(),
        )

    fun onLocationPermissionsResult(granted: Boolean) = engine.onLocationPermissionsResult(granted)

    fun onPressDown(view: View) = engine.onPressDown(view)

    fun onBacklightTap(view: View) = engine.onBacklightTap(view)

    fun onMarkTap(view: View) = engine.onMarkTap(view)

    fun onMarkLongPress() = engine.onMarkLongPress()

    fun onZoomStep(zoomIn: Boolean, view: View) = engine.onZoomStep(zoomIn, view)

    fun onCycleTarget(forward: Boolean) = engine.onCycleTarget(forward)

    fun onViewModeTap(view: View) = engine.onViewModeTap(view)

    fun onViewModeLongPress() = engine.onViewModeLongPress()

    fun onToggleRecording(recording: Boolean) = engine.onToggleRecording(recording)

    fun onRangeWheelStep(zoomIn: Boolean) = engine.onRangeWheelStep(zoomIn)

    fun onSelectRangeScale(scale: RangeScale) = engine.onSelectRangeScale(scale)

    fun onCycleSimulatorMode() = engine.onCycleSimulatorMode()
}
