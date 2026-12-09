# Quick Wallpaper Switch — Design

## Why
The owner wants to put a chosen wallpaper on their Android **home screen** on demand,
but have the phone fall back to a "safe" default wallpaper the instant they might need to
hand it over or unlock it in a hurry, without having to remember or tap anything.

They unlock straight from AOD with the fingerprint sensor, so they never interact with
the lock screen. The design relies on that: the default is restored when the screen turns
off, so every unlock lands on the default.

## Goals
1. **Floating ball** (like Assistive Touch), drawn over other apps.
   - **Long-press** opens a small menu of wallpaper choices (1, 2, 3 … up to 6).
     Tapping one sets it as the home screen wallpaper.
   - **Single tap** restores the default wallpaper right away.
   - The ball can be dragged and snaps to the nearest screen edge.
2. **Screen off → default.** As soon as the screen turns off (power button, timeout, AOD),
   the default home wallpaper is restored.
3. **Timer → default.** A chosen wallpaper reverts after N minutes (options: off, 1, 5, 10, 30).
4. **Shake → default.** A firm shake while the screen is on (inside any app) restores the default.
   Shake can be turned off, with low/medium/high sensitivity.

## Non-goals
- The lock screen wallpaper is never touched (home screen only, `FLAG_SYSTEM`).
- No ball on the lock screen (Android doesn't allow overlays there, and it isn't needed).
- No iOS version (iOS doesn't let apps set wallpapers).
- No cloud, accounts, ads or analytics.

## Anti-goals (failure even if it "works")
- The chosen wallpaper still showing after an unlock, because the background service was killed.
- A visible flash or delay of the old wallpaper when the screen wakes.
- The app's name or ball looking suspicious or drawing attention.

## Constraints
- Android 8.0+ (API 26+), Kotlin, single-module app, no third-party runtime libraries beyond AndroidX.
- Installed by sideloading a debug/release APK (not via the Play Store).
- Permissions: `SYSTEM_ALERT_WINDOW` (ball), `SET_WALLPAPER`, `FOREGROUND_SERVICE`
  (+ `FOREGROUND_SERVICE_SPECIAL_USE` on Android 14), `POST_NOTIFICATIONS` (Android 13+),
  `RECEIVE_BOOT_COMPLETED`, plus a request to ignore battery optimizations.
- Images are picked with the system photo picker, copied into app-private storage,
  and pre-scaled to screen size so a wallpaper change is fast.

## Approaches considered
- **A. Native Kotlin Android app** — chosen. Overlay ball, foreground service, screen-off
  receiver and shake sensor all need native APIs; one self-contained app.
- B. Tasker/MacroDroid recipe — rejected: the long-press ball menu is clumsy or impossible.
- Cross-platform (Flutter/React Native) — rejected: no iOS benefit, and every key piece
  would still need native Android code.

## How it works
- **Setup screen (MainActivity):** pick the default image + up to 6 choice images; timer
  and shake settings; buttons to grant overlay, notifications, battery-optimization exemption;
  "Start ball" / "Stop ball" switch.
- **BallService (foreground service, persistent notification):**
  - draws the ball overlay and the long-press menu (thumbnails in a row/column);
  - registers an `ACTION_SCREEN_OFF` receiver → restore default;
  - registers an accelerometer listener while the screen is on (unregistered on screen off,
    saving battery) → restore default on shake;
  - runs the revert timer (Handler) after a choice is set; cancelled on any revert.
- **WallpaperSwitcher:** sets a bitmap with `WallpaperManager.setBitmap(.., FLAG_SYSTEM)` on a
  background thread; remembers what is currently set and skips if the default is already on.
- **BootReceiver:** restarts the service after reboot if the ball was on.
- Notification has a "Default" action too (a quick fallback).

## Calls made by the designer (owner can override)
- Max 6 choices; default image chosen by the owner (Android doesn't let apps reliably read
  the current wallpaper on newer versions).
- Timer default 10 min; shake default on, medium sensitivity.
- App name: "My Wallpaper" (chosen by the owner).

## Left to the builder
- Ball/menu visuals, shake threshold numbers, exact file layout.
- Building the APK: the cloud container may lack the Android SDK; fall back to a GitHub
  Actions workflow that builds and uploads the APK.

## Change 2026-12-09 (owner's request)
Screen off no longer restores the default immediately. The chosen wallpaper stays for the
chosen time (options: until tap/shake, 1, 5, 10, 15, 20, 30, 60 min). When the time is over,
the default comes back the next time the phone is locked (screen off, or screen on at the
lock screen). If the time runs out while the phone is in use, nothing changes until it is locked.
Ball tap, shake and the notification button still restore the default at once.
