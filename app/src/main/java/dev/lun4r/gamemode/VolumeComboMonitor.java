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

public final class VolumeComboMonitor {
    private static final String TAG = "GameModeVolume";
    private static final Pattern VOLUME_UP = Pattern.compile("\\bKEY_VOLUMEUP\\b");
    private static final Pattern VOLUME_DOWN = Pattern.compile("\\bKEY_VOLUMEDOWN\\b");
    private static final Pattern DOWN = Pattern.compile("\\bDOWN\\b");
    private static final Pattern UP = Pattern.compile("\\bUP\\b");
    private static final long HOLD_MS = 800;

    private final Runnable onComboHold;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable comboRunnable = () -> {
        comboPending = false;
        comboTriggered = true;
        Log.i(TAG, "Volume Up + Down held");
        mainHandler.post(onComboHold);
    };

    private volatile boolean running;
    private volatile boolean alive;
    private volatile boolean volumeUpDown;
    private volatile boolean volumeDownDown;
    private volatile boolean comboTriggered;
    private volatile boolean comboPending;
    private volatile Process process;
    private Thread thread;
    private long comboToken;

    public VolumeComboMonitor(Runnable onComboHold) {
        this.onComboHold = onComboHold;
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        thread = new Thread(this::loop, "volume-combo-monitor");
        thread.start();
    }

    public void stop() {
        running = false;
        mainHandler.removeCallbacks(comboRunnable);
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
        alive = false;
    }

    public boolean isAlive() {
        return running && alive;
    }

    private void loop() {
        while (running) {
            if (!Privilege.isReady()) {
                sleep(500);
                continue;
            }
            String device = findVolumeDevice();
            Process p = Privilege.startProcess("getevent -l " + device);
            if (p == null) {
                sleep(800);
                continue;
            }
            process = p;
            alive = true;
            Log.i(TAG, "monitoring volume keys on " + device);
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while (running && (line = reader.readLine()) != null) {
                    if (VOLUME_UP.matcher(line).find()) {
                        handleKey(true, line);
                    } else if (VOLUME_DOWN.matcher(line).find()) {
                        handleKey(false, line);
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

    private void handleKey(boolean up, String line) {
        boolean down = DOWN.matcher(line).find();
        boolean release = UP.matcher(line).find();
        if (!down && !release) {
            return;
        }
        if (up) {
            volumeUpDown = down && !release;
        } else {
            volumeDownDown = down && !release;
        }
        if (volumeUpDown && volumeDownDown) {
            if (!comboTriggered && !comboPending) {
                comboPending = true;
                final long token = ++comboToken;
                mainHandler.postAtTime(() -> {
                    if (running && token == comboToken && comboPending && !comboTriggered
                            && volumeUpDown && volumeDownDown) {
                        comboRunnable.run();
                    }
                }, SystemClock.uptimeMillis() + HOLD_MS);
            }
        } else {
            comboPending = false;
            comboToken++;
            mainHandler.removeCallbacks(comboRunnable);
            if (!volumeUpDown && !volumeDownDown) {
                comboTriggered = false;
            }
        }
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private String findVolumeDevice() {
        Privilege.Result result = Privilege.run("getevent -lp 2>/dev/null", 3500);
        if (result.stdout.isEmpty()) {
            return "/dev/input/event1";
        }
        String bestDevice = null;
        int bestScore = Integer.MIN_VALUE;
        String device = null;
        String name = "";
        boolean hasVolumeUp = false;
        boolean hasVolumeDown = false;

        String[] lines = result.stdout.split("\\r?\\n");
        for (int i = 0; i <= lines.length; i++) {
            String line = i < lines.length ? lines[i] : "add device 999: /dev/input/event999";
            if (line.startsWith("add device")) {
                if (device != null && hasVolumeUp && hasVolumeDown) {
                    int score = score(name);
                    if (score > bestScore) {
                        bestScore = score;
                        bestDevice = device;
                    }
                }
                int colon = line.indexOf(':');
                device = colon >= 0 ? line.substring(colon + 1).trim() : null;
                name = "";
                hasVolumeUp = false;
                hasVolumeDown = false;
            } else if (line.contains("name:")) {
                name = line.substring(line.indexOf("name:") + 5).trim();
            } else if (line.contains("KEY_VOLUMEUP")) {
                hasVolumeUp = true;
            } else if (line.contains("KEY_VOLUMEDOWN")) {
                hasVolumeDown = true;
            }
        }
        if (bestDevice == null) {
            Log.w(TAG, "volume key device not found, using /dev/input/event1");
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
            score += 30;
        }
        if (low.contains("key")) {
            score += 10;
        }
        return score;
    }
}
