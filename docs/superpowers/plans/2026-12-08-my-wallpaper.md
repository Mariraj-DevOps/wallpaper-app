# My Wallpaper Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An Android app ("My Wallpaper") with a floating ball that switches the home screen wallpaper among chosen images, and automatically restores a default wallpaper on screen-off, timer, shake, or a single tap.

**Architecture:** Two Gradle modules. `core` is pure Kotlin/JVM (decision logic: switch controller, shake detector, edge snapping) and is unit-tested locally. `app` is the Android module (foreground service with overlay ball, wallpaper setter, settings screen) that wraps `core`; it is built by GitHub Actions because the local container cannot download the Android SDK.

**Tech Stack:** Kotlin 2.0.21, Gradle 8.14.3 wrapper, Android Gradle Plugin 8.7.3, AndroidX core-ktx + appcompat only, JUnit 4 in `core`, GitHub Actions (`ubuntu-latest`, JDK 17).

**Spec:** `docs/superpowers/specs/2026-12-08-quick-wallpaper-switch-design.md`

## Global Constraints

- App name "My Wallpaper"; applicationId `com.mywallpaper.app`; package `com.mywallpaper` (core) / `com.mywallpaper.app` (app).
- minSdk 26, targetSdk 35, compileSdk 35. JVM target 17.
- Only the home screen wallpaper is set: `WallpaperManager.FLAG_SYSTEM`. Never `FLAG_LOCK`.
- Up to 6 choice slots (0..5) plus one default image.
- Timer options (minutes): 0 (off), 1, 5, 10, 30. Default 10.
- Shake default ON, sensitivity MEDIUM. Thresholds in g: LOW 3.0, MEDIUM 2.5, HIGH 2.0.
- No runtime libraries beyond AndroidX core-ktx and appcompat. No network permission.
- Debug APK signed with a committed `app/debug.keystore` (so updates install over the old version).

## Review Focus

1. **Service killed by the phone maker's battery manager** → `START_STICKY`, boot restart, and every service (re)start restores the default first (safe state). Test: `SwitchControllerTest.serviceStartAlwaysRevertsToDefault`.
2. **Very large photos (50 MP)** → decoded with `inSampleSize` to at most screen size before saving; no OOM. Covered by `ImageStore.importImage` contract (Task 3), checked manually on device.
3. **No default picked / empty slots** → ball menu shows only filled slots; revert with no default does nothing and shows a toast telling the user to pick one. Test: `SwitchControllerTest.revertWithoutDefaultIsNoop`.
4. **Rapid taps / repeated shakes / screen-off right after a choice** → redundant sets skipped, sets run one-at-a-time on a single background thread, the last request wins. Tests: `SwitchControllerTest.repeatedRevertIsSkipped`, `ShakeDetectorTest.cooldownSuppressesSecondShake`.
5. **Overlay permission revoked while running** → service catches the `WindowManager` failure, stops itself, no crash. Manual check on device.

---

### Task 1: Project scaffold, `core` SwitchController, CI build

**Files:**
- Create: `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `.gitignore`, gradle wrapper (`gradle wrapper --gradle-version 8.14.3`)
- Create: `core/build.gradle.kts` (kotlin-jvm, JUnit 4)
- Create: `core/src/main/kotlin/com/mywallpaper/SwitchController.kt`
- Test: `core/src/test/kotlin/com/mywallpaper/SwitchControllerTest.kt`
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml` (minimal, empty Application), `app/debug.keystore` (keytool, alias `androiddebugkey`, passwords `android`)
- Create: `.github/workflows/build.yml`

**Interfaces:**
- Produces:
  ```kotlin
  sealed interface Target { object Default : Target; data class Choice(val slot: Int) : Target }
  sealed interface Action {
      data class SetWallpaper(val target: Target) : Action
      data class ScheduleRevert(val delayMs: Long) : Action
      object CancelRevert : Action
      object NeedDefault : Action   // user must pick a default image
  }
  class SwitchController(var timerMinutes: Int, var hasDefault: () -> Boolean) {
      var current: Target? // null = unknown (fresh start)
      fun onServiceStart(): List<Action>
      fun onChoose(slot: Int): List<Action>
      fun onRevert(): List<Action>   // tap, screen-off, shake, timer, notification all call this
      fun onWallpaperSet(target: Target) // called after a successful set
  }
  ```

- [ ] **Step 1: Write failing tests** in `SwitchControllerTest`:
  - `serviceStartAlwaysRevertsToDefault`: fresh controller with default → `onServiceStart()` == `[CancelRevert, SetWallpaper(Default)]`.
  - `chooseSetsChoiceAndSchedulesRevert`: timer 10 → `onChoose(2)` == `[CancelRevert, SetWallpaper(Choice(2)), ScheduleRevert(600_000)]`.
  - `chooseWithTimerOffSchedulesNothing`: timer 0 → `onChoose(1)` == `[CancelRevert, SetWallpaper(Choice(1))]`.
  - `revertWhileChoiceSetsDefault`: after `onWallpaperSet(Choice(1))`, `onRevert()` == `[CancelRevert, SetWallpaper(Default)]`.
  - `repeatedRevertIsSkipped`: after `onWallpaperSet(Default)`, `onRevert()` == `[CancelRevert]`.
  - `revertWithoutDefaultIsNoop`: hasDefault false → `onRevert()` == `[CancelRevert, NeedDefault]`.
- [ ] **Step 2:** Run `./gradlew :core:test` → FAIL (unresolved references). Note: `settings.gradle.kts` must include `:app` only when `ANDROID_HOME` / `local.properties` sdk.dir exists, so `:core:test` runs locally without the SDK.
- [ ] **Step 3:** Implement `SwitchController` per the interface. `onRevert` when `current == Default` skips the set.
- [ ] **Step 4:** Run `./gradlew :core:test` → PASS.
- [ ] **Step 5:** Write `build.yml`: on push to any branch + `workflow_dispatch`; JDK 17 (`actions/setup-java@v4`, temurin); `./gradlew :core:test :app:assembleDebug`; upload `app/build/outputs/apk/debug/app-debug.apk` as artifact `my-wallpaper-apk`; then `softprops/action-gh-release@v2` with `tag_name: latest`, `prerelease: true`, file renamed `MyWallpaper.apk`, `permissions: contents: write`.
- [ ] **Step 6:** Commit, push, check the run via `gh api repos/Mariraj-DevOps/wallpaper-app/actions/runs?branch=ccr-9a777cdf-aakjpt` → conclusion `success`.

### Task 2: ShakeDetector and EdgeSnap (`core`)

**Files:**
- Create: `core/src/main/kotlin/com/mywallpaper/ShakeDetector.kt`, `core/src/main/kotlin/com/mywallpaper/EdgeSnap.kt`
- Test: `core/src/test/kotlin/com/mywallpaper/ShakeDetectorTest.kt`, `EdgeSnapTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  enum class Sensitivity(val thresholdG: Float) { LOW(3.0f), MEDIUM(2.5f), HIGH(2.0f) }
  class ShakeDetector(var sensitivity: Sensitivity) {
      /** x,y,z in m/s² (raw accelerometer). Returns true once per detected shake. */
      fun onSample(x: Float, y: Float, z: Float, timeMs: Long): Boolean
  }
  object EdgeSnap { fun snapX(x: Int, ballWidth: Int, screenWidth: Int): Int } // 0 or screenWidth - ballWidth
  ```
- Algorithm: gForce = |(x,y,z)| / 9.80665. A "peak" is a sample with gForce > threshold, at least 100 ms after the previous peak. A shake = 2 peaks within 600 ms. After a shake, ignore everything for 1500 ms (cooldown) and reset peaks.

- [ ] **Step 1: Write failing tests:**
  - `stillPhoneNeverShakes`: 100 samples of (0,0,9.8) every 20 ms → never true.
  - `twoPeaksWithin600msIsShake`: peak of 3g (z = 29.4) at t=0 and t=300 (MEDIUM) → second returns true.
  - `peaksTooFarApartIsNotShake`: peaks at t=0 and t=900 → false.
  - `cooldownSuppressesSecondShake`: shake detected at t=300, more peaks at t=500, 800 → false; peaks at 2000, 2300 → true.
  - `highSensitivityTriggersOnSmallerShake`: 2.2g peaks → true with HIGH, false with MEDIUM.
  - `EdgeSnapTest`: `snapX(100, 50, 1080) == 0`, `snapX(900, 50, 1080) == 1030`, `snapX(515, 50, 1080) == 1030` (centre ties go right).
- [ ] **Step 2:** `./gradlew :core:test` → FAIL.
- [ ] **Step 3:** Implement both.
- [ ] **Step 4:** `./gradlew :core:test` → PASS.
- [ ] **Step 5:** Commit.

### Task 3: App storage and wallpaper setter

**Files:**
- Create: `app/src/main/java/com/mywallpaper/app/SettingsStore.kt`, `ImageStore.kt`, `WallpaperSwitcher.kt`
- Modify: `app/src/main/AndroidManifest.xml` (permissions: `SET_WALLPAPER`, `SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`, `RECEIVE_BOOT_COMPLETED`, `WAKE_LOCK`, `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`)

**Interfaces:**
- Consumes: `Target`, `Sensitivity` from core.
- Produces:
  ```kotlin
  class SettingsStore(ctx: Context) { // SharedPreferences "settings"
      var timerMinutes: Int; var shakeEnabled: Boolean; var sensitivity: Sensitivity
      var ballEnabled: Boolean; var ballX: Int; var ballY: Int
  }
  class ImageStore(ctx: Context) { // files in filesDir: default.jpg, slot_0.jpg..slot_5.jpg
      fun importImage(uri: Uri, target: Target)   // decode with inSampleSize to <= screen size, JPEG q=95
      fun file(target: Target): File?             // null if not set
      fun filledSlots(): List<Int>
      fun remove(target: Target)
      fun thumbnail(target: Target, sizePx: Int): Bitmap?
  }
  class WallpaperSwitcher(ctx: Context, images: ImageStore) {
      /** Runs on a single-thread executor, holds a 10 s partial wakelock while setting. */
      fun set(target: Target, onDone: (success: Boolean) -> Unit)
  }
  ```
- [ ] **Step 1:** Implement the three classes. `WallpaperSwitcher` uses `WallpaperManager.setStream(fileInputStream, null, true, FLAG_SYSTEM)`; `onDone` posted to main thread; failures logged and reported false.
- [ ] **Step 2:** Push; CI `assembleDebug` → success.
- [ ] **Step 3:** Commit.

### Task 4: BallService — overlay ball, menu, triggers, notification, boot

**Files:**
- Create: `app/src/main/java/com/mywallpaper/app/BallService.kt`, `BallView.kt`, `BootReceiver.kt`
- Modify: manifest (service `foregroundServiceType="specialUse"` with `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` = "Floating wallpaper switch button"; receiver for `BOOT_COMPLETED`)

**Interfaces:**
- Consumes: `SwitchController`, `ShakeDetector`, `EdgeSnap`, `SettingsStore`, `ImageStore`, `WallpaperSwitcher`.
- Produces: `BallService.start(ctx)`, `BallService.stop(ctx)`, `BallService.ACTION_REVERT` (notification action), `BallService.ACTION_RELOAD` (settings changed).

- [ ] **Step 1:** Service `onStartCommand`: startForeground (channel "ball", low importance, text "Tap to open", action "Default" → `ACTION_REVERT`); run `controller.onServiceStart()`; return `START_STICKY`. An `execute(actions)` helper maps `Action`s to `WallpaperSwitcher.set` (then `controller.onWallpaperSet`), Handler `postDelayed`/`removeCallbacks` for the timer, Toast "Pick a default wallpaper in My Wallpaper" for `NeedDefault`.
- [ ] **Step 2:** `BallView`: 48 dp round semi-transparent ball, `TYPE_APPLICATION_OVERLAY`, `FLAG_NOT_FOCUSABLE`. Touch: drag (moved > touchSlop) → move, on release `EdgeSnap.snapX` and save position; tap → `onRevert`; long-press (`ViewConfiguration.getLongPressTimeout()`) → show menu. Menu = second overlay: row of 56 dp thumbnails for `filledSlots()`, labelled 1..6, positioned next to the ball; tapping one → `onChoose(slot)` and closes; tapping outside (`FLAG_WATCH_OUTSIDE_TOUCH`) closes. `addView` wrapped in try/catch → `stopSelf()` on failure.
- [ ] **Step 3:** Receivers registered in service: `ACTION_SCREEN_OFF` → unregister shake listener, `onRevert()`; `ACTION_SCREEN_ON` → register shake listener if `shakeEnabled` (`SENSOR_DELAY_GAME`); `ShakeDetector` true → `onRevert()`.
- [ ] **Step 4:** `BootReceiver`: if `SettingsStore.ballEnabled` and overlay permission granted → `BallService.start`.
- [ ] **Step 5:** Push; CI → success. Commit.

### Task 5: MainActivity setup screen

**Files:**
- Create: `app/src/main/java/com/mywallpaper/app/MainActivity.kt`, `app/src/main/res/layout/activity_main.xml`, `res/values/strings.xml` (`app_name` = "My Wallpaper"), launcher icon (adaptive, vector)

**Interfaces:**
- Consumes: `SettingsStore`, `ImageStore`, `BallService.start/stop/ACTION_RELOAD`.

- [ ] **Step 1:** Layout (scrolling, top to bottom): "Default wallpaper" image slot; "Choices" grid of 6 slots (tap = pick with `ActivityResultContracts.PickVisualMedia`, long-press = remove); "Go back to default after" spinner (Off/1/5/10/30 min); "Shake to go back" switch + sensitivity (Low/Medium/High); permission rows (Display over other apps → `ACTION_MANAGE_OVERLAY_PERMISSION`; Notifications → runtime request on 33+; Battery → `ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) each showing ✓ when granted, refreshed in `onResume`; big "Floating ball" on/off switch (disabled until overlay granted and default set).
- [ ] **Step 2:** Any settings change saves to `SettingsStore` and sends `ACTION_RELOAD` if running.
- [ ] **Step 3:** Push; CI → success; `latest` release has `MyWallpaper.apk`.
- [ ] **Step 4:** Commit. Hand over to the owner for on-device testing with the checklist: pick images → ball → long-press choose → lock → unlock shows default; timer 1 min; shake; reboot.
