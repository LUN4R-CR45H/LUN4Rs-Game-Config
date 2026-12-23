package dev.lun4r.gamemode;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

public final class PowerKeyMonitor {
    private static final String TAG = "GameModePower";
    private static final Pattern KEY_POWER = Pattern.compile("\\bKEY_POWER\\b");
    private static final Pattern DOWN = Pattern.compile("\\bDOWN\\b");
    private static final Pattern UP = Pattern.compile("\\bUP\\b");
    private static final long HOLD_MS = 800;

    private final Runnable onPowerHold;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object stateLock = new Object();
    private final Runnable holdRunnable = () -> fireHold();

    private volatile boolean running;
    private volatile boolean alive;
    private volatile boolean heldTriggered;
    private volatile Process process;
    private Thread thread;
    private long holdToken;

    public PowerKeyMonitor(Runnable onPowerHold) {
        this.onPowerHold = onPowerHold;
    }

    public void start() {
        synchronized (stateLock) {
            if (running) {
                return;
            }
            running = true;
            heldTriggered = false;
            thread = new Thread(this::loop, "power-key-monitor");
            thread.start();
        }
    }

    public void stop() {
        synchronized (stateLock) {
            running = false;
            mainHandler.removeCallbacks(holdRunnable);
            Process p = process;
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
            Thread t = thread;
            if (t != null) {
                t.interrupt();
            }
        }
        alive = false;
    }

    public boolean isAlive() {
        return running && alive;
    }

    public void resetHold() {
        heldTriggered = false;
        holdToken++;
        mainHandler.removeCallbacks(holdRunnable);
    }

    private void loop() {
        while (running) {
            if (!Privilege.isReady()) {
                sleep(500);
                continue;
            }
            String device = findPowerDevice();
            Process p = Privilege.startProcess("getevent -l " + device);
            if (p == null) {
                sleep(800);
                continue;
            }
            process = p;
            alive = true;
            Log.i(TAG, "monitoring power key on " + device);
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (running && (line = reader.readLine()) != null) {
                    if (KEY_POWER.matcher(line).find()) {
                        if (DOWN.matcher(line).find()) {
                            onPowerDown();
                        } else if (UP.matcher(line).find()) {
                            onPowerUp();
                        }
                    }
                }
            } catch (Throwable t) {
                if (running) {
                    Log.w(TAG, "getevent stream ended", t);
                }
            } finally {
                alive = false;
                process = null;
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
            if (running) {
                sleep(400);
            }
        }
        alive = false;
    }

    private void onPowerDown() {
        if (heldTriggered) {
            return;
        }
        final long token = ++holdToken;
        mainHandler.removeCallbacks(holdRunnable);
        mainHandler.postAtTime(() -> {
            if (running && !heldTriggered && token == holdToken) {
                fireHold();
            }
        }, SystemClock.uptimeMillis() + HOLD_MS);
    }

    private void onPowerUp() {
        holdToken++;
        mainHandler.removeCallbacks(holdRunnable);
        heldTriggered = false;
    }

    private void fireHold() {
        if (heldTriggered) {
            return;
        }
        heldTriggered = true;
        Log.i(TAG, "power key held");
        mainHandler.post(onPowerHold);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private String findPowerDevice() {
        Privilege.Result result = Privilege.run("getevent -lp 2>/dev/null", 3500);
        if (result.stdout.isEmpty()) {
            return "/dev/input/event1";
        }
        String bestDevice = null;
        int bestScore = Integer.MIN_VALUE;
        String device = null;
        String name = "";
        boolean hasPower = false;

        String[] lines = result.stdout.split("\\r?\\n");
        for (int i = 0; i <= lines.length; i++) {
            String line = i < lines.length ? lines[i] : "add device 999: /dev/input/event999";
            if (line.startsWith("add device")) {
                if (device != null && hasPower) {
                    int score = score(name);
                    if (score > bestScore) {
                        bestScore = score;
                        bestDevice = device;
                    }
                }
                int colon = line.indexOf(':');
                device = colon >= 0 ? line.substring(colon + 1).trim() : null;
                name = "";
                hasPower = false;
            } else if (line.contains("name:")) {
                name = line.substring(line.indexOf("name:") + 5).trim();
            } else if (line.contains("KEY_POWER")) {
                hasPower = true;
            }
        }
        if (bestDevice == null) {
            Log.w(TAG, "KEY_POWER device not found, using /dev/input/event1");
            return "/dev/input/event1";
        }
        return bestDevice;
    }

    private static int score(String name) {
        String low = name == null ? "" : name.toLowerCase(Locale.US);
        if (low.contains("tpd") || low.contains("touch") || low.contains("pen")
                || low.contains("sar") || low.contains("headset") || low.contains("jack")) {
            return -100;
        }
        int score = 10;
        if (low.contains("pmic")) {
            score += 20;
        }
        if (low.contains("key")) {
            score += 10;
        }
        if (low.contains("kpd")) {
            score += 5;
        }
        return score;
    }
}
