package com.trekkova.tk01.ui.canvas

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.trekkova.tk01.core.math.NavigationMath
import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.InstrumentUiState
import com.trekkova.tk01.ui.theme.InstrumentPalette

/**
 * Monochrome trip & waypoint inventory display (`ViewMode.TRIP`) operated strictly via lower-deck
 * hardware controls.
 */
@Composable
fun TripStatsPanel(
    state: InstrumentUiState,
    palette: InstrumentPalette,
    modifier: Modifier = Modifier,
) {
    val fix = state.currentFix
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, palette.primaryInk, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "PROFILE: ${state.profile.name} • STAMP: ${state.activeStampType.code}",
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
            )
            Text(
                text = "PTS: ${state.trailCount}",
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
            )
        }

        if (state.profile == ActivityProfile.HIKE) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = if (state.reverseBacktrackActive) {
                    "BACKTRACK: REVERSE TRAIL ACTIVE"
                } else {
                    "HIKE MODE • BACKTRACK READY"
                },
                color = palette.primaryInk,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.sp,
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "SAVED WAYPOINTS (LONG-PRESS ZOOM +/- TO TARGET):",
            color = palette.primaryInk.copy(alpha = 0.85f),
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = 10.sp,
        )
        Spacer(modifier = Modifier.height(4.dp))

        if (state.waypoints.isEmpty()) {
            Text(
                text = "NONE MARKED — PRESS ORANGE MARK KEY",
                color = palette.primaryInk.copy(alpha = 0.75f),
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(state.waypoints, key = { it.id }) { wp ->
                    val isTarget = wp.id == state.activeTargetId
                    val dist = if (fix != null) {
                        NavigationMath.distanceMeters(fix.latitude, fix.longitude, wp.latitude, wp.longitude)
                    } else {
                        null
                    }
                    val brg = if (fix != null) {
                        NavigationMath.forwardBearingDeg(fix.latitude, fix.longitude, wp.latitude, wp.longitude)
                    } else {
                        null
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(
                                width = if (isTarget) 1.6.dp else 1.dp,
                                color = if (isTarget) palette.primaryInk else palette.secondaryGrid,
                                shape = RoundedCornerShape(5.dp),
                            )
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = buildString {
                                append(if (isTarget) "▶ " else "  ")
                                append(wp.label)
                                if (wp.isHomeAnchor) append(" [HOME]")
                            },
                            color = palette.primaryInk,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = if (isTarget) FontWeight.Bold else FontWeight.Medium,
                            fontSize = 11.sp,
                        )
                        Text(
                            text = "${Formatters.formatDistance(dist)} • ${Formatters.formatBearing(brg)}",
                            color = palette.primaryInk,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
}
