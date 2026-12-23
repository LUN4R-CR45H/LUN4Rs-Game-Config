# LUN4R's Game Config

A regular APK (no system install, no Device Owner, no account removal) for a guided game session on an Android tablet.

Built and tested on an **itel P1102GT** (`itel-P1102GT`, Android 15 / API 35, MediaTek MT6789, FocalTech touchscreen).

> **AI-assisted coding:** substantial parts of this app, its scripts, and this README were written with the help of an AI coding assistant under human direction, then reviewed and tested on the target tablet. Treat root-level hardware writes as experimental.

## What it does

- **Uses Android's built-in Screen Pinning** (`am task lock`) instead of a custom kiosk.
  - The selected game is locked as a pinned task.
  - Optional **root-only** 3-button navigation switch while pinned. It toggles the `com.android.internal.systemui.navbar.threebutton` overlay and `navigation_mode` setting, then restores the original overlay/setting on exit. Without root, navigation is left untouched.
  - Back/Overview/Home are filtered by the AccessibilityService. Game Mode does not hide the 3-button bar; games using immersive mode hide it themselves.
  - An AccessibilityService consumes Back/Overview/Home keys while active as a fallback.
  - A watchdog re-pins the game if pinning is lost unexpectedly.
- **Exit with Volume Up + Volume Down**
  - The physical `mtk-pmic-keys` input device is read through Shizuku (`getevent`), so it works without root.
  - Hold **Volume Up + Volume Down together for about 1 second**.
  - This shows an exit confirmation **accessibility overlay directly over the pinned game** (starting an Activity over a pinned task is blocked by Android).
  - *Keep Playing* returns to the game. *End Game Mode* unpins, restores navigation/accessibility settings, and returns to the app.
  - The Power button is not remapped. Android's normal power behavior stays intact.
- **Bypass charging (root only)**
  - Primary method on this tablet: writes `1` to `/sys/class/power_supply/battery/disable` and verifies `en_power_path=1` with `current_now` near zero.
  - Fallback: MediaTek `current_cmd` → `0 1` and `en_power_path` → `1`, verified with near-zero current.
  - Runs the tablet from the charger while keeping the battery idle, reducing charge heat during play.
  - Restores the original value on exit, when unplugged, below 20% battery, or above 46°C.
  - Note: `battery/status` may still report "Charging" while `current_now` is zero; verification uses current draw, not just status.
- **FocalTech touch guard (root only)**
  - During Game Mode, disables the driver's edge-palm rejection, charger-noise mode, and ESD auto-reset:
    - `fts_edgepalm_mode` → `0`
    - `fts_charger_mode` → `0`
    - `fts_esd_mode` → `0`
  - Restores the original values on exit. Intended to stop rare touch-input drops during multi-touch. Switch it off in the app if you get ghost touches instead.
- **Public, reproducible build**
  - GitHub Actions workflow builds `app-debug.apk` on every push.

## First-run setup

A five-page setup dialog appears on first launch:

1. **Welcome** — AI-assisted / experimental warning and setup overview.
2. **Set up privilege** — Shizuku/root status with Grant Shizuku, Open Shizuku, and Refresh controls.
3. **Make it yours** — choose Legacy/Modern, Dark/Light, and Default/Wallpaper accent.
4. **Choose your game** — pick the pinned game with the Material 3-style app picker.
5. **Any feedbacks?** — opens the GitHub repository.

Setup can be skipped; **Appearance** and **About** remain available in the top-right 3-dot menu. The kebab menu and game picker use Material 3-style rounded surfaces and ripple rows.

## Appearance

- **Themes:** Dark and Light, applied to the app and system bars.
- **UI styles:** `Legacy` (original card layout) and **Modern** (Material 3 Expressive styling: large tonal hero, expressive rounded cards and pill controls).
- **Appearance** lives in the top-right 3-dot menu, alongside **About** (which opens with an explicit AI-assisted coding warning).
- **Accent:** Default purple or **Wallpaper (Material You)**, using Android's dynamic `system_accent1_*` palette on Android 12+ for both themes and both UI styles. Falls back to the default accent when dynamic colors are unavailable.

## Notifications

Game Mode does not request the Android 13+ notification runtime permission. The foreground service runs without showing a notification, so no system permission dialog appears on every start. If you want the ongoing notification visible, grant Notifications manually in Android app settings.

## Requirements

- Android 10+ (developed on Android 15).
- [Shizuku](https://shizuku.rikka.app/) installed and running (ADB or root), with Game Mode granted access.
- Root is required **only** for bypass charging and the FocalTech touch guard. Screen pinning, volume-key exit, and the confirmation overlay work with Shizuku shell access.
- If `su` is only exposed to the shell domain (common with temp root/KernelSU without granting the app directly), Game Mode reaches root through its Shizuku shell session (`su -c`).
- No system partition changes, no Device Owner, no account removal.

## Setup

1. Open the **Actions** tab and download the `game-mode-debug-apk` artifact from the latest build, or build locally:
   ```bash
   gradle assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
   Builds are signed with the public test key in `keystore/gamemode.p12` (password `gamemode`) so updates keep the same signature.
2. Start Shizuku (via ADB, wireless debugging, or root).
3. Open **Game Mode**, tap **Refresh**, and tap **Grant Shizuku** if needed.
4. Choose the game, leave the options you want enabled, and tap **Start Game Mode**.
5. To leave: hold **Volume Up + Volume Down** for about 1 second, then confirm **End Game Mode**.

Shizuku and root are not persistent across reboot. Re-arm them after each boot.

## Failure recovery (ADB)

If the app process is killed while Game Mode is active, the next launch with privilege restores the saved values. Manual recovery:

```bash
adb shell am task lock stop
adb shell settings put secure navigation_mode 2
adb shell settings put secure enabled_accessibility_services app.lawnchair/.LawnchairAccessibilityService
adb shell settings put secure accessibility_enabled 1
```

Adjust the accessibility service list to match the tablet's original value (save it before use, or restore it from Android Settings → Accessibility). The app saves the original value in its private preferences (`orig_a11y_services`, `orig_nav_mode`) and restores it on exit.

Root-side restore:

```bash
adb shell su -c 'echo "0 0" > /proc/mtk_battery_cmd/current_cmd'
adb shell su -c 'echo 1 > /proc/mtk_battery_cmd/en_power_path'
adb shell su -c 'D=$(ls -d /sys/bus/i2c/drivers/fts_ts/*/ | head -n1); echo 0 > ${D}fts_edgepalm_mode; echo 0 > ${D}fts_charger_mode; echo 1 > ${D}fts_esd_mode'
```

## Honest limits and risks

- This is **not** a security boundary. Without Device Owner, a reboot, ADB, or force-stopping the app can still escape the session.
- The Volume Up + Volume Down hold is read passively from the kernel input device (`getevent`); `getevent` does not consume or block input. Single Volume Up/Down presses therefore still reach Android normally. Holding both together may also change media volume or show the volume UI before the exit overlay appears.
- A confirmation overlay requires an enabled AccessibilityService. Game Mode enables its own service via Shizuku for the session and restores the original accessibility service list on exit.
- Bypass charging and FocalTech tuning write kernel driver interfaces. They are device-specific, root/SELinux-gated, and reset on reboot. The app verifies bypass idle current, but you should still watch battery temperature.
- Disabling FocalTech ESD auto-reset removes a recovery mechanism. The app restores it on exit; use the touch-guard checkbox to disable this tuning if touch behaves worse.
- The charging sysfs/proc paths are MediaTek-specific. Other SoCs will simply report "not found".
- Root-only paths have not been verified on this tablet without root; they are documented as device-specific/experimental.
- No warranty. Use at your own risk.

## Project layout

```
app/src/main/java/dev/lun4r/gamemode/
  MainActivity.java              UI, privilege status, game picker
  GameModeService.java           foreground session, pinning, exit confirmation
  TaskOps.java                   launch game, lock/unlock pinned task
  SessionOps.java                save/restore nav, accessibility, bypass, FocalTech
  VolumeComboMonitor.java        physical Volume Up + Down hold detector
  GameAccessibilityService.java  accessibility overlay + key filtering
  Privilege.java                 Shizuku + direct-root command runner
```

## License

MIT. See `LICENSE`.
