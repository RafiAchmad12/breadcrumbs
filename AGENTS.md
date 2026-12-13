# TREKKOVA TK-01 — Offline Breadcrumb Wayfinder (Agent Rules)

This workspace implements **TREKKOVA TK-01**, an offline, tile-free, pocket-and-wrist breadcrumb navigation Android application acting as a 1:1 behavioral and ergonomic simulator for future physical hardware (ESP32-S3 / nRF52 + Sharp Memory LCD + rotary encoder + silicone switches).

Single source of truth: `docs/TREKKOVA TK-01 Master Engineering & Agent Specification.docx`
UI/UX visual target: `docs/references/` (`Gemini_Image_7h8ae77h8ae77h8a.jpeg` and `Gemini_Image_7h8ae77h8ae77h8a (1).jpeg`)

## Non-Negotiable Engineering & Safety Rules

1. **Zero Map Tiles / Pure Vector & Dot Rendering**:
   - NEVER add Google Maps, Mapbox, OsmAnd, or any raster/vector map tile SDK.
   - NEVER render roads, buildings, or grey polygon zones.
   - Render strictly concentric range rings, a rotating 360° compass bezel, dotted breadcrumbs of local `(dx, dy)` meter offsets, waypoint pins, and a directional vector arrow.
2. **Zero Network / Zero Invasive Permissions**:
   - NEVER add network calls, cloud auth, analytics, or Google Play Services Location.
   - NEVER request `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_CONTACTS`, or `ACCESS_BACKGROUND_LOCATION`.
   - Use `LocationManager.GPS_PROVIDER` + an active `TrackingForegroundService` (`foregroundServiceType="location"`).
3. **One-Thumb Ergonomics & Hardware-Locked Input**:
   - **Top 65%**: Passive LCD display. ONLY interactive touch is a single tap on the glass to cycle backlight mode (`TRANSFLECTIVE_DAY` -> `EL_CYAN` -> `NIGHT_AMBER`).
   - **Bottom 35%**: Machined chassis control deck with all 5 physical control equivalents: `MARK WAYPOINT`, `ZOOM -/+`, `VIEW MODE`, `REC TRACK`, and `RANGE SCALE` wheel.
   - NO pinch-to-zoom, NO floating action buttons (FABs), NO text-input keyboards in the field.
4. **Fault-Tolerant Safety & Zero-Allocation 120Hz**:
   - **Never display stale data silently**: If GNSS stalls > 5s, show `LAST FIX: XXs AGO` warning pill and dashed uncertainty circle scaled to `location.accuracy`.
   - **Atomic persistence**: Room SQLite MUST use `JournalMode.WRITE_AHEAD_LOGGING`.
   - **Low-allocation 120Hz render loop**: Use pre-allocated primitive structures (`FloatArray` ring buffers) and cached `Canvas` paths/text layouts so draw passes cause zero GC stutter.

## Strict 3-Module Architecture

- `:core-nav` — Pure Kotlin JVM module (**ZERO `android.*` imports**). Owns math, circular EMA smoothing, accuracy/stationary/elevation filters, immutable `InstrumentUiState`, `ActivityProfile` (`FISH`/`HIKE`/`RIDE`), and deterministic `InstrumentReducer`.
- `:platform-android` — Android SDK module. Owns `GnssLocationAdapter`, `OrientationSensorAdapter` (with GPS-COG fallback when `speed >= 1.0f m/s` and magnetometer is absent), `BarometerAdapter`, `TrackingForegroundService`, Room `TrekkovaDatabase` (WAL), `TactileFeedbackEngine`, and `SimulatedRoutePlayer`.
- `:app` (or `:ui-instrument`) — Jetpack Compose 120Hz LCD Canvas & tactile hardware deck. Min SDK `26`, Target SDK `35`.

## Specialized Workspace Skills (Load Before Editing Each Layer)

- `.agents/skills/tk01-core-nav-math/SKILL.md` — Math equations, EMA filters, hysteresis deadbands, reducer state, JUnit 5 tests.
- `.agents/skills/tk01-android-platform/SKILL.md` — Room WAL schema, GNSS/sensors, foreground service, haptics/audio, manifest rules, route simulator.
- `.agents/skills/tk01-instrument-ui/SKILL.md` — Compose 120Hz LCD Canvas, 3 color themes, 65/35 layout, tactile deck gestures, and `docs/references/` visual reconciliation.
- `.agents/skills/tk01-android-toolchain/SKILL.md` — Local SDKMAN Java/Gradle/Android SDK environment, sandbox-safe Gradle flags, and verification checklist.

## Strict Implementation & Verification Order

Always build and verify in this order (Spec Section 10):
1. `:core-nav` pure Kotlin + JUnit 5 unit tests (math, 359°->1° wrap, stationary jitter rejection, elevation hysteresis).
2. `:platform-android` Room WAL + GNSS/orientation/barometer adapters + `TrackingForegroundService` + `TactileFeedbackEngine` + `SimulatedRoutePlayer`.
3. `:app` / `:ui-instrument` 120Hz Compose LCD Canvas + lower tactile control deck.
4. Physical Android device E2E QA via `adb` (no emulator; Airplane mode / simulated route, `BIKE` anchor, 300m+ walk, `SPOT` waypoints, stale-fix banner, `<= 4.0m` arrival haptic).

## Git Auto-Commit & Local Development Policy

- **Auto-commit every completed step**: After each milestone or verified unit of work passes its tests/checks, stage and commit changes immediately so progress is cleanly tracked.
- **Conventional Commits required**: Use `feat:`, `fix:`, `docs:`, `test:`, `refactor:`, `build:`, or `chore:` with optional module scope, e.g.:
  - `feat(core-nav): implement circular EMA compass smoother`
  - `test(core-nav): add stationary jitter and elevation hysteresis tests`
  - `fix(ui): rotate compass bezel by negative smoothed heading`
- **Local fast-iteration only (NO version bumps or releases)**:
  - Keep `versionCode = 1` and `versionName = "0.1.0-dev"` fixed during local development.
  - Do NOT bump versions, create release tags, configure release signing, or push to remotes unless the user explicitly asks.
- **Keep milestone tracker updated**: Check off completed items in `docs/MILESTONES.md` inside the corresponding step commit.

## Recommended Subagent Roles (When Delegating)

- **Core Nav Engineer** (`:core-nav`): Owns pure Kotlin math/filters/reducer & JUnit 5 tests. Never adds `android.*` imports.
- **Android Platform Engineer** (`:platform-android`): Owns Room WAL, LocationManager/Sensors, ForegroundService, Haptics/SoundPool, `SimulatedRoutePlayer`.
- **Instrument UI Engineer** (`:app` / `:ui-instrument`): Owns Compose 120Hz Canvas, palettes, telemetry grid, sparkline, and lower hardware deck matching `docs/references/`.
- **Field QA Verifier**: Runs unit tests, debug APK builds, lint/manifest permission audits, and E2E simulation checks.
