---
name: tk01-android-platform
description: >-
  Use this skill when implementing or modifying `:platform-android` for TREKKOVA TK-01:
  Room SQLite WAL persistence, GNSS LocationManager adapter, Orientation/Barometer sensors,
  TrackingForegroundService, TactileFeedbackEngine, SimulatedRoutePlayer, and AndroidManifest permissions.
---

# TREKKOVA TK-01 `:platform-android` Adapters & Persistence

## 1. Module Layout

```text
platform-android/
├── location/
│   ├── GnssLocationAdapter.kt        # Direct LocationManager.GPS_PROVIDER + GnssStatus.Callback
│   └── TrackingForegroundService.kt  # foregroundServiceType="location" pocket recorder
├── sensor/
│   ├── OrientationSensorAdapter.kt   # TYPE_ROTATION_VECTOR + GPS-COG fallback (>= 1.0 m/s)
│   └── BarometerAdapter.kt           # Optional TYPE_PRESSURE relative altitude fusion
├── storage/
│   ├── TrekkovaDatabase.kt           # Room DB with JournalMode.WRITE_AHEAD_LOGGING
│   ├── Entities.kt                   # TrackSessionEntity, BreadcrumbEntity, WaypointEntity
│   └── NavigationDao.kt
├── feedback/
│   └── TactileFeedbackEngine.kt      # VibrationEffect.Composition + SoundPool micro-clicks
└── debug/
    └── SimulatedRoutePlayer.kt       # Replays mock bike-to-riverbank walk at 1x / 5x speed
```

## 2. Strict Permission & Network Rules

Required in `AndroidManifest.xml`:
- `android.permission.ACCESS_FINE_LOCATION` & `ACCESS_COARSE_LOCATION`
- `android.permission.FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_LOCATION`
- `android.permission.POST_NOTIFICATIONS`
- `android.permission.VIBRATE`
- `<service android:name=".location.TrackingForegroundService" android:foregroundServiceType="location" android:exported="false" />`

**STRICT PROHIBITION**: Do NOT add `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_CONTACTS`, `ACCESS_BACKGROUND_LOCATION`, or Google Play Services Location.

## 3. Room SQLite WAL Persistence

- Configure `Room.databaseBuilder(...).setJournalMode(RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING)`.
- Exact schema entities from Spec Section 8:
  - `TrackSessionEntity` (`track_sessions`): `id`, `profileName`, `startedAtEpochMs`, `endedAtEpochMs`, `totalDistanceMeters`, `totalAscentMeters`, `totalDescentMeters`, `isActive`.
  - `BreadcrumbEntity` (`breadcrumbs`, indexed on `sessionId`): `id`, `sessionId`, `latitude`, `longitude`, `altitudeMeters`, `accuracyMeters`, `speedMps`, `timestampEpochMs`.
  - `WaypointEntity` (`waypoints`): `id`, `sessionId`, `label` (e.g., `"BIKE"`, `"SPOT 01"`, `"CAMP"`), `stampType` (`BIKE`, `SPOT`, `SNAG`, `LAUNCH`, `PIN`, `CAMP`, plus profile stamps `WATER`, `STOP`, `VIEW`), `latitude`, `longitude`, `altitudeMeters`, `isHomeAnchor`, `createdAtEpochMs`.
- Every waypoint mark must commit immediately to disk so it survives battery loss or process death.

## 4. Sensor & Location Adapters

- **`GnssLocationAdapter`**:
  - Uses `LocationManager.GPS_PROVIDER` with adaptive polling interval from active `ActivityProfile` (`movingPoll` vs `idlePoll` when `speed < 0.3 m/s`).
  - Registers `GnssStatus.Callback` to expose active used-in-fix satellite count for the status bar (`3D FIX (14 SATS)`).
  - Tracks elapsed time since last valid fix so UI raises `LAST FIX: XXs AGO` when stalled `> 5s`.
- **`OrientationSensorAdapter`**:
  - Uses `Sensor.TYPE_ROTATION_VECTOR` -> `SensorManager.getRotationMatrixFromVector` + `getOrientation`.
  - **Hardware Fallback Rule**: If `TYPE_ROTATION_VECTOR` / `TYPE_MAGNETIC_FIELD` is absent, automatically switch heading source to `location.bearing` whenever `location.speed >= 1.0f m/s` and flag `compassSource = GPS_COG` so the footer displays `COMPASS: GPS-COG`.
- **`TactileFeedbackEngine`**:
  - Guard `VibrationEffect.Composition` (`PRIMITIVE_THUD`, `PRIMITIVE_TICK`) with API level checks (`API 30/31+` vs `minSdk 26`) and `vibrator.areAllPrimitivesSupported(...)`, falling back cleanly to `VibrationEffect.createOneShot` + View `HapticFeedbackConstants` (`CLOCK_TICK`, `CONTEXT_CLICK`, `LONG_PRESS`).
  - Pair with low-latency `SoundPool` short mechanical click/clack/ratchet audio cues (bundle offline raw PCM/WAV assets, zero network).
- **`SimulatedRoutePlayer`**:
  - Deterministic mock GPS + heading + altitude route (bike-to-riverbank walk and return) supporting `1x` and `5x` playback speed for desk/emulator QA.
