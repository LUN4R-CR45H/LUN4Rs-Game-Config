package dev.lun4r.gamemode;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import dev.lun4r.gamemode.R;

public class ConfirmExitActivity extends Activity {
    public static volatile boolean showing;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        showing = true;

        setShowWhenLocked(true);
        setTurnScreenOn(true);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);

        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, () -> {
                    });
        }

        setContentView(buildContent());
    }

    private View buildContent() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#E60B0F14"));

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(24), dp(24), dp(24), dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.parseColor("#151B23"));
        bg.setCornerRadius(dp(22));
        bg.setStroke(dp(1), Color.parseColor("#334155"));
        card.setBackground(bg);

        TextView kicker = new TextView(this);
        kicker.setText("TRIPLE POWER PRESS");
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
        body.setText("The game is still running.\n\n"
                + "Game: " + label + "\n" + bypass + "\n" + touch
                + "\n\nKeep Playing returns to the game. End Game Mode restores system settings and charging.");
        body.setTextColor(Color.parseColor("#CBD5E1"));
        body.setTextSize(15);
        body.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams bodyLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bodyLp.topMargin = dp(14);
        card.addView(body, bodyLp);

        Button keep = makeButton("Keep Playing", "#8B5CF6", "#FFFFFF");
        keep.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams keepLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        keepLp.topMargin = dp(24);
        card.addView(keep, keepLp);

        Button end = makeButton("End Game Mode", "#3B1318", "#FCA5A5");
        end.setOnClickListener(v -> {
            showing = false;
            startService(new Intent(this, GameModeService.class)
                    .setAction(GameModeService.ACTION_STOP));
            finish();
        });
        LinearLayout.LayoutParams endLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        endLp.topMargin = dp(10);
        card.addView(end, endLp);

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        cardLp.gravity = Gravity.CENTER;
        cardLp.leftMargin = dp(24);
        cardLp.rightMargin = dp(24);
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

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    public void onBackPressed() {
    }

    @Override
    protected void onDestroy() {
        showing = false;
        super.onDestroy();
    }
}
