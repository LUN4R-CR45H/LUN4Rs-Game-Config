package dev.lun4r.gamemode;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import java.util.ArrayDeque;

public class GameModeService extends Service {
    private static final String TAG = "GameModeService";
    public static final String ACTION_START = "dev.lun4r.gamemode.action.START";
    public static final String ACTION_STOP = "dev.lun4r.gamemode.action.STOP";
    public static final String ACTION_STATUS = "dev.lun4r.gamemode.action.STATUS";

    private static final String CHANNEL_ID = "game_mode";
    private static final int NOTIFICATION_ID = 4201;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ArrayDeque<Long> screenEvents = new ArrayDeque<>();
    private final Object screenLock = new Object();

    private java.util.concurrent.ExecutorService executor;
    private volatile boolean sessionActive;
    private PowerKeyMonitor powerMonitor;
    private BroadcastReceiver screenReceiver;
    private long lastBypassAttempt;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!sessionActive) {
                return;
            }
            executor.execute(GameModeService.this::tickBypass);
            mainHandler.postDelayed(this, 10000);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        executor = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "game-mode-session");
            t.setDaemon(true);
            return t;
        });
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_START.equals(action)) {
            startForegroundCompat();
            if (!sessionActive) {
                sessionActive = true;
                Prefs.setActive(this, true);
                executor.execute(this::beginSession);
            }
            return START_STICKY;
        }
        if (ACTION_STOP.equals(action)) {
            stopSession(true);
            return START_NOT_STICKY;
        }

        // Restarted by the system with a null intent: restore and finish safely.
        if (Prefs.bool(this, Prefs.PENDING_RESTORE, false) || Prefs.isActive(this)) {
            startForegroundCompat();
            executor.execute(() -> {
                Privilege.refresh();
                SessionOps.restore(this);
                Prefs.setActive(this, false);
                mainHandler.post(() -> {
                    stopForeground(STOP_FOREGROUND_REMOVE);
                    stopSelf();
                });
            });
        } else {
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void beginSession() {
        try {
            Privilege.refresh();
            if (!Privilege.isReady()) {
                fail("Privilege unavailable. Start Shizuku or grant root, then try again.");
                return;
            }
            if (Prefs.bool(this, Prefs.PENDING_RESTORE, false)) {
                SessionOps.restore(this);
                Prefs.setActive(this, true);
            }
            String pkg = Prefs.str(this, Prefs.GAME_PKG, "");
            if (pkg == null || pkg.isEmpty()) {
                fail("No game selected.");
                return;
            }
            boolean autoBypass = Prefs.bool(this, Prefs.AUTO_BYPASS, true);
            boolean touchGuard = Prefs.bool(this, Prefs.TOUCH_GUARD, true);
            if (!SessionOps.apply(this, pkg, autoBypass, touchGuard)) {
                fail("Could not apply Game Mode settings.");
                return;
            }
            if (!GameModeController.launchGame(this) && !GameModeController.launchGameShell(this)) {
                SessionOps.restore(this);
                fail("Could not launch the selected game.");
                return;
            }
            lastBypassAttempt = SystemClock.elapsedRealtime();
            startPowerMonitor();
            registerScreenReceiver();
            mainHandler.post(tickRunnable);
            broadcastStatus();
        } catch (Throwable t) {
            Log.e(TAG, "beginSession failed", t);
            fail("Game Mode failed: " + t.getClass().getSimpleName());
        }
    }

    private void fail(String message) {
        Log.w(TAG, message);
        SessionOps.restore(this);
        Prefs.setActive(this, false);
        sessionActive = false;
        Prefs.setStatus(this, message);
        broadcastStatus();
        mainHandler.post(() -> {
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        });
    }

    private void stopSession(boolean launchMain) {
        sessionActive = false;
        Prefs.setActive(this, false);
        if (powerMonitor != null) {
            powerMonitor.stop();
            powerMonitor = null;
        }
        mainHandler.removeCallbacks(tickRunnable);
        unregisterScreenReceiver();
        boolean pending = Prefs.bool(this, Prefs.PENDING_RESTORE, false);
        executor.execute(() -> {
            if (pending) {
                Privilege.refresh();
                SessionOps.restore(this);
            }
            Prefs.setActive(this, false);
            if (launchMain) {
                GameModeController.launchMain(this);
            }
            mainHandler.post(() -> {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            });
        });
    }

    private void startPowerMonitor() {
        if (powerMonitor != null) {
            powerMonitor.stop();
        }
        powerMonitor = new PowerKeyMonitor(this::showExitConfirmation);
        powerMonitor.start();
    }

    private void registerScreenReceiver() {
        unregisterScreenReceiver();
        screenReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (!sessionActive) {
                    return;
                }
                if (powerMonitor != null && powerMonitor.isAlive()) {
                    return;
                }
                long now = SystemClock.elapsedRealtime();
                synchronized (screenLock) {
                    screenEvents.addLast(now);
                    while (!screenEvents.isEmpty() && now - screenEvents.peekFirst() > 3500) {
                        screenEvents.removeFirst();
                    }
                    if (screenEvents.size() >= 3) {
                        screenEvents.clear();
                        showExitConfirmation();
                    }
                }
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        registerReceiver(screenReceiver, filter);
    }

    private void unregisterScreenReceiver() {
        if (screenReceiver != null) {
            try {
                unregisterReceiver(screenReceiver);
            } catch (Throwable ignored) {
            }
            screenReceiver = null;
        }
    }

    private void showExitConfirmation() {
        if (!sessionActive || ConfirmExitActivity.showing) {
            return;
        }
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                PowerManager.WakeLock wake = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                                | PowerManager.ACQUIRE_CAUSES_WAKEUP
                                | PowerManager.ON_AFTER_RELEASE,
                        "GameMode:confirm");
                wake.acquire(5000);
            }
        } catch (Throwable t) {
            Log.w(TAG, "wake lock failed", t);
        }
        Intent intent = new Intent(this, ConfirmExitActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "start confirm failed; trying shell", t);
            String component = getPackageName() + "/" + ConfirmExitActivity.class.getName();
            executor.execute(() -> Privilege.run("am start -n " + component, 3000));
        }
    }

    private void tickBypass() {
        if (!sessionActive || !Privilege.isReady() || !Privilege.isRoot()) {
            return;
        }
        if (!Prefs.bool(this, Prefs.AUTO_BYPASS, true)) {
            return;
        }
        BatteryInfo b = BatteryInfo.read(this);
        boolean active = Prefs.bool(this, Prefs.BYPASS_ACTIVE, false);
        if (active) {
            boolean tooLow = b.level >= 0 && b.level < 20;
            boolean tooHot = b.tempTenths > 460;
            if (!b.isPlugged() || tooLow || tooHot) {
                SessionOps.restoreBypass(this);
                String reason = !b.isPlugged() ? "charger unplugged"
                        : (tooLow ? "battery below 20%" : "battery above 46°C");
                updateStatus("Bypass restored (" + reason + ").");
            } else {
                SessionOps.verifyBypass(this);
            }
            return;
        }
        boolean eligible = b.isPlugged()
                && (b.level < 0 || b.level >= 30)
                && b.tempTenths <= 450;
        long now = SystemClock.elapsedRealtime();
        if (eligible && now - lastBypassAttempt > 60000) {
            lastBypassAttempt = now;
            String result = SessionOps.applyBypass(this);
            if (result.startsWith("Bypass: active")) {
                String touch = Prefs.bool(this, Prefs.TOUCH_GUARD_APPLIED, false)
                        ? "Touch guard applied" : "Touch guard not applied";
                updateStatus("Kiosk active. " + touch + ". " + result + ".");
            }
        }
    }

    private void updateStatus(String text) {
        Prefs.setStatus(this, text);
        broadcastStatus();
    }

    private void broadcastStatus() {
        Intent intent = new Intent(ACTION_STATUS);
        intent.setPackage(getPackageName());
        intent.putExtra("status", Prefs.str(this, Prefs.LAST_STATUS, ""));
        sendBroadcast(intent);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) {
                return;
            }
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Game Mode", NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("Guided game session status");
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        PendingIntent main = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent exit = PendingIntent.getActivity(this, 1,
                new Intent(this, ConfirmExitActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Game Mode active")
                .setContentText("Triple-press Power to exit")
                .setContentIntent(main)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_launcher), "Exit", exit).build())
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .build();
    }

    private void startForegroundCompat() {
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacks(tickRunnable);
        if (powerMonitor != null) {
            powerMonitor.stop();
            powerMonitor = null;
        }
        unregisterScreenReceiver();
        if (sessionActive) {
            sessionActive = false;
            Prefs.setActive(this, false);
            Privilege.refresh();
            SessionOps.restore(this);
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
