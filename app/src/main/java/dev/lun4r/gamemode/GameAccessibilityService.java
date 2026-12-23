package dev.lun4r.gamemode;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

public class GameAccessibilityService extends AccessibilityService {
    private static final String TAG = "GameModeA11y";
    private static volatile GameAccessibilityService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean lastForegroundWasGame;
    private long lastRelaunchAt;

    private final Runnable relaunchRunnable = new Runnable() {
        @Override
        public void run() {
            if (!Prefs.isActive(GameAccessibilityService.this)) {
                return;
            }
            long now = System.currentTimeMillis();
            if (now - lastRelaunchAt < 700) {
                return;
            }
            lastRelaunchAt = now;
            if (!GameModeController.launchGame(GameAccessibilityService.this)) {
                GameModeController.launchGameShell(GameAccessibilityService.this);
            }
        }
    };

    public static boolean isConnected() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Log.i(TAG, "connected");
    }

    @Override
    public void onDestroy() {
        instance = null;
        handler.removeCallbacks(relaunchRunnable);
        super.onDestroy();
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null || event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            return;
        }
        if (!Prefs.isActive(this)) {
            lastForegroundWasGame = false;
            return;
        }
        CharSequence cs = event.getPackageName();
        if (cs == null) {
            return;
        }
        String pkg = cs.toString();
        String gamePkg = Prefs.str(this, Prefs.GAME_PKG, "");
        if (gamePkg == null || gamePkg.isEmpty()) {
            return;
        }
        if (gamePkg.equals(pkg)) {
            lastForegroundWasGame = true;
            handler.removeCallbacks(relaunchRunnable);
            return;
        }
        lastForegroundWasGame = false;
        if (getPackageName().equals(pkg)) {
            return;
        }
        if ("com.android.systemui".equals(pkg) || "android".equals(pkg)) {
            return;
        }
        String ime = Settings.Secure.getString(getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        if (ime != null && ime.startsWith(pkg + "/")) {
            return;
        }
        handler.removeCallbacks(relaunchRunnable);
        handler.postDelayed(relaunchRunnable, 180);
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        if (event == null || !Prefs.isActive(this)) {
            return false;
        }
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && lastForegroundWasGame) {
            return true;
        }
        return false;
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }
}
