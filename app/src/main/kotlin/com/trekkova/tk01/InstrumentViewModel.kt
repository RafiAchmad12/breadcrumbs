package com.trekkova.tk01

import android.app.Application
import android.view.View
import androidx.lifecycle.AndroidViewModel
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.core.model.RangeScale
import com.trekkova.tk01.platform.TrekkovaNavigationEngine
import kotlinx.coroutines.flow.StateFlow

/** Thin lifecycle adapter delegating all instrument state and hardware streams to [TrekkovaNavigationEngine]. */
class InstrumentViewModel(
    application: Application,
) : AndroidViewModel(application) {
    private val engine = TrekkovaNavigationEngine.getInstance(application)

    val uiState: StateFlow<InstrumentUiState> = engine.uiState
    val simSpeedMultiplier: StateFlow<Int> = engine.simSpeedMultiplier

    fun onLocationPermissionsResult(granted: Boolean) = engine.onLocationPermissionsResult(granted)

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
