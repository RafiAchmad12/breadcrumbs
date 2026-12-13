# TREKKOVA TK-01 — Implementation Plan & Milestones

- **Target Runtime**: Physical Android device via `adb` (`minSdk = 26`, `targetSdk = 35`)
- **Version Policy**: Local fast-iteration only (`versionCode = 1`, `versionName = "0.1.0-dev"`, no version bumps or release tags)
- **Git Policy**: Auto-commit per verified milestone/step using Conventional Commits (`feat:`, `fix:`, `docs:`, `test:`, `build:`, `chore:`)

---

## Milestone 0 — Repository, Agent Env & Multi-Module Gradle Setup
- [x] Read & analyze Master Spec v1.0 and reference UI/UX mockups
- [x] Set up `AGENTS.md`, `.agents/skills/*`, `.gitignore`, and Conventional Commit workflow
- [x] Scaffold 3-module Gradle workspace (`:core-nav`, `:platform-android`, `:app`), `libs.versions.toml`, Gradle wrapper, and `local.properties`
- [x] Verify initial Gradle sync & module compilation (`./gradlew :core-nav:test :platform-android:assembleDebug :app:assembleDebug`)

## Milestone 1 — `:core-nav` Pure Kotlin Navigation Math & State Machine
- [x] `NavigationMath.kt` (Haversine distance, forward azimuth, planar `(dx, dy)` meters, Heading-Up rotation)
- [x] `CircularSmoother.kt` (`sin/cos` circular EMA, `alpha = 0.15f`)
- [x] `AccuracyGate.kt` & `StationaryFilter.kt` (`max(minStepMeters, accuracy * 0.6f)`)
- [x] `ElevationTracker.kt` (`3.5m` GNSS / `1.5m` barometer hysteresis + 60-point sparkline buffer)
- [x] `ActivityProfile.kt` (`FISH`, `HIKE`, `RIDE`), `HardwareModels.kt`, `InstrumentUiState.kt`, `InstrumentReducer.kt`
- [x] JUnit 5 test suite (distance/bearing, `359° -> 1°` wrap, 50-fix stationary jitter gate, `±2m` elevation noise deadband)
- [x] Verify `./gradlew :core-nav:test` passes & zero `android.*` imports

## Milestone 2 — `:platform-android` Persistence, Sensors, Foreground Service & Haptics
- [ ] Room SQLite database (`TrekkovaDatabase`, `Entities`, `NavigationDao`) with `JournalMode.WRITE_AHEAD_LOGGING`
- [ ] `GnssLocationAdapter.kt` (`LocationManager.GPS_PROVIDER`, `GnssStatus.Callback`, stale-fix elapsed timer)
- [ ] `OrientationSensorAdapter.kt` (`TYPE_ROTATION_VECTOR` + GPS-COG fallback at `>= 1.0f m/s`)
- [ ] `BarometerAdapter.kt` (`TYPE_PRESSURE` relative altitude fusion)
- [ ] `TrackingForegroundService.kt` (`foregroundServiceType="location"`, persistent status notification)
- [ ] `TactileFeedbackEngine.kt` (`VibrationEffect.Composition` with API 26 fallback + offline `SoundPool` clicks)
- [ ] `SimulatedRoutePlayer.kt` (1x / 5x bike-to-riverbank test route)
- [ ] Strict `AndroidManifest.xml` audit (zero `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_CONTACTS`, `ACCESS_BACKGROUND_LOCATION`)
- [ ] Verify `./gradlew :platform-android:testDebugUnitTest` passes

## Milestone 3 — `:app` 120Hz Monochrome LCD Canvas & Backlight Themes
- [ ] `InstrumentTheme.kt` (`TRANSFLECTIVE_DAY`, `EL_CYAN`, `NIGHT_AMBER`, `180ms` phosphor transition, chassis tokens)
- [ ] Top 65% LCD shell (`TREKKOVA // TK-01 • WAYFINDER`, `±accuracy` pill, `OFFLINE GPS` / `LAST FIX: XXs AGO` banner)
- [ ] `RadarDialCanvas.kt` (zero-allocation `FloatArray` breadcrumbs, 360° rotating degree bezel, concentric range rings, dashed uncertainty circle, waypoint pins, target vector arrow, corner `HEADING`)
- [ ] `COMPASS` (large vector) & `TRIP` (trip stats) alternate view modes
- [ ] `TelemetryBar.kt` (3x2 tabular monospace boxes) & `ElevationSparkline.kt` (`▲/▼` + total distance)
- [ ] Verify `./gradlew :app:assembleDebug` succeeds

## Milestone 4 — `:app` Machined Tactile Control Deck & Full App Wiring
- [ ] `TactileControlDeck.kt` (Safety Orange `MARK WAYPOINT` key w/ `3.dp` depression, `ZOOM -/+` rocker, `VIEW MODE` button, `REC TRACK` bistable latch + `#34D399` LED, `RANGE SCALE` `28.dp` knurled wheel, status footer)
- [ ] Wire `InstrumentViewModel` / state holder to `TrackingForegroundService`, Room WAL DB, sensors, `SimulatedRoutePlayer`, and runtime location/notification permissions
- [ ] Verify `./gradlew :app:assembleDebug` and install onto physical Android device via `adb`

## Milestone 5 — Physical Android Device QA & Field Protocol
- [ ] Verify `adb` install, runtime permissions, and zero prohibited permissions
- [ ] Verify `SimulatedRoutePlayer` (1x/5x), all 3 backlight themes, and all 5 tactile controls on real screen
- [ ] Field test in Airplane Mode: drop `BIKE` anchor -> walk 300m+ with `REC TRACK` -> drop two `SPOT` waypoints -> confirm `LAST FIX: XXs AGO` stale banner -> navigate back to `BIKE` (`<= 4.0m` arrival haptic)
- [ ] Process-death survival test (force-stop during active recording -> relaunch -> verify Room WAL preserved track & waypoints)
