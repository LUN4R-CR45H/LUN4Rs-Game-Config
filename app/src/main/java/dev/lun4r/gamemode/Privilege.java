package dev.lun4r.gamemode;

import android.content.pm.PackageManager;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

public final class Privilege {
    private static final String TAG = "GameModePrivilege";

    public static final int MODE_NONE = 0;
    public static final int MODE_SHIZUKU = 1;
    public static final int MODE_ROOT = 2;

    private static volatile int mode = MODE_NONE;
    private static volatile int uid = -1;
    private static volatile String suPath = "su";

    private Privilege() {
    }

    public static final class Result {
        public final int exitCode;
        public final String stdout;
        public final String stderr;

        public Result(int exitCode, String stdout, String stderr) {
            this.exitCode = exitCode;
            this.stdout = stdout == null ? "" : stdout;
            this.stderr = stderr == null ? "" : stderr;
        }

        public boolean ok() {
            return exitCode == 0;
        }

        @Override
        public String toString() {
            return "exit=" + exitCode + " out=" + stdout + " err=" + stderr;
        }
    }

    public static synchronized void refresh() {
        // Prefer direct root over shell-UID Shizuku so root-only hardware controls work.
        try {
            Result which = execLocal(new String[]{"sh", "-c", "command -v su"}, 1500);
            String path = which.stdout.trim();
            if (!path.isEmpty() && which.exitCode == 0) {
                Result root = execLocal(new String[]{path, "-c", "id -u"}, 3000);
                if (root.exitCode == 0 && "0".equals(root.stdout.trim())) {
                    suPath = path;
                    uid = 0;
                    mode = MODE_ROOT;
                    return;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "root probe failed", t);
        }

        try {
            if (Shizuku.pingBinder()) {
                if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    // KernelSU/temp-root may expose su only to the shell domain.
                    // Shizuku runs as shell, so probe su through it as well.
                    Result root = runShizuku(new String[]{"/system/bin/su", "-c", "id -u"}, 3500);
                    if (root.exitCode == 0 && "0".equals(root.stdout.trim())) {
                        uid = 0;
                    } else {
                        uid = Shizuku.getUid();
                    }
                    mode = MODE_SHIZUKU;
                    return;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "Shizuku probe failed", t);
        }

        mode = MODE_NONE;
        uid = -1;
    }

    public static int mode() {
        return mode;
    }

    public static int uid() {
        return uid;
    }

    public static boolean isReady() {
        return mode != MODE_NONE;
    }

    public static boolean isRoot() {
        return uid == 0;
    }

    public static boolean isShizukuRoot() {
        return mode == MODE_SHIZUKU && uid == 0;
    }

    public static boolean shizukuAlive() {
        try {
            return Shizuku.pingBinder();
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean shizukuGranted() {
        try {
            return Shizuku.pingBinder()
                    && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void requestShizuku(int requestCode) {
        try {
            Shizuku.requestPermission(requestCode);
        } catch (Throwable t) {
            Log.w(TAG, "requestPermission failed", t);
        }
    }

    public static boolean shouldShowShizukuRationale() {
        try {
            return Shizuku.pingBinder() && Shizuku.shouldShowRequestPermissionRationale();
        } catch (Throwable t) {
            return false;
        }
    }

    public static String label() {
        if (mode == MODE_NONE) {
            return "Not ready";
        }
        if (uid == 0) {
            return mode == MODE_SHIZUKU ? "Root ready (via Shizuku)" : "Root ready (direct)";
        }
        if (mode == MODE_SHIZUKU) {
            return "Shizuku ready (uid " + uid + ")";
        }
        return "Privilege ready";
    }

    public static String detail() {
        if (mode == MODE_NONE) {
            if (shizukuAlive()) {
                return "Shizuku is running, but this app does not have permission yet.";
            }
            return "Start Shizuku (ADB/root), then tap Refresh.";
        }
        if (uid == 0) {
            return "Screen pinning, bypass charging, and the FocalTech touch guard are available.";
        }
        return "Screen pinning and the volume-key hold exit work with Shizuku shell access. "
                + "Bypass charging and FocalTech guard need root.";
    }

    public static Result run(String command) {
        return run(command, 5000);
    }

    public static Result run(String command, long timeoutMs) {
        int currentMode = mode;
        if (currentMode == MODE_NONE) {
            return new Result(127, "", "no privilege");
        }
        try {
            Process process;
            if (currentMode == MODE_ROOT) {
                process = new ProcessBuilder(suPath, "-c", command).start();
            } else if (uid == 0) {
                process = Shizuku.newProcess(
                        new String[]{"/system/bin/su", "-c", command}, null, null);
            } else {
                process = Shizuku.newProcess(new String[]{"/system/bin/sh", "-c", command}, null, null);
            }
            return collect(process, timeoutMs, command);
        } catch (Throwable t) {
            Log.w(TAG, "run failed: " + command, t);
            return new Result(1, "", String.valueOf(t));
        }
    }

    public static Process startProcess(String command) {
        int currentMode = mode;
        if (currentMode == MODE_NONE) {
            return null;
        }
        try {
            if (currentMode == MODE_ROOT) {
                return new ProcessBuilder(suPath, "-c", command).redirectErrorStream(true).start();
            }
            if (uid == 0) {
                return Shizuku.newProcess(
                        new String[]{"/system/bin/su", "-c", command}, null, null);
            }
            return Shizuku.newProcess(new String[]{"/system/bin/sh", "-c", command}, null, null);
        } catch (Throwable t) {
            Log.w(TAG, "startProcess failed: " + command, t);
            return null;
        }
    }

    private static Result runShizuku(String[] command, long timeoutMs) {
        try {
            Process process = Shizuku.newProcess(command, null, null);
            return collect(process, timeoutMs, String.join(" ", command));
        } catch (Throwable t) {
            return new Result(1, "", String.valueOf(t));
        }
    }

    public static Result execLocal(String[] command, long timeoutMs) {
        try {
            Process process = new ProcessBuilder(command).start();
            return collect(process, timeoutMs, String.join(" ", command));
        } catch (Throwable t) {
            return new Result(1, "", String.valueOf(t));
        }
    }

    private static Result collect(Process process, long timeoutMs, String command) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        Thread tOut = new Thread(() -> drain(process.getInputStream(), out), "priv-out");
        Thread tErr = new Thread(() -> drain(process.getErrorStream(), err), "priv-err");
        tOut.start();
        tErr.start();

        final int[] exit = {-1};
        final Throwable[] error = {null};
        Thread waiter = new Thread(() -> {
            try {
                exit[0] = process.waitFor();
            } catch (Throwable t) {
                error[0] = t;
            }
        }, "priv-wait");
        waiter.start();
        try {
            waiter.join(timeoutMs);
            if (waiter.isAlive()) {
                process.destroy();
                waiter.join(500);
                Log.w(TAG, "timeout (" + timeoutMs + "ms): " + command);
                return new Result(124, new String(out.toByteArray(), StandardCharsets.UTF_8),
                        "timeout: " + new String(err.toByteArray(), StandardCharsets.UTF_8));
            }
            tOut.join(500);
            tErr.join(500);
            String stdout = new String(out.toByteArray(), StandardCharsets.UTF_8);
            String stderr = new String(err.toByteArray(), StandardCharsets.UTF_8);
            if (error[0] != null) {
                return new Result(1, stdout, String.valueOf(error[0]));
            }
            if (exit[0] != 0) {
                Log.w(TAG, "command failed (" + exit[0] + "): " + command + " :: " + stderr);
            }
            return new Result(exit[0], stdout, stderr);
        } catch (Throwable t) {
            try {
                process.destroy();
            } catch (Throwable ignored) {
            }
            return new Result(1, new String(out.toByteArray(), StandardCharsets.UTF_8), String.valueOf(t));
        }
    }

    private static void drain(InputStream in, ByteArrayOutputStream out) {
        byte[] buffer = new byte[4096];
        int total = 0;
        try {
            int n;
            while ((n = in.read(buffer)) > 0) {
                if (total < 131072) {
                    out.write(buffer, 0, n);
                    total += n;
                }
            }
        } catch (IOException ignored) {
        }
    }
}
