package dev.lun4r.gamemode;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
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
    private final List<Process> processes = Collections.synchronizedList(new ArrayList<>());
    private final List<Thread> threads = new ArrayList<>();

    private volatile boolean running;
    private volatile boolean volumeUpDown;
    private volatile boolean volumeDownDown;
    private volatile boolean comboTriggered;
    private volatile boolean comboPending;
    private volatile int expectedStreams;
    private volatile int activeStreams;
    private long comboToken;

    public VolumeComboMonitor(Runnable onComboHold) {
        this.onComboHold = onComboHold;
    }

    public void start() {
        if (running) {
            return;
        }
        running = true;
        List<String> devices = findVolumeDevices();
        expectedStreams = devices.size();
        for (String device : devices) {
            Thread t = new Thread(() -> monitorDevice(device), "volume-combo-" + device);
            threads.add(t);
            t.start();
        }
    }

    public void stop() {
        running = false;
        mainHandler.removeCallbacksAndMessages(null);
        synchronized (processes) {
            for (Process p : processes) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
            processes.clear();
        }
        for (Thread t : threads) {
            t.interrupt();
        }
        threads.clear();
        activeStreams = 0;
    }

    public boolean isAlive() {
        return running && expectedStreams > 0 && activeStreams >= expectedStreams;
    }

    private void monitorDevice(String device) {
        while (running) {
            if (!Privilege.isReady()) {
                sleep(500);
                continue;
            }
            Process p = Privilege.startProcess("getevent -l " + device);
            if (p == null) {
                sleep(800);
                continue;
            }
            synchronized (processes) {
                processes.add(p);
            }
            activeStreams++;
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
                    Log.w(TAG, "getevent stream ended for " + device, t);
                }
            } finally {
                activeStreams--;
                synchronized (processes) {
                    processes.remove(p);
                }
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
            if (running) {
                sleep(400);
            }
        }
    }

    private synchronized void handleKey(boolean up, String line) {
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
                        fireCombo();
                    }
                }, SystemClock.uptimeMillis() + HOLD_MS);
            }
        } else {
            comboPending = false;
            comboToken++;
            if (!volumeUpDown && !volumeDownDown) {
                comboTriggered = false;
            }
        }
    }

    private void fireCombo() {
        comboPending = false;
        comboTriggered = true;
        Log.i(TAG, "Volume Up + Down held");
        mainHandler.post(onComboHold);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }

    private List<String> findVolumeDevices() {
        Privilege.Result result = Privilege.run("getevent -lp 2>/dev/null", 3500);
        String bestUp = null;
        int bestUpScore = Integer.MIN_VALUE;
        String bestDown = null;
        int bestDownScore = Integer.MIN_VALUE;

        String device = null;
        String name = "";
        boolean hasUp = false;
        boolean hasDown = false;
        String[] lines = result.stdout.split("\\r?\\n");
        for (int i = 0; i <= lines.length; i++) {
            String line = i < lines.length ? lines[i] : "add device 999: /dev/input/event999";
            if (line.startsWith("add device")) {
                if (device != null) {
                    int score = score(name);
                    if (hasUp && score > bestUpScore) {
                        bestUpScore = score;
                        bestUp = device;
                    }
                    if (hasDown && score > bestDownScore) {
                        bestDownScore = score;
                        bestDown = device;
                    }
                }
                int colon = line.indexOf(':');
                device = colon >= 0 ? line.substring(colon + 1).trim() : null;
                name = "";
                hasUp = false;
                hasDown = false;
            } else if (line.contains("name:")) {
                name = line.substring(line.indexOf("name:") + 5).trim();
            } else if (line.contains("KEY_VOLUMEUP")) {
                hasUp = true;
            } else if (line.contains("KEY_VOLUMEDOWN")) {
                hasDown = true;
            }
        }

        Set<String> devices = new LinkedHashSet<>();
        if (bestDown != null) {
            devices.add(bestDown);
        }
        if (bestUp != null) {
            devices.add(bestUp);
        }
        if (devices.isEmpty()) {
            Log.w(TAG, "volume key devices not found, falling back to event1 + event2");
            devices.add("/dev/input/event1");
            devices.add("/dev/input/event2");
        } else {
            Log.i(TAG, "volume devices: " + devices);
        }
        return new ArrayList<>(devices);
    }

    private static int score(String name) {
        String low = name == null ? "" : name.toLowerCase(Locale.US);
        if (low.contains("tpd") || low.contains("touch") || low.contains("pen")
                || low.contains("sar") || low.contains("headset") || low.contains("jack")) {
            return -100;
        }
        int score = 10;
        if (low.contains("pmic")) {
            score += 40;
        }
        if (low.contains("kpd")) {
            score += 30;
        }
        if (low.contains("key")) {
            score += 10;
        }
        return score;
    }
}
