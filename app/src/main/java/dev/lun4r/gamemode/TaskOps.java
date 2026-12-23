package dev.lun4r.gamemode;

import android.util.Log;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class TaskOps {
    private static final String TAG = "GameModeTasks";
    private static final Pattern TASK_ID = Pattern.compile("#(\\d+)");
    private static final Pattern FOCUS_PACKAGE = Pattern.compile("u\\d+\\s+([A-Za-z0-9_.]+)/");

    private TaskOps() {
    }

    public static boolean launchGame(String component) {
        return startActivity(component);
    }

    public static boolean startActivity(String component) {
        if (component == null || component.isEmpty()) {
            return false;
        }
        Privilege.Result r = Privilege.run("am start -n " + quote(component), 4000);
        if (!r.ok()) {
            Log.w(TAG, "launch failed: " + r);
            return false;
        }
        String combined = r.stdout + r.stderr;
        if (combined.contains("Error:") || combined.contains("Exception")) {
            Log.w(TAG, "launch error: " + combined);
            return false;
        }
        return true;
    }

    public static String foregroundPackage() {
        Privilege.Result r = Privilege.run(
                "dumpsys window 2>/dev/null | grep -m1 mCurrentFocus", 2500);
        Matcher m = FOCUS_PACKAGE.matcher(r.stdout);
        if (m.find()) {
            return m.group(1);
        }
        return "";
    }

    public static boolean waitForForeground(String pkg, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            String current = foregroundPackage();
            if (pkg.equals(current)) {
                return true;
            }
            sleep(150);
        }
        return false;
    }

    public static int findTaskId(String pkg) {
        Privilege.Result r = Privilege.run(
                "dumpsys activity activities 2>/dev/null | grep 'Task{' | grep -F " + quote(pkg)
                        + " | head -n1", 3500);
        Matcher m = TASK_ID.matcher(r.stdout);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    public static String lockState() {
        Privilege.Result r = Privilege.run(
                "dumpsys activity 2>/dev/null | grep -m1 mLockTaskModeState=", 3000);
        int index = r.stdout.indexOf("mLockTaskModeState=");
        if (index < 0) {
            return "";
        }
        String rest = r.stdout.substring(index + "mLockTaskModeState=".length()).trim();
        int end = rest.indexOf('\n');
        if (end >= 0) {
            rest = rest.substring(0, end);
        }
        return rest.trim();
    }

    public static boolean isPinned() {
        return "PINNED".equals(lockState());
    }

    public static boolean pinGame(String pkg) {
        int taskId = findTaskId(pkg);
        if (taskId < 0) {
            Log.w(TAG, "task not found for " + pkg);
            return false;
        }
        Privilege.Result r = Privilege.run("am task lock " + taskId, 4000);
        if (!r.ok()) {
            Log.w(TAG, "task lock failed: " + r);
        }
        long deadline = System.currentTimeMillis() + 2500;
        while (System.currentTimeMillis() < deadline) {
            if (isPinned()) {
                return true;
            }
            sleep(150);
        }
        Log.w(TAG, "pin not confirmed for " + pkg + " state=" + lockState());
        return false;
    }

    public static boolean ensurePinned(String pkg, String component) {
        if (isPinned()) {
            return true;
        }
        if (!pkg.equals(foregroundPackage())) {
            if (!launchGame(component)) {
                return false;
            }
            if (!waitForForeground(pkg, 5000)) {
                return false;
            }
        }
        return pinGame(pkg);
    }

    public static boolean unpin() {
        if (!Privilege.isReady()) {
            return false;
        }
        if (!isPinned()) {
            return true;
        }
        Privilege.run("am task lock stop", 4000);
        long deadline = System.currentTimeMillis() + 2500;
        while (System.currentTimeMillis() < deadline) {
            if (!isPinned()) {
                return true;
            }
            sleep(150);
        }
        Privilege.run("am task lock stop", 4000);
        sleep(200);
        return !isPinned();
    }

    public static boolean isGameForeground(String pkg) {
        return pkg.equals(foregroundPackage());
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private static String quote(String value) {
        if (value == null) {
            return "''";
        }
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
