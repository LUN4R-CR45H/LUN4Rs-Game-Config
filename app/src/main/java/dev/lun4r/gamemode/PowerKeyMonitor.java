package dev.lun4r.gamemode;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.regex.Pattern;

public final class PowerKeyMonitor {
    private static final String TAG = "GameModePower";
    private static final Pattern POWER_DOWN = Pattern.compile("\\bKEY_POWER\\b.*\\bDOWN\\b");
    private static final long WINDOW_MS = 2200;

    private final Runnable onTriplePress;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Long> downs = new ArrayDeque<>();
    private final Object stateLock = new Object();

    private volatile boolean running;
    private volatile boolean alive;
    private volatile Process process;
    private Thread thread;

    public PowerKeyMonitor(Runnable onTriplePress) {
        this.onTriplePress = onTriplePress;
    }

    public void start() {
        synchronized (stateLock) {
            if (running) {
                return;
            }
            running = true;
            thread = new Thread(this::loop, "power-key-monitor");
            thread.start();
        }
    }

    public void stop() {
        synchronized (stateLock) {
            running = false;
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

    private void loop() {
        while (running) {
            if (!Privilege.isReady()) {
                sleep(700);
                continue;
            }
            String device = findPowerDevice();
            Process p = Privilege.startProcess("getevent -l " + device);
            if (p == null) {
                sleep(1000);
                continue;
            }
            process = p;
            alive = true;
            Log.i(TAG, "monitoring " + device);
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (running && (line = reader.readLine()) != null) {
                    if (POWER_DOWN.matcher(line).find()) {
                        handlePowerDown();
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
                sleep(500);
            }
        }
        alive = false;
    }

    private void handlePowerDown() {
        long now = SystemClock.elapsedRealtime();
        synchronized (downs) {
            downs.addLast(now);
            while (!downs.isEmpty() && now - downs.peekFirst() > WINDOW_MS) {
                downs.removeFirst();
            }
            if (downs.size() >= 3) {
                downs.clear();
                mainHandler.post(onTriplePress);
            }
        }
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
                if (device != null && hasPower && name != null) {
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
