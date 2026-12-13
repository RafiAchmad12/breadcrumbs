---
name: tk01-instrument-ui
description: >-
  Use this skill when building or modifying `:app` / `:ui-instrument` Jetpack Compose 120Hz Canvas
  UI, color themes, radar dial, telemetry boxes, elevation sparkline, and bottom tactile control deck
  for TREKKOVA TK-01. References `docs/references/` mockups and reconciles them with Spec v1.0.
---

# TREKKOVA TK-01 `:ui-instrument` 120Hz Compose UI & Tactile Deck

Visual targets: `docs/references/Gemini_Image_7h8ae77h8ae77h8a.jpeg` (Daylight) and `docs/references/Gemini_Image_7h8ae77h8ae77h8a (1).jpeg` (EL Cyan).
See [references/ui-layout-notes.md](./references/ui-layout-notes.md) for detailed element-by-element breakdown and spec reconciliation.

## 1. Layout Proportions & Hardware Constraints

- **Top 65% Viewport**: Recessed monochrome LCD glass inside dark polymer bezel.
  - ONLY interactive touch on the LCD is a **single tap** to cycle backlight mode (`TRANSFLECTIVE_DAY` -> `EL_CYAN` -> `NIGHT_AMBER`) with `180ms` `FastOutSlowInEasing` phosphor transition.
- **Bottom 35% Viewport**: Machined chassis control deck (`#1C1E1D` matte polymer, `#2E3230` bevel highlight, `#0D0E0E` recessed drop shadow) + bottom status footer strip.
  - Contains ONLY the 5 hardware-locked controls:
    1. `MARK WAYPOINT` (Bottom-Left, Safety Orange `#E85D1A`, pressed `#C94B10` with `3.dp` downward `translationY`).
    2. `ZOOM -` / `ZOOM +` split rocker (Bottom-Center Top).
    3. `VIEW MODE` (`COMPASS • TRAIL • TRIP`) button (Bottom-Center Mid; long press cycles `FISH` / `HIKE` / `RIDE`).
    4. `REC TRACK` horizontal bistable toggle + glowing green LED `#34D399` (Bottom-Center Low; `50%` drag latch or tap).
    5. `RANGE SCALE` vertical knurled thumbwheel (Bottom-Right; `28.dp` per notch across `[50, 100, 250, 500, 1000]`).
- NO pinch-to-zoom, NO FABs, NO keyboards.

## 2. Exact Illumination Palettes (`InstrumentTheme.kt`)

| Token | `TRANSFLECTIVE_DAY` (Default) | `EL_CYAN` (Night EL) | `NIGHT_AMBER` (Tactical OLED) |
| :--- | :--- | :--- | :--- |
| LCD Background | `#C5CCA8` | `#071917` (radial bezel glow `#0F332E`) | `#0A0806` |
| Primary Ink / Vectors | `#181D16` | `#38F2C2` | `#FF9E1B` |
| Secondary Grid / Rings | `#8E9678` | `#16594C` | `#593608` |

## 3. 120Hz Zero-Allocation Canvas Rules

- Pre-allocate `FloatArray` ring buffers for projected breadcrumb `(x, y)` coordinates in state/render cache.
- Use `Modifier.drawWithCache` to reuse `Path` objects, stroke styles, and `TextMeasurer` layouts for static bezel ticks/cardinal labels (`N, NE, E, SE, S, SW, W, NW`).
- Use tabular monospace figures (`fontFeatureSettings = "tnum"`) on all live numbers (`HEADING`, `DIST`, `BEARING`, `ETA`, `SPEED`, `ELEV`, `ACCURACY`, `LAST FIX`) so readouts never jitter horizontally.
- **Heading-Up geometry check**: Rotate the 360° degree bezel, cardinal letters, breadcrumbs, and waypoints around radar center `(cx, cy)` by `-smoothedHeadingDeg` so the user's `YOU` chevron remains upright at 12 o'clock pointing along travel/phone heading.
- **Stale GNSS safety rule**: When `secondsSinceLastFix > 5`, render prominent `LAST FIX: XXs AGO` warning pill in the LCD status header and draw a dashed uncertainty circle centered on `YOU` scaled to `accuracyMeters * scalePxPerMeter`.
