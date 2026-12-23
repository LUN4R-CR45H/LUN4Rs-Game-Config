package dev.lun4r.gamemode;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class SessionOps {
    private static final String TAG = "GameModeSession";
    private static final String FTS_GLOB = "/sys/bus/i2c/drivers/fts_ts/*/";

    private SessionOps() {
    }

    public static synchronized boolean apply(Context context, String pkg,
                                             boolean autoBypass, boolean touchGuard) {
        if (!Privilege.isReady()) {
            return false;
        }
        SharedPreferences sp = Prefs.sp(context);
        SharedPreferences.Editor e = sp.edit();

        String sb = Privilege.run(
                "dumpsys statusbar 2>/dev/null | grep -m1 mDisabled1= | tr -d ' '", 2500).stdout.trim();
        if (!sb.startsWith("mDisabled1=")) {
            sb = "mDisabled1=0x0";
        }
        e.putString(Prefs.ORIG_SB1, sb);
        e.putString(Prefs.ORIG_POLICY, settingGet("global", "policy_control"));
        e.putString(Prefs.ORIG_A11Y_SERVICES, settingGet("secure", "enabled_accessibility_services"));
        e.putString(Prefs.ORIG_A11Y_ENABLED, settingGet("secure", "accessibility_enabled"));
        e.putString(Prefs.ORIG_BACK_LEFT, settingGet("secure", "back_gesture_inset_scale_left"));
        e.putString(Prefs.ORIG_BACK_RIGHT, settingGet("secure", "back_gesture_inset_scale_right"));
        e.putBoolean(Prefs.PENDING_RESTORE, true);
        e.putBoolean(Prefs.APPLIED, true);
        e.putBoolean(Prefs.BYPASS_ACTIVE, false);
        e.putBoolean(Prefs.TOUCH_GUARD_APPLIED, false);
        e.commit();

        applyKiosk(context, pkg);

        String touch = touchGuard ? applyTouchGuard(context) : "Touch guard: off";
        String bypass = autoBypass ? applyBypass(context) : "Bypass: off";
        String summary = "Kiosk active. " + touch + ". " + bypass + ".";
        Prefs.setStatus(context, summary);
        return true;
    }

    public static synchronized void restore(Context context) {
        if (!Prefs.bool(context, Prefs.PENDING_RESTORE, false)) {
            return;
        }
        if (!Privilege.isReady()) {
            Prefs.setStatus(context, "Restore pending: privilege unavailable");
            return;
        }
        restoreKiosk(context);
        restoreTouchGuard(context);
        restoreBypass(context);
        SharedPreferences.Editor e = Prefs.sp(context).edit();
        e.putBoolean(Prefs.PENDING_RESTORE, false);
        e.putBoolean(Prefs.APPLIED, false);
        e.putBoolean(Prefs.ACTIVE, false);
        e.apply();
    }

    public static synchronized void recoverIfPending(Context context) {
        if (Prefs.bool(context, Prefs.PENDING_RESTORE, false) && !Prefs.isActive(context)) {
            Privilege.refresh();
            if (Privilege.isReady()) {
                restore(context);
                Prefs.setStatus(context, "Recovered previous session settings.");
            }
        }
    }

    public static synchronized String applyBypass(Context context) {
        if (!Privilege.isRoot()) {
            return "Bypass: root required";
        }
        BatteryInfo b = BatteryInfo.read(context);
        if (!b.isPlugged()) {
            return "Bypass: waiting for charger";
        }
        if (b.level >= 0 && b.level < 30) {
            return "Bypass: battery below 30%";
        }
        if (b.tempTenths > 450) {
            return "Bypass: battery above 45°C";
        }
        Privilege.Result exists = Privilege.run(
                "[ -d /proc/mtk_battery_cmd ] && echo yes || echo no", 1500);
        if (!"yes".equals(exists.stdout.trim())) {
            return "Bypass: MediaTek battery node not found";
        }
        String cmd = "P=/proc/mtk_battery_cmd; "
                + "echo OLD=$(cat $P/current_cmd 2>/dev/null); "
                + "echo OLDP=$(cat $P/en_power_path 2>/dev/null); "
                + "echo 1 > $P/en_power_path 2>/dev/null; "
                + "echo '0 1' > $P/current_cmd 2>/dev/null; "
                + "sleep 1; "
                + "echo NEW=$(cat $P/current_cmd 2>/dev/null); "
                + "echo NEWP=$(cat $P/en_power_path 2>/dev/null); "
                + "echo STAT=$(cat /sys/class/power_supply/battery/status 2>/dev/null); "
                + "echo CUR=$(cat /sys/class/power_supply/battery/current_now 2>/dev/null)";
        Privilege.Result r = Privilege.run(cmd, 7000);
        Map<String, String> kv = parseKv(r.stdout);
        String old = kv.get("OLD");
        String oldPath = kv.get("OLDP");
        String now = kv.get("NEW");
        String nowPath = kv.get("NEWP");
        String stat = kv.get("STAT");
        boolean success = now != null && "0 1".equals(now.replaceAll("\\s+", " ").trim())
                && "1".equals(nowPath)
                && stat != null && !"Charging".equalsIgnoreCase(stat.trim());
        if (!success) {
            String fallbackCur = safeModeValue(old, "0 0");
            String fallbackPath = "1".equals(oldPath) || "0".equals(oldPath) ? oldPath : "1";
            Privilege.run("P=/proc/mtk_battery_cmd; [ -d $P ] && { echo '"
                    + fallbackCur + "' > $P/current_cmd; echo '" + fallbackPath
                    + "' > $P/en_power_path; }", 3000);
            Log.w(TAG, "bypass failed: " + r);
            return "Bypass: write failed (root/SELinux or charger rejected it)";
        }
        SharedPreferences.Editor e = Prefs.sp(context).edit();
        e.putString(Prefs.ORIG_CURRENT_CMD, safeModeValue(old, "0 0"));
        e.putString(Prefs.ORIG_EN_POWER_PATH, "1".equals(oldPath) || "0".equals(oldPath) ? oldPath : "1");
        e.putBoolean(Prefs.BYPASS_ACTIVE, true);
        e.apply();
        return "Bypass: active (battery idle)";
    }

    public static synchronized void verifyBypass(Context context) {
        if (!Prefs.bool(context, Prefs.BYPASS_ACTIVE, false) || !Privilege.isRoot()) {
            return;
        }
        Privilege.Result r = Privilege.run(
                "cat /proc/mtk_battery_cmd/current_cmd 2>/dev/null; "
                        + "cat /proc/mtk_battery_cmd/en_power_path 2>/dev/null; "
                        + "cat /sys/class/power_supply/battery/status 2>/dev/null", 2500);
        String[] lines = r.stdout.trim().split("\\r?\\n");
        boolean ok = lines.length >= 3
                && "0 1".equals(lines[0].replaceAll("\\s+", " ").trim())
                && "1".equals(lines[1].trim())
                && !"Charging".equalsIgnoreCase(lines[2].trim());
        if (!ok) {
            Privilege.run("P=/proc/mtk_battery_cmd; echo 1 > $P/en_power_path; "
                    + "echo '0 1' > $P/current_cmd", 2500);
        }
    }

    public static synchronized void restoreBypass(Context context) {
        if (!Prefs.bool(context, Prefs.BYPASS_ACTIVE, false)) {
            return;
        }
        if (Privilege.isReady()) {
            String current = safeModeValue(Prefs.str(context, Prefs.ORIG_CURRENT_CMD, "0 0"), "0 0");
            String path = Prefs.str(context, Prefs.ORIG_EN_POWER_PATH, "1");
            if (!"0".equals(path) && !"1".equals(path)) {
                path = "1";
            }
            Privilege.run("P=/proc/mtk_battery_cmd; [ -d $P ] && { echo '"
                    + current + "' > $P/current_cmd; echo '" + path
                    + "' > $P/en_power_path; }", 4000);
        }
        Prefs.sp(context).edit().putBoolean(Prefs.BYPASS_ACTIVE, false).apply();
    }

    private static void applyKiosk(Context context, String pkg) {
        String component = context.getPackageName() + "/" + GameAccessibilityService.class.getName();
        String original = Prefs.str(context, Prefs.ORIG_A11Y_SERVICES, "null");
        String merged = component;
        if (original != null && !original.isEmpty() && !"null".equals(original)) {
            merged = original.contains(component) ? original : original + ":" + component;
        }
        String cmd = "cmd statusbar send-disable-flag home recents statusbar-expansion search; "
                + "settings put secure back_gesture_inset_scale_left 0.0; "
                + "settings put secure back_gesture_inset_scale_right 0.0; "
                + "settings put global policy_control " + quote("immersive.full=" + pkg) + "; "
                + "settings put secure enabled_accessibility_services " + quote(merged) + "; "
                + "settings put secure accessibility_enabled 1";
        Privilege.Result r = Privilege.run(cmd, 7000);
        if (!r.ok()) {
            Log.w(TAG, "kiosk apply: " + r);
        }
    }

    private static void restoreKiosk(Context context) {
        String sb = Prefs.str(context, Prefs.ORIG_SB1, "mDisabled1=0x0");
        String tokens = sbTokens(sb);
        StringBuilder cmd = new StringBuilder();
        cmd.append("cmd statusbar send-disable-flag none; ");
        if (!tokens.isEmpty()) {
            cmd.append("cmd statusbar send-disable-flag ").append(tokens).append("; ");
        }
        String policy = Prefs.str(context, Prefs.ORIG_POLICY, "null");
        if (policy == null || policy.isEmpty() || "null".equals(policy)) {
            cmd.append("settings delete global policy_control; ");
        } else {
            cmd.append("settings put global policy_control ").append(quote(policy)).append("; ");
        }
        appendRestoreSetting(cmd, "secure", "back_gesture_inset_scale_left",
                Prefs.str(context, Prefs.ORIG_BACK_LEFT, "null"));
        appendRestoreSetting(cmd, "secure", "back_gesture_inset_scale_right",
                Prefs.str(context, Prefs.ORIG_BACK_RIGHT, "1.0"));
        String a11y = Prefs.str(context, Prefs.ORIG_A11Y_SERVICES, "null");
        if (a11y == null || a11y.isEmpty() || "null".equals(a11y)) {
            cmd.append("settings delete secure enabled_accessibility_services; ");
        } else {
            cmd.append("settings put secure enabled_accessibility_services ").append(quote(a11y)).append("; ");
        }
        String enabled = Prefs.str(context, Prefs.ORIG_A11Y_ENABLED, "0");
        if ("0".equals(enabled) || "1".equals(enabled)) {
            cmd.append("settings put secure accessibility_enabled ").append(enabled).append("; ");
        }
        Privilege.run(cmd.toString(), 9000);
    }

    private static String applyTouchGuard(Context context) {
        if (!Privilege.isRoot()) {
            return "Touch guard: root required";
        }
        Privilege.Result dirResult = Privilege.run(
                "ls -d " + FTS_GLOB + " 2>/dev/null | head -n1", 2000);
        String dir = dirResult.stdout.trim();
        if (dir.isEmpty()) {
            return "Touch guard: FocalTech node not found";
        }
        if (!dir.startsWith("/sys/bus/i2c/drivers/fts_ts/")) {
            return "Touch guard: unexpected path";
        }
        String readCmd = "D=" + quote(dir) + "; "
                + "for f in fts_edgepalm_mode fts_charger_mode fts_esd_mode; do "
                + "echo \"@@$f\"; cat \"$D$f\" 2>/dev/null; echo; done";
        Privilege.Result read = Privilege.run(readCmd, 3000);
        Map<String, String> sections = parseSections(read.stdout);
        String edge = parseMode(sections.get("fts_edgepalm_mode"), true);
        String charger = parseMode(sections.get("fts_charger_mode"), true);
        String esd = parseMode(sections.get("fts_esd_mode"), false);

        if (edge == null && charger == null && esd == null) {
            return "Touch guard: denied (root/SELinux)";
        }
        SharedPreferences.Editor e = Prefs.sp(context).edit();
        e.putString(Prefs.FTS_DIR, dir);
        if (edge != null) {
            e.putString(Prefs.ORIG_EDGEPALM, edge);
        }
        if (charger != null) {
            e.putString(Prefs.ORIG_CHARGER, charger);
        }
        if (esd != null) {
            e.putString(Prefs.ORIG_ESD, esd);
        }
        e.commit();

        StringBuilder cmd = new StringBuilder();
        if (edge != null) {
            cmd.append("echo 0 > ").append(quote(dir + "fts_edgepalm_mode")).append("; ");
        }
        if (charger != null) {
            cmd.append("echo 0 > ").append(quote(dir + "fts_charger_mode")).append("; ");
        }
        if (esd != null) {
            cmd.append("echo 0 > ").append(quote(dir + "fts_esd_mode")).append("; ");
        }
        Privilege.run(cmd.toString(), 3000);

        String verifyCmd = "D=" + quote(dir) + "; "
                + "for f in fts_edgepalm_mode fts_charger_mode fts_esd_mode; do "
                + "echo \"@@$f\"; cat \"$D$f\" 2>/dev/null; echo; done";
        Map<String, String> after = parseSections(Privilege.run(verifyCmd, 2500).stdout);
        boolean any = isZero(parseMode(after.get("fts_edgepalm_mode"), true))
                || isZero(parseMode(after.get("fts_charger_mode"), true))
                || isZero(parseMode(after.get("fts_esd_mode"), false));
        e = Prefs.sp(context).edit();
        e.putBoolean(Prefs.TOUCH_GUARD_APPLIED, true);
        e.apply();
        int count = (edge != null ? 1 : 0) + (charger != null ? 1 : 0) + (esd != null ? 1 : 0);
        return "Touch guard: " + (any ? "applied (" + count + " nodes)" : "write unverified");
    }

    private static void restoreTouchGuard(Context context) {
        if (!Prefs.bool(context, Prefs.TOUCH_GUARD_APPLIED, false)) {
            return;
        }
        String dir = Prefs.str(context, Prefs.FTS_DIR, "");
        if (dir != null && dir.startsWith("/sys/") && Privilege.isReady()) {
            StringBuilder cmd = new StringBuilder();
            appendNodeRestore(cmd, dir, "fts_edgepalm_mode", Prefs.str(context, Prefs.ORIG_EDGEPALM, ""));
            appendNodeRestore(cmd, dir, "fts_charger_mode", Prefs.str(context, Prefs.ORIG_CHARGER, ""));
            appendNodeRestore(cmd, dir, "fts_esd_mode", Prefs.str(context, Prefs.ORIG_ESD, ""));
            if (cmd.length() > 0) {
                Privilege.run(cmd.toString(), 3000);
            }
        }
        Prefs.sp(context).edit().putBoolean(Prefs.TOUCH_GUARD_APPLIED, false).apply();
    }

    private static void appendNodeRestore(StringBuilder cmd, String dir, String node, String value) {
        if (value != null && value.matches("[0-9]{1,2}")) {
            cmd.append("echo ").append(value).append(" > ")
                    .append(quote(dir + node)).append("; ");
        }
    }

    private static String settingGet(String namespace, String key) {
        Privilege.Result r = Privilege.run("settings get " + namespace + " " + key, 2500);
        String value = r.stdout.trim();
        return value.isEmpty() ? "null" : value;
    }

    private static void appendRestoreSetting(StringBuilder cmd, String namespace, String key, String value) {
        if (value == null || value.isEmpty() || "null".equals(value)) {
            cmd.append("settings delete ").append(namespace).append(" ").append(key).append("; ");
        } else {
            cmd.append("settings put ").append(namespace).append(" ").append(key).append(" ")
                    .append(quote(value)).append("; ");
        }
    }

    private static String sbTokens(String raw) {
        String value = raw == null ? "" : raw.trim();
        int index = value.indexOf("0x");
        if (index < 0) {
            return "";
        }
        value = value.substring(index + 2);
        int end = 0;
        while (end < value.length() && Character.digit(value.charAt(end), 16) >= 0) {
            end++;
        }
        if (end == 0) {
            return "";
        }
        long bits;
        try {
            bits = Long.parseLong(value.substring(0, end), 16);
        } catch (Throwable t) {
            return "";
        }
        if (bits == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        appendToken(sb, bits, 0x10000L, "statusbar-expansion");
        appendToken(sb, bits, 0x200000L, "home");
        appendToken(sb, bits, 0x100000L, "system-icons");
        appendToken(sb, bits, 0x800000L, "clock");
        appendToken(sb, bits, 0x1000000L, "recents");
        appendToken(sb, bits, 0x2000000L, "search");
        return sb.toString().trim();
    }

    private static void appendToken(StringBuilder sb, long bits, long flag, String token) {
        if ((bits & flag) != 0) {
            sb.append(token).append(' ');
        }
    }

    private static Map<String, String> parseKv(String text) {
        Map<String, String> map = new HashMap<>();
        if (text == null) {
            return map;
        }
        for (String line : text.split("\\r?\\n")) {
            int eq = line.indexOf('=');
            if (eq > 0) {
                map.put(line.substring(0, eq).trim(), line.substring(eq + 1).trim());
            }
        }
        return map;
    }

    private static Map<String, String> parseSections(String text) {
        Map<String, String> map = new HashMap<>();
        if (text == null) {
            return map;
        }
        String current = null;
        StringBuilder body = new StringBuilder();
        for (String line : text.split("\\r?\\n", -1)) {
            if (line.startsWith("@@")) {
                if (current != null) {
                    map.put(current, body.toString());
                }
                current = line.substring(2).trim();
                body.setLength(0);
            } else if (current != null) {
                body.append(line).append('\n');
            }
        }
        if (current != null) {
            map.put(current, body.toString());
        }
        return map;
    }

    private static String parseMode(String section, boolean hasNumber) {
        if (section == null || section.trim().isEmpty()) {
            return null;
        }
        if (hasNumber) {
            Matcher m = Pattern.compile("(?:value|val)\\s*:\\s*(\\d+)",
                    Pattern.CASE_INSENSITIVE).matcher(section);
            if (m.find()) {
                return m.group(1);
            }
        }
        String low = section.toLowerCase(java.util.Locale.US);
        if (low.contains("mode:on") || low.contains("mode: on")
                || low.contains("check: on") || low.contains("check:on")
                || low.contains(": enable") || low.contains(": enabled")) {
            return "1";
        }
        if (low.contains("mode:off") || low.contains("mode: off")
                || low.contains("check: off") || low.contains("check:off")
                || low.contains(": disable") || low.contains(": disabled")) {
            return "0";
        }
        Matcher m = Pattern.compile("^\\s*(\\d+)\\s*$", Pattern.MULTILINE).matcher(section);
        if (m.find()) {
            return m.group(1);
        }
        return null;
    }

    private static boolean isZero(String value) {
        return "0".equals(value);
    }

    private static String safeModeValue(String value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String v = value.replaceAll("\\s+", " ").trim();
        if (v.matches("[0-9]{1,3}( [0-9]{1,3}){0,2}")) {
            return v;
        }
        return fallback;
    }

    private static String quote(String value) {
        if (value == null) {
            return "''";
        }
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
