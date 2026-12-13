# Reference UI/UX Breakdown & Spec Reconciliation

Source images:
- `docs/references/Gemini_Image_7h8ae77h8ae77h8a.jpeg` (`TRANSFLECTIVE_DAY`)
- `docs/references/Gemini_Image_7h8ae77h8ae77h8a (1).jpeg` (`EL_CYAN`)

## Top 65% LCD Instrument Zones (Top to Bottom)

1. **LCD Header Row**:
   - Left title: `TREKKOVA // TK-01` (or `TREKKOVA // TK-01 • WAYFINDER` reconciling Spec Section 10 Step 3 with mockup title).
   - Right pill: Rounded pill showing `±3.2m` (live `location.accuracy`).
   - Second status strip: Solid inverse pill (`#181D16` bg / `#C5CCA8` text in Day; `#0F332E` bg / `#38F2C2` text in EL Cyan) showing `OFFLINE GPS: 3D FIX (14 SATS) • TRACKING: ACTIVE` (or `IDLE` / `LAST FIX: XXs AGO` warning state when stalled `> 5s`).
2. **Primary Radar Dial (`TRAIL` Mode)**:
   - Outer double-ring 360° degree bezel with fine 2°/5°/10° ticks and `N, NE, E, SE, S, SW, W, NW` labels rotated by `-smoothedHeadingDeg`.
   - Thin horizontal/vertical crosshairs centered on `YOU` chevron.
   - Concentric range rings labeled along the upper-right diagonal (e.g., `50m`, `250m`, `500m`, dynamically matching `rangeScaleMeters`).
   - Dotted/dashed breadcrumb curves leading to past waypoints with small dot markers and labels (`BIKE (320m NW)` / `SPOT 01`).
   - Active target waypoint flag-on-circle pin + bold directional vector arrow from `YOU` with bearing/distance callout along shaft (`242m • 142° SE`).
   - Lower-right corner of dial area: small upward arrowhead + `HEADING` + `135° SE`.
   - Note on mockup vs real Heading-Up math: The mockup illustrates `N` at 12 o'clock while displaying `HEADING 135° SE`; the real implementation MUST rotate the bezel by `-smoothedHeadingDeg` per Spec Section 4.2 so `135° SE` aligns at 12 o'clock.
3. **3x2 Telemetry Readout Grid**:
   - Six 1.dp outlined rounded-rect boxes in monospace tabular font:
     - `DISTANCE: 242m` | `BEARING: 142° SE` | `ETA: 03m 45s`
     - `SPEED: 3.6 km/h` | `ELEVATION: 412m` | `ACCURACY: 3.2m`
4. **Elevation Sparkline Panel**:
   - Full-width rounded-rect outline box at the bottom of the LCD.
   - Shaded/stroked 60-point elevation curve along the bottom, with top-right metrics: `▲ +82m • ▼ -14m | 1.84 km TOTAL DISTANCE`.

## Bottom 35% Tactile Hardware Deck & Footer

- **Left**: Tall Safety Orange (`#E85D1A`) rounded-rect key in a recessed bevel well, flag icon + `MARK WAYPOINT` text (plus subtle active stamp indicator, e.g., `[BIKE]` / `[SPOT]`, so user sees what long-press cycling selected!).
- **Center Column**:
  - Top: Split horizontal rocker (`ZOOM -` | `ZOOM +`).
  - Middle: Full-width key (`VIEW MODE` / `COMPASS • TRAIL • TRIP` + active profile pill `FISH|HIKE|RIDE`).
  - Bottom: Recessed pill housing physical bistable slider (`REC TRACK` + glowing `#34D399` LED when recording).
- **Right**: `RANGE SCALE` title, vertical ticks (`50m`, `100m`, `250m`, `500m`, `1km`), and knurled cylindrical wheel inside a recessed vertical track.
- **Footer Strip** (bottom chassis bezel):
  - `BACKLIGHT: DAY | EL CYAN | AMBER • COMPASS: CALIBRATED | GPS-COG • WAYPOINTS: X/100`.
- **Mode & Target Switching Adaptation (User Confirmed)**:
  - Keep visual UI/UX faithful to `docs/references/` mockups.
  - Use lower-deck button combos cleanly for switching modes/targets without touching the LCD:
    - `VIEW MODE` tap: cycle `COMPASS` -> `TRAIL` -> `TRIP`; long press: cycle `FISH` -> `HIKE` -> `RIDE`
    - `ZOOM +` / `ZOOM -` tap: step range scale; long press `ZOOM +` / `ZOOM -`: cycle `activeTarget` forward/backward across saved waypoints (and `HIKE` reverse backtrack anchor when active)
