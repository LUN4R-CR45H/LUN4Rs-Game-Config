# Game Mode for Android tablets

A regular APK (no system install, no Device Owner, no account removal) for a guided game session on a rooted/Shizuku-enabled Android tablet.

Built and tested against an **itel P1102GT** (`itel-P1102GT`, Android 15 / API 35, MediaTek MT6789, FocalTech touchscreen).

> **AI-assisted coding:** substantial parts of this app, its scripts, and this README were written with the help of an AI coding assistant under human direction, then reviewed and tested on the target tablet. Treat root-level hardware writes as experimental.

## What it does

- **Guided game session**
  - Pins one selected game in front.
  - Disables Home/Recents, Quick Settings expansion, the back gesture, and status-bar expansion through privileged shell commands.
  - Uses an AccessibilityService as a foreground guard and back-key fallback.
  - Does **not** use Android's system Screen Pinning, so a rhythm-game flick cannot trigger the system "unpin" gesture.
- **Triple Power + confirmation**
  - Monitors the physical power key through `/dev/input/event*` (works with the screen off).
  - Three presses within about 2 seconds wake the tablet and show an **End Game Mode?** dialog.
  - *Keep Playing* returns to the game. *End Game Mode* restores every changed setting.
- **Bypass charging (root)**
  - Uses the MediaTek battery command interface:
    - `/proc/mtk_battery_cmd/current_cmd` → `0 1`
    - `/proc/mtk_battery_cmd/en_power_path` → `1`
  - Runs the tablet from the charger while keeping the battery idle, reducing charge heat during play.
  - Restores the original values on exit, when unplugged, below 20% battery, or above 46°C.
- **FocalTech touch guard (root)**
  - During Game Mode, disables the driver's edge-palm rejection, charger-noise mode, and ESD auto-reset:
    - `fts_edgepalm_mode` → `0`
    - `fts_charger_mode` → `0`
    - `fts_esd_mode` → `0`
  - Restores the original values on exit. Intended to stop rare touch-input drops during multi-touch. Switch it off in the app if you get ghost touches instead.
- **Public, reproducible build**
  - GitHub Actions workflow builds `app-debug.apk` on every push.

## Requirements

- Android 10+ (developed on Android 15).
- [Shizuku](https://shizuku.rikka.app/) installed and running (ADB or root), **or** KernelSU/SuperUser root granted to Game Mode.
- Root is required for **bypass charging** and the **FocalTech touch guard**. Shizuku in shell mode is enough for the kiosk/triple-power features.
- No system partition changes, no Device Owner, no account removal.

## Setup

1. Open the **Actions** tab and download the `game-mode-debug-apk` artifact from the latest build, or build locally:
   ```bash
   gradle assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```
2. Start Shizuku (via ADB, wireless debugging, or root), or grant the app root.
3. Open **Game Mode**, tap **Refresh**, and tap **Grant Shizuku** if needed.
4. Choose the game, leave the options you want enabled, and tap **Start Game Mode**.
5. To leave: triple-press Power, then confirm **End Game Mode**.

Root/Shizuku are not persistent across reboot. Re-arm them after each boot.

## Failure recovery (ADB)

If the app process is killed while Game Mode is active, the next launch with privilege restores the saved originals. Manual recovery:

```bash
adb shell cmd statusbar send-disable-flag none
adb shell settings delete secure back_gesture_inset_scale_left
adb shell settings put secure back_gesture_inset_scale_right 1.0
adb shell settings delete global policy_control
adb shell settings delete secure enabled_accessibility_services
adb shell settings put secure accessibility_enabled 0
```

Root-side restore:

```bash
adb shell su -c 'echo "0 0" > /proc/mtk_battery_cmd/current_cmd'
adb shell su -c 'echo 1 > /proc/mtk_battery_cmd/en_power_path'
adb shell su -c 'D=$(ls -d /sys/bus/i2c/drivers/fts_ts/*/ | head -n1); echo 0 > ${D}fts_edgepalm_mode; echo 0 > ${D}fts_charger_mode; echo 1 > ${D}fts_esd_mode'
```

## Honest limits and risks

- This is **not** a security boundary. Without Device Owner, the power menu, force-stop, or a reboot can still escape the session.
- True Device Owner Lock Task is stronger, but `dpm set-device-owner` requires removing all accounts first on this tablet. That was deliberately avoided.
- Bypass charging and FocalTech tuning write kernel driver interfaces. They are device-specific, root/SELinux-gated, and reset on reboot. The app verifies bypass idle current, but you should still watch battery temperature.
- Disabling FocalTech ESD auto-reset removes a recovery mechanism. The app restores it on exit; use the touch-guard checkbox to disable this tuning if touch behaves worse.
- The charging sysfs/proc paths are MediaTek-specific. Other SoCs will simply report "not found".
- No warranty. Use at your own risk.

## Project layout

```
app/src/main/java/dev/lun4r/gamemode/
  MainActivity.java              UI, privilege status, game picker
  GameModeService.java           foreground session, triple-power wake/confirm
  SessionOps.java                apply/restore kiosk, bypass, FocalTech nodes
  PowerKeyMonitor.java           /dev/input power key parser
  GameAccessibilityService.java  foreground guard + back-key fallback
  ConfirmExitActivity.java       exit confirmation dialog
  Privilege.java                 Shizuku + direct-root command runner
```

## License

MIT. See `LICENSE`.
