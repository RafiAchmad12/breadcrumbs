---
name: tk01-core-nav-math
description: >-
  Use this skill when implementing, modifying, or testing the pure Kotlin JVM `:core-nav` module
  for TREKKOVA TK-01, including NavigationMath, CircularSmoother, ElevationTracker, AccuracyGate,
  StationaryFilter, ActivityProfile, HardwareModels, InstrumentUiState, and InstrumentReducer.
---

# TREKKOVA TK-01 `:core-nav` Math, Filters & State Machine

`:core-nav` MUST be a pure Kotlin JVM library module with **ZERO `android.*` imports**.

## 1. Module Layout

```text
core-nav/
├── math/
│   ├── NavigationMath.kt       # Haversine/WGS84 distance, forward azimuth, planar (dx,dy)
│   ├── CircularSmoother.kt     # sin/cos EMA compass filter
│   └── ElevationTracker.kt     # 3.5m/1.5m hysteresis deadband & 60-point sparkline buffer
├── filter/
│   ├── AccuracyGate.kt         # Rejects fixes > profile.maxAccuracyMeters
│   └── StationaryFilter.kt     # Prevents GPS bird's-nest dot clouds
├── model/
│   ├── InstrumentUiState.kt    # Immutable snapshot + pre-allocated trail coordinates
│   ├── ActivityProfile.kt      # FISH, HIKE, RIDE tuning constants
│   └── HardwareModels.kt       # Waypoint, StampType, RangeScale, BacklightMode, ViewMode
└── reducer/
    └── InstrumentReducer.kt    # Pure deterministic state transitions
```

## 2. Exact Mathematical Specifications

### 2.1 Distance & Forward Bearing (`NavigationMath.kt`)
Between user position `(phi1, lambda1)` and target `(phi2, lambda2)` in radians (`DeltaLambda = lambda2 - lambda1`):
- Compute surface distance in meters (Haversine or pure-Kotlin Vincenty WGS84).
- Forward azimuth:
  `theta = atan2(sin(DeltaLambda) * cos(phi2), cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(DeltaLambda))`
  `bearingDeg = (toDegrees(theta) + 360.0) % 360.0`
- Relative arrow rotation (0° = straight up 12 o'clock):
  `relativeArrowDeg = (targetBearingDeg - smoothedHeadingDeg + 360.0) % 360.0`

### 2.2 Local Planar Radar Projection (`dx, dy`)
Relative to user position `(latU, lonU)`:
- `northMeters = (latP - latU) * 111_132.0`
- `eastMeters = (lonP - lonU) * 111_320.0 * cos(toRadians(latU))`
- `scalePxPerMeter = radarRadiusPx / rangeScaleMeters.toFloat()`
- Unrotated screen offsets (Canvas `+Y` points down):
  `rawX = eastMeters * scalePxPerMeter`
  `rawY = -northMeters * scalePxPerMeter`
- Rotate `(rawX, rawY)` around center `(cx, cy)` by `-smoothedHeadingDeg` (radians) for **Heading-Up** orientation.

### 2.3 Oil-Damped Compass Smoothing (`CircularSmoother.kt`)
NEVER linearly average raw azimuth degrees. Maintain running unit vector `(sinAcc, cosAcc)` with `alpha = 0.15f`:
- `sinAcc = sinAcc + alpha * (sin(rad) - sinAcc)`
- `cosAcc = cosAcc + alpha * (cos(rad) - cosAcc)`
- `smoothedHeadingDeg = (toDegrees(atan2(sinAcc, cosAcc)) + 360.0) % 360.0`

### 2.4 Accuracy & Stationary Gates (`AccuracyGate.kt`, `StationaryFilter.kt`)
- **Accuracy Gate**: Discard incoming fix if `accuracyMeters > profile.maxAccuracyMeters`.
- **Stationary Breadcrumb Gate**: Append breadcrumb ONLY if:
  `distanceFromLastBreadcrumb >= max(profile.minStepMeters, accuracyMeters * 0.6f)`

### 2.5 Elevation Hysteresis (`ElevationTracker.kt`)
- Maintain `anchorAltitudeMeters`.
- Deadband: `3.5m` for raw GNSS altitude, `1.5m` when barometer (`Sensor.TYPE_PRESSURE`) is active.
- Accumulate `totalAscentMeters` or `totalDescentMeters` ONLY when `abs(newAltitude - anchorAltitudeMeters) >= deadbandMeters`.
- On crossing threshold: update `anchorAltitudeMeters = newAltitude` and push sample to a **60-point circular sparkline buffer**.

## 3. Activity Profiles (`ActivityProfile.kt`)

| Profile | Moving Poll | Idle Poll (`<0.3 m/s`) | Max Accuracy | Min Step | Stamp Cycle | Special Automation |
| :--- | :--- | :--- | :--- | :--- | :--- | :--- |
| `FISH` (default) | `3000 ms` | `20000 ms` | `12.0 m` | `6.0 m` | `SPOT -> SNAG -> LAUNCH -> BIKE` | Aggressive stationary drift lock |
| `HIKE` | `2000 ms` | `10000 ms` | `15.0 m` | `5.0 m` | `PIN -> CAMP -> WATER -> BIKE` | Reverse breadcrumb backtrack support |
| `RIDE` | `1000 ms` | `5000 ms` | `20.0 m` | `10.0 m` | `BIKE -> STOP -> VIEW` | Auto-drops `BIKE` anchor if speed drops `< 0.5 m/s` after `> 3.0 m/s` |

## 4. Mandatory JUnit 5 Verification Tests

Run `:core-nav:test` and verify all 4 required test groups pass:
1. Haversine/WGS84 distance & bearing accuracy against known coordinates.
2. Circular compass smoothing across `359° -> 1°` (and `1° -> 359°`) without 180° wrap snap.
3. Stationary jitter rejection: 50 noisy fixes within `4m` radius must produce `<= 1` breadcrumb.
4. Elevation hysteresis: `+-2m` altitude oscillation noise must yield `0m` ascent and `0m` descent.
