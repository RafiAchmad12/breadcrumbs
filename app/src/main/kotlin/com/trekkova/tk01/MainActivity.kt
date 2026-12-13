package com.trekkova.tk01

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trekkova.tk01.core.CoreNavModule
import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.GeoFix
import com.trekkova.tk01.core.reducer.InstrumentAction
import com.trekkova.tk01.core.reducer.InstrumentReducer

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val summary = remember {
                val reducer = InstrumentReducer()
                reducer.dispatch(
                    InstrumentAction.GnssFixReceived(
                        GeoFix(
                            latitude = -6.2000,
                            longitude = 106.8166,
                            altitudeMeters = 412.0,
                            accuracyMeters = 3.2f,
                            speedMps = 1.0f,
                            bearingDeg = 135f,
                            timestampEpochMs = 1_000L,
                            satellitesUsed = 14,
                        ),
                    ),
                )
                val marked = reducer.dispatch(InstrumentAction.MarkWaypointTap(1_500L)).state
                val bearing = NavigationMath.forwardBearingDeg(-6.2000, 106.8166, -6.2015, 106.8181)
                "CORE-NAV READY • ${marked.waypoints.firstOrNull()?.label ?: "OK"} • ${bearing.toInt()}° ${NavigationMath.cardinalLabel(bearing)}"
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFFC5CCA8))
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = "TREKKOVA // ${CoreNavModule.MODEL_CODE}",
                    color = Color(0xFF181D16),
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "M1 VERIFIED BUILD • v0.1.0-dev",
                    color = Color(0xFF181D16),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = summary,
                    color = Color(0xFF181D16),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.sp,
                )
            }
        }
    }
}
