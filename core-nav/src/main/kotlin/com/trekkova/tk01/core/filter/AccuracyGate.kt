package com.trekkova.tk01.core.filter

import com.trekkova.tk01.core.model.ActivityProfile
import com.trekkova.tk01.core.model.GeoFix

/** Rejects multipath / poor-geometry GNSS fixes exceeding the active profile accuracy threshold. */
object AccuracyGate {
    fun accepts(fix: GeoFix, profile: ActivityProfile): Boolean {
        return fix.accuracyMeters > 0f && fix.accuracyMeters <= profile.maxAccuracyMeters
    }
}
