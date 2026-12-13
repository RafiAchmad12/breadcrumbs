---
name: tk01-android-toolchain
description: >-
  Use this skill when setting up environment variables, running Gradle builds/tests, checking
  Android SDK packages, or executing the verification checklist for TREKKOVA TK-01 on this host.
---

# TREKKOVA TK-01 Build, Test & Verification Toolchain

## 1. Local Toolchain Paths (Verified on Host)

- **Java (SDKMAN)**: `/home/rafi/.sdkman/candidates/java/current` (OpenJDK `25.0.5.1+2-LTS`; use `JvmTarget.JVM_17` instead of `jvmToolchain(17)` so Gradle compiles with JDK 25 without downloading a separate JDK 17)
- **Gradle (SDKMAN)**: `/home/rafi/.sdkman/candidates/gradle/current` (`Gradle 9.9.4`)
- **Kotlin (SDKMAN)**: `/home/rafi/.sdkman/candidates/kotlin/current` (`2.5.0`)
- **Android SDK**: `/home/rafi/Android/Sdk`
  - Installed: `build-tools;36.0.0`, `platforms;android-37.0`, `sources;android-37.0`, `platform-tools`, `cmdline-tools;latest`
  - **Target Device**: Physical Android device connected via `adb` (USB or wireless debugging) — emulator system images are not used.
  - Project targets `compileSdk = 37`, `targetSdk = 35`, `minSdk = 26` (`android.suppressUnsupportedCompileSdk=37.0` in `gradle.properties`).

## 2. Sandbox & Environment Helper

Inside the agent sandbox, `/home/rafi/.gradle/native` and `/home/rafi/.android` may be read-only. Source [scripts/env.sh](./scripts/env.sh) or pass `GRADLE_USER_HOME` to a writable directory when running Gradle offline/sandboxed:

```bash
source .agents/skills/tk01-android-toolchain/scripts/env.sh
```

Note on dependencies:
- Local cache (`/home/rafi/.gradle/caches`) currently contains AGP `9.1.0`, Kotlin `2.2.10`/`2.3.20`, Compose UI/Material3/Foundation/Runtime, Lifecycle, Activity, Core, JUnit4.
- Dependencies NOT yet cached (`androidx.room`, `ksp`, `junit-jupiter`, `kotlinx-coroutines`) require one networked Gradle sync (`BypassSandbox: true` or outside sandbox) before `--offline` builds work everywhere.

## 3. Verification Commands

Run in strict Spec Section 10 order:

1. **Step 1 — `:core-nav` Pure Kotlin + Unit Tests**:
   `./gradlew :core-nav:test`
   Verify: Haversine distance/bearing, 359°->1° circular EMA wrap, stationary jitter rejection (`<= 1` breadcrumb from 50 fixes within 4m), elevation hysteresis (`+-2m` noise -> `0m` ascent/descent).
2. **Step 2 — `:platform-android` Unit Tests & Manifest Audit**:
   `./gradlew :platform-android:testDebugUnitTest`
   Audit merged `AndroidManifest.xml` to confirm zero `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_CONTACTS`, or `ACCESS_BACKGROUND_LOCATION`.
3. **Step 3 — `:app` Debug Build & Compose Tests**:
   `./gradlew :app:assembleDebug`
4. **Step 4 — Physical Android Device E2E Field QA (`adb`)**:
   - Verify device connection: `adb devices`
   - Install debug build: `./gradlew :app:installDebug` (or `adb install -r app/build/outputs/apk/debug/app-debug.apk`)
   - Enable Airplane Mode -> Drop `BIKE` home anchor -> Walk 300m+ (or replay `SimulatedRoutePlayer` at 1x/5x) with `REC TRACK` active -> Drop two `SPOT` waypoints -> Verify `LAST FIX: XXs AGO` stale banner after >5s GNSS pause -> Navigate back to `BIKE` until arrival haptic triggers (`<= 4.0m`).
