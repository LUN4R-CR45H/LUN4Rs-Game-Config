package dev.lun4r.gamemode;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

public class GameModeService extends Service {
    private static final String TAG = "GameModeService";
    public static final String ACTION_START = "dev.lun4r.gamemode.action.START";
    public static final String ACTION_STOP = "dev.lun4r.gamemode.action.STOP";
    public static final String ACTION_CONFIRM = "dev.lun4r.gamemode.action.CONFIRM";
    public static final String ACTION_STATUS = "dev.lun4r.gamemode.action.STATUS";

    private static final String CHANNEL_ID = "game_mode";
    private static final int NOTIFICATION_ID = 4201;

    private static volatile GameModeService instance;
    private static volatile boolean running;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean watchdogQueued = new AtomicBoolean(false);
    private ExecutorService executor;
    private volatile boolean sessionActive;
    private volatile boolean stopping;
    private volatile String gamePkg = "";
    private volatile String gameComponent = "";
    private VolumeComboMonitor comboMonitor;
    private long lastBypassAttempt;

    private final Runnable tickRunnable = new Runnable() {
        @Override
        public void run() {
            if (!sessionActive || stopping) {
                return;
            }
            if (watchdogQueued.compareAndSet(false, true)) {
                executor.execute(() -> {
                    try {
                        watchdog();
                    } finally {
                        watchdogQueued.set(false);
                    }
                });
            }
            mainHandler.postDelayed(this, 2000);
        }
    };

    private final Runnable bypassRunnable = new Runnable() {
        @Override
        public void run() {
            if (!sessionActive || stopping) {
                return;
            }
            executor.execute(GameModeService.this::tickBypass);
            mainHandler.postDelayed(this, 10000);
        }
    };

    public static boolean isRunning() {
        return running;
    }

    public static void requestStopFromOverlay() {
        GameModeService service = instance;
        if (service != null) {
            service.mainHandler.post(() -> service.requestStop(true));
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        running = true;
        executor = Executors.newSingleThreadExecutor(r -> {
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
            if (!sessionActive && !stopping) {
                sessionActive = true;
                Prefs.setActive(this, true);
                executor.execute(this::beginSession);
            }
            return START_STICKY;
        }
        if (ACTION_STOP.equals(action)) {
            requestStop(true);
            return START_NOT_STICKY;
        }
        if (ACTION_CONFIRM.equals(action)) {
            if (sessionActive && !stopping) {
                startForegroundCompat();
                GameAccessibilityService.showConfirmOverlay();
            }
            return START_STICKY;
        }

        // Restarted by the system with a null intent: restore safely.
        if (Prefs.bool(this, Prefs.PENDING_RESTORE, false) || Prefs.isActive(this)) {
            startForegroundCompat();
            executor.execute(() -> {
                Privilege.refresh();
                TaskOps.unpin();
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
                fail("Privilege unavailable. Start Shizuku, then try again.");
                return;
            }
            if (Prefs.bool(this, Prefs.PENDING_RESTORE, false)) {
                TaskOps.unpin();
                SessionOps.restore(this);
                Prefs.setActive(this, true);
            }
            gamePkg = Prefs.str(this, Prefs.GAME_PKG, "");
            gameComponent = Prefs.str(this, Prefs.GAME_COMPONENT, "");
            if (gamePkg == null || gamePkg.isEmpty()) {
                fail("No game selected.");
                return;
            }
            if (gameComponent == null || gameComponent.isEmpty()) {
                gameComponent = GameModeController.launchComponent(this, gamePkg);
            }
            if (stopping) {
                requestStop(false);
                return;
            }

            TaskOps.unpin();
            if (!SessionOps.applySystem(this)) {
                fail("Could not apply screen pinning settings. Check Shizuku/ADB permission.");
                return;
            }
            if (stopping) {
                requestStop(false);
                return;
            }
            if (!awaitAccessibility(4000)) {
                fail("Accessibility service did not connect. Re-enable it or restart the app.");
                return;
            }
            if (!TaskOps.launchGame(gameComponent)) {
                fail("Could not launch the selected game.");
                return;
            }
            if (!TaskOps.waitForForeground(gamePkg, 8000)) {
                fail("The selected game did not come to the foreground.");
                return;
            }
            if (stopping) {
                requestStop(false);
                return;
            }
            if (!TaskOps.pinGame(gamePkg)) {
                fail("Could not pin the game with system Screen Pinning.");
                return;
            }
            if (!TaskOps.isPinned()) {
                fail("Screen pinning did not stick.");
                return;
            }
            startComboMonitor();
            long deadline = SystemClock.elapsedRealtime() + 3000;
            while (SystemClock.elapsedRealtime() < deadline
                    && (comboMonitor == null || !comboMonitor.isAlive())) {
                sleep(100);
            }
            if (comboMonitor == null || !comboMonitor.isAlive()) {
                fail("Volume-key hold monitor unavailable.");
                return;
            }

            boolean touchGuard = Prefs.bool(this, Prefs.TOUCH_GUARD, true);
            boolean autoBypass = Prefs.bool(this, Prefs.AUTO_BYPASS, true);
            boolean switchNav = Prefs.bool(this, Prefs.SWITCH_NAV, true);
            String nav = switchNav
                    ? (Privilege.isRoot() ? "3-button navigation active"
                    : "3-button navigation skipped: root required")
                    : "3-button navigation off";
            String touch = touchGuard ? SessionOps.applyTouchGuard(this) : "Touch guard: off";
            String bypass = autoBypass ? SessionOps.applyBypass(this) : "Bypass: off";
            lastBypassAttempt = SystemClock.elapsedRealtime();

            String label = Prefs.str(this, Prefs.GAME_LABEL, gamePkg);
            if (label == null || label.isEmpty() || "null".equals(label)) {
                label = gamePkg;
            }
            String status = "Pinned " + label + ". Hold Vol Up + Vol Down to exit. "
                    + nav + ". " + touch + ". " + bypass + ".";
            Prefs.setStatus(this, status);
            broadcastStatus();
            mainHandler.post(tickRunnable);
            mainHandler.postDelayed(bypassRunnable, 10000);
        } catch (Throwable t) {
            Log.e(TAG, "beginSession failed", t);
            fail("Game Mode failed: " + t.getClass().getSimpleName());
        }
    }

    private boolean awaitAccessibility(long timeoutMs) {
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (GameAccessibilityService.isConnected()) {
                return true;
            }
            sleep(80);
        }
        return GameAccessibilityService.isConnected();
    }

    private void startComboMonitor() {
        if (comboMonitor != null) {
            comboMonitor.stop();
        }
        comboMonitor = new VolumeComboMonitor(() -> {
            if (sessionActive && !stopping) {
                if (!GameAccessibilityService.showConfirmOverlay()) {
                    Log.w(TAG, "could not show exit overlay");
                }
            }
        });
        comboMonitor.start();
    }

    private void watchdog() {
        if (!sessionActive || stopping) {
            return;
        }
        if (comboMonitor == null || !comboMonitor.isAlive()) {
            startComboMonitor();
        }
        if (GameAccessibilityService.isOverlayShowing()) {
            return;
        }
        if (TaskOps.isPinned()) {
            return;
        }
        Log.w(TAG, "pinning lost; trying to re-pin " + gamePkg);
        if (TaskOps.ensurePinned(gamePkg, gameComponent)) {
            Log.i(TAG, "re-pinned");
        } else {
            Prefs.setStatus(this, "Pinning lost. Hold Vol Up + Vol Down or open Game Mode to restore.");
            broadcastStatus();
        }
    }

    private void tickBypass() {
        if (!sessionActive || stopping || !Privilege.isReady() || !Privilege.isRoot()) {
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
                Prefs.setStatus(this, "Bypass restored (" + reason + ").");
                broadcastStatus();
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
                Prefs.setStatus(this, "Bypass active. " + result.substring("Bypass: ".length()));
                broadcastStatus();
            }
        }
    }

    private void requestStop(boolean launchMain) {
        if (stopping) {
            return;
        }
        stopping = true;
        sessionActive = false;
        Prefs.setActive(this, false);
        mainHandler.removeCallbacks(tickRunnable);
        mainHandler.removeCallbacks(bypassRunnable);
        if (comboMonitor != null) {
            comboMonitor.stop();
            comboMonitor = null;
        }
        GameAccessibilityService.dismissOverlay();

        executor.execute(() -> {
            try {
                Privilege.refresh();
                TaskOps.unpin();
                SessionOps.restore(this);
            } catch (Throwable t) {
                Log.w(TAG, "stop cleanup failed", t);
            }
            Prefs.setActive(this, false);
            String currentStatus = Prefs.str(this, Prefs.LAST_STATUS, "");
            if (currentStatus == null || currentStatus.isEmpty()
                    || currentStatus.startsWith("Pinned ")) {
                Prefs.setStatus(this, "Session ended. Settings restored.");
            }
            if (launchMain) {
                String main = getPackageName() + "/" + MainActivity.class.getName();
                if (!TaskOps.startActivity(main)) {
                    GameModeController.launchMain(this);
                }
            }
            broadcastStatus();
            mainHandler.post(() -> {
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            });
        });
    }

    private void fail(String message) {
        Log.w(TAG, message);
        Prefs.setStatus(this, message);
        broadcastStatus();
        requestStop(false);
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
            channel.setDescription("Pinned game session status");
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification() {
        PendingIntent main = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent confirm = PendingIntent.getService(this, 1,
                new Intent(this, GameModeService.class).setAction(ACTION_CONFIRM),
                PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, CHANNEL_ID)
                : new Notification.Builder(this);
        return builder
                .setSmallIcon(R.drawable.ic_launcher)
                .setContentTitle("Game Mode pinned")
                .setContentText("Hold Vol Up + Vol Down to exit")
                .setContentIntent(main)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, R.drawable.ic_launcher), "Exit", confirm).build())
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
        mainHandler.removeCallbacks(bypassRunnable);
        if (comboMonitor != null) {
            comboMonitor.stop();
            comboMonitor = null;
        }
        GameAccessibilityService.dismissOverlay();
        if (sessionActive) {
            sessionActive = false;
            Prefs.setActive(this, false);
            Thread t = new Thread(() -> {
                Privilege.refresh();
                TaskOps.unpin();
                SessionOps.restore(this);
            }, "game-mode-emergency-restore");
            t.setDaemon(true);
            t.start();
        }
        if (instance == this) {
            instance = null;
        }
        running = false;
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
        }
    }
}
