package dev.lun4r.gamemode;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

public class GameAccessibilityService extends AccessibilityService {
    private static final String TAG = "GameModeA11y";
    private static final long COMBO_HOLD_MS = 800;
    private static volatile GameAccessibilityService instance;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private WindowManager windowManager;
    private View overlayView;
    private PowerManager.WakeLock wakeLock;
    private volatile boolean overlayShowing;
    private BroadcastReceiver debugReceiver;
    private boolean volumeUpDown;
    private boolean volumeDownDown;
    private boolean comboTriggered;
    private boolean comboScheduled;

    private final Runnable comboRunnable = () -> {
        comboScheduled = false;
        if (!volumeUpDown || !volumeDownDown || overlayShowing || !Prefs.isActive(this)) {
            return;
        }
        comboTriggered = true;
        Log.i(TAG, "volume combo held");
        showOverlayInternal();
    };

    public static boolean isConnected() {
        return instance != null;
    }

    public static boolean isOverlayShowing() {
        GameAccessibilityService service = instance;
        return service != null && service.overlayShowing;
    }

    public static boolean showConfirmOverlay() {
        GameAccessibilityService service = instance;
        if (service == null) {
            return false;
        }
        service.mainHandler.post(service::showOverlayInternal);
        return true;
    }

    public static void dismissOverlay() {
        GameAccessibilityService service = instance;
        if (service == null) {
            return;
        }
        service.mainHandler.post(service::dismissOverlayInternal);
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        debugReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                mainHandler.post(GameAccessibilityService.this::showOverlayInternal);
            }
        };
        IntentFilter debugFilter = new IntentFilter("dev.lun4r.gamemode.DEBUG_OVERLAY");
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(debugReceiver, debugFilter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(debugReceiver, debugFilter);
        }
        Log.i(TAG, "connected");
    }

    @Override
    public void onDestroy() {
        mainHandler.removeCallbacks(comboRunnable);
        dismissOverlayInternal();
        if (debugReceiver != null) {
            try {
                unregisterReceiver(debugReceiver);
            } catch (Throwable ignored) {
            }
            debugReceiver = null;
        }
        instance = null;
        super.onDestroy();
    }

    @Override
    public boolean onUnbind(Intent intent) {
        dismissOverlayInternal();
        instance = null;
        return super.onUnbind(intent);
    }

    @Override
    public void onInterrupt() {
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
    }

    @Override
    public boolean onKeyEvent(KeyEvent event) {
        if (event == null) {
            return false;
        }
        int keyCode = event.getKeyCode();
        if (keyCode == KeyEvent.KEYCODE_POWER) {
            Log.i(TAG, "accessibility saw power action=" + event.getAction());
            return false;
        }
        if (overlayShowing) {
            return true;
        }
        if (!Prefs.isActive(this)) {
            return false;
        }
        return keyCode == KeyEvent.KEYCODE_BACK
                || keyCode == KeyEvent.KEYCODE_APP_SWITCH
                || keyCode == KeyEvent.KEYCODE_HOME;
    }

    private void showOverlayInternal() {
        if (overlayShowing || windowManager == null) {
            return;
        }
        acquireWakeLock();
        try {
            overlayView = buildOverlay();
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                            | WindowManager.LayoutParams.FLAG_FULLSCREEN
                            | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                            | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.START;
            windowManager.addView(overlayView, params);
            overlayShowing = true;
        } catch (Throwable t) {
            Log.w(TAG, "show overlay failed", t);
            overlayView = null;
            overlayShowing = false;
            releaseWakeLock();
        }
    }

    private void dismissOverlayInternal() {
        if (!overlayShowing && overlayView == null) {
            releaseWakeLock();
            return;
        }
        try {
            if (windowManager != null && overlayView != null) {
                windowManager.removeViewImmediate(overlayView);
            }
        } catch (Throwable t) {
            Log.w(TAG, "remove overlay failed", t);
        }
        overlayView = null;
        overlayShowing = false;
        releaseWakeLock();
    }

    private View buildOverlay() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#E60B0F14"));
        root.setClickable(true);
        root.setFocusable(true);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#151B23"));
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), Color.parseColor("#334155"));
        card.setBackground(bg);

        TextView kicker = new TextView(this);
        kicker.setText("VOLUME UP + DOWN HELD");
        kicker.setTextColor(Color.parseColor("#22D3EE"));
        kicker.setTextSize(11);
        kicker.setTypeface(Typeface.DEFAULT_BOLD);
        kicker.setLetterSpacing(0.12f);
        card.addView(kicker);

        TextView title = new TextView(this);
        title.setText("End Game Mode?");
        title.setTextColor(Color.parseColor("#F8FAFC"));
        title.setTextSize(27);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        titleLp.topMargin = dp(8);
        card.addView(title, titleLp);

        String label = Prefs.str(this, Prefs.GAME_LABEL, "");
        if (label == null || label.isEmpty() || "null".equals(label)) {
            label = Prefs.str(this, Prefs.GAME_PKG, "selected game");
        }
        String bypass = Prefs.bool(this, Prefs.BYPASS_ACTIVE, false)
                ? "Bypass charging is active" : "Bypass charging is not active";
        String touch = Prefs.bool(this, Prefs.TOUCH_GUARD_APPLIED, false)
                ? "FocalTech touch guard is applied" : "FocalTech touch guard is not applied";

        TextView body = new TextView(this);
        body.setText("The game is still pinned.\n\nGame: " + label + "\n" + bypass + "\n"
                + touch + "\n\nKeep Playing closes this prompt and returns to the game. "
                + "End Game Mode unpins the game and restores system settings and charging.");
        body.setTextColor(Color.parseColor("#CBD5E1"));
        body.setTextSize(15);
        body.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(14);
        card.addView(body, bodyLp);

        Button keep = makeButton("Keep Playing", "#8B5CF6", "#FFFFFF");
        keep.setOnClickListener(v -> dismissOverlayInternal());
        LinearLayout.LayoutParams keepLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        keepLp.topMargin = dp(24);
        card.addView(keep, keepLp);

        Button end = makeButton("End Game Mode", "#3B1318", "#FCA5A5");
        end.setOnClickListener(v -> {
            dismissOverlayInternal();
            GameModeService.requestStopFromOverlay();
        });
        LinearLayout.LayoutParams endLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        endLp.topMargin = dp(10);
        card.addView(end, endLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        cardLp.leftMargin = dp(48);
        cardLp.rightMargin = dp(48);
        root.addView(card, cardLp);
        return root;
    }

    private Button makeButton(String text, String bgColor, String textColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(Color.parseColor(textColor));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor(bgColor));
        bg.setCornerRadius(dp(14));
        bg.setStroke(dp(1), Color.parseColor(bgColor.equals("#8B5CF6") ? "#A78BFA" : "#7F1D1D"));
        b.setBackground(bg);
        b.setStateListAnimator(null);
        return b;
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                releaseWakeLock();
                wakeLock = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK
                                | PowerManager.ACQUIRE_CAUSES_WAKEUP
                                | PowerManager.ON_AFTER_RELEASE,
                        "GameMode:confirm");
                wakeLock.acquire(10000);
            }
        } catch (Throwable t) {
            Log.w(TAG, "wake lock failed", t);
        }
    }

    private void releaseWakeLock() {
        try {
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
        } catch (Throwable ignored) {
        }
        wakeLock = null;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
