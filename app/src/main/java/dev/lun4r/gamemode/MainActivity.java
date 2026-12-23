package dev.lun4r.gamemode;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rikka.shizuku.Shizuku;

public class MainActivity extends Activity {
    private static final int REQ_SHIZUKU = 1001;
    private static final int REQ_NOTIFICATIONS = 1002;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            loadState();
        }
    };

    private TextView privilegeTitle;
    private TextView privilegeDetail;
    private TextView gameTitle;
    private TextView gamePackage;
    private TextView batteryText;
    private TextView lastStatus;
    private TextView activeText;
    private Button grantShizuku;
    private Button startButton;
    private LinearLayout activeCard;
    private CheckBox navSwitchBox;
    private CheckBox autoBypassBox;
    private CheckBox touchGuardBox;
    private boolean receiverRegistered;

    private final Shizuku.OnRequestPermissionResultListener permissionListener =
            (requestCode, grantResult) -> {
                if (requestCode == REQ_SHIZUKU) {
                    refreshPrivilege();
                }
            };

    private final Shizuku.OnBinderReceivedListener binderListener = this::refreshPrivilege;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            Shizuku.addRequestPermissionResultListener(permissionListener);
            Shizuku.addBinderReceivedListenerSticky(binderListener);
        } catch (Throwable ignored) {
        }
        setContentView(buildUi());
        loadState();
    }

    @Override
    protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(GameModeService.ACTION_STATUS);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(statusReceiver, filter);
        }
        receiverRegistered = true;
        loadState();
        refreshPrivilege();
    }

    @Override
    protected void onPause() {
        if (receiverRegistered) {
            try {
                unregisterReceiver(statusReceiver);
            } catch (Throwable ignored) {
            }
            receiverRegistered = false;
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(permissionListener);
            Shizuku.removeBinderReceivedListener(binderListener);
        } catch (Throwable ignored) {
        }
        executor.shutdownNow();
        super.onDestroy();
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(color("#0B0F14"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(20), dp(26), dp(20), dp(34));

        TextView title = text("Game Mode", 30, "#F8FAFC", true);
        root.addView(title);
        TextView subtitle = text("System screen pinning · volume-key exit", 14, "#94A3B8", false);
        LinearLayout.LayoutParams subLp = matchWrap();
        subLp.topMargin = dp(4);
        root.addView(subtitle, subLp);

        activeCard = card();
        TextView activeLabel = text("GAME MODE ACTIVE", 11, "#22D3EE", true);
        activeLabel.setLetterSpacing(0.12f);
        activeCard.addView(activeLabel);
        activeText = text("The selected game is pinned. Hold Volume Up + Volume Down to show the exit confirmation.", 14, "#CBD5E1", false);
        LinearLayout.LayoutParams activeTextLp = matchWrap();
        activeTextLp.topMargin = dp(6);
        activeCard.addView(activeText, activeTextLp);
        LinearLayout activeButtons = new LinearLayout(this);
        activeButtons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams activeBtnsLp = matchWrap();
        activeBtnsLp.topMargin = dp(12);
        Button resume = button("Return to Game", "#8B5CF6", "#FFFFFF");
        resume.setOnClickListener(v -> {
            if (!GameModeController.launchGame(this)) {
                GameModeController.launchGameShell(this);
            }
        });
        Button stop = button("End Game Mode", "#3B1318", "#FCA5A5");
        stop.setOnClickListener(v -> confirmStopFromApp());
        LinearLayout.LayoutParams btnLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        activeButtons.addView(resume, btnLp);
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(0, dp(48), 1f);
        stopLp.leftMargin = dp(8);
        activeButtons.addView(stop, stopLp);
        activeCard.addView(activeButtons, activeBtnsLp);
        LinearLayout.LayoutParams activeCardLp = matchWrap();
        activeCardLp.topMargin = dp(18);
        root.addView(activeCard, activeCardLp);

        LinearLayout privCard = card();
        TextView privHeader = sectionHeader("PRIVILEGE");
        privCard.addView(privHeader);
        privilegeTitle = text("Checking…", 19, "#F8FAFC", true);
        LinearLayout.LayoutParams ptLp = matchWrap();
        ptLp.topMargin = dp(8);
        privCard.addView(privilegeTitle, ptLp);
        privilegeDetail = text("", 13, "#94A3B8", false);
        LinearLayout.LayoutParams pdLp = matchWrap();
        pdLp.topMargin = dp(4);
        privCard.addView(privilegeDetail, pdLp);

        LinearLayout privButtons = new LinearLayout(this);
        privButtons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams pbLp = matchWrap();
        pbLp.topMargin = dp(12);
        grantShizuku = button("Grant Shizuku", "#1E2632", "#E2E8F0");
        grantShizuku.setOnClickListener(v -> grantShizuku());
        Button openShizuku = button("Open Shizuku", "#1E2632", "#E2E8F0");
        openShizuku.setOnClickListener(v -> GameModeController.openShizuku(this));
        Button refresh = button("Refresh", "#1E2632", "#E2E8F0");
        refresh.setOnClickListener(v -> refreshPrivilege());
        privButtons.addView(grantShizuku, new LinearLayout.LayoutParams(0, dp(44), 1f));
        LinearLayout.LayoutParams gap1 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        gap1.leftMargin = dp(6);
        privButtons.addView(openShizuku, gap1);
        LinearLayout.LayoutParams gap2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        gap2.leftMargin = dp(6);
        privButtons.addView(refresh, gap2);
        privCard.addView(privButtons, pbLp);
        LinearLayout.LayoutParams privCardLp = matchWrap();
        privCardLp.topMargin = dp(14);
        root.addView(privCard, privCardLp);

        LinearLayout gameCard = card();
        gameCard.addView(sectionHeader("PINNED APP"));
        gameTitle = text("No game selected", 19, "#F8FAFC", true);
        LinearLayout.LayoutParams gtLp = matchWrap();
        gtLp.topMargin = dp(8);
        gameCard.addView(gameTitle, gtLp);
        gamePackage = text("", 12, "#94A3B8", false);
        LinearLayout.LayoutParams gpLp = matchWrap();
        gpLp.topMargin = dp(2);
        gameCard.addView(gamePackage, gpLp);
        Button pick = button("Choose Game", "#1E2632", "#E2E8F0");
        pick.setOnClickListener(v -> pickGame());
        LinearLayout.LayoutParams pickLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        pickLp.topMargin = dp(12);
        gameCard.addView(pick, pickLp);
        LinearLayout.LayoutParams gameCardLp = matchWrap();
        gameCardLp.topMargin = dp(14);
        root.addView(gameCard, gameCardLp);

        LinearLayout optionsCard = card();
        optionsCard.addView(sectionHeader("GAME MODE OPTIONS"));
        navSwitchBox = check("Switch to 3-button navigation while pinned (root only)");
        navSwitchBox.setChecked(Prefs.bool(this, Prefs.SWITCH_NAV, true));
        navSwitchBox.setOnCheckedChangeListener((buttonView, isChecked) ->
                Prefs.sp(this).edit().putBoolean(Prefs.SWITCH_NAV, isChecked).apply());
        LinearLayout.LayoutParams navLp = matchWrap();
        navLp.topMargin = dp(8);
        optionsCard.addView(navSwitchBox, navLp);

        autoBypassBox = check("Enable bypass charging while plugged in (root)");
        autoBypassBox.setChecked(Prefs.bool(this, Prefs.AUTO_BYPASS, true));
        autoBypassBox.setOnCheckedChangeListener((buttonView, isChecked) ->
                Prefs.sp(this).edit().putBoolean(Prefs.AUTO_BYPASS, isChecked).apply());
        LinearLayout.LayoutParams abLp = matchWrap();
        abLp.topMargin = dp(10);
        optionsCard.addView(autoBypassBox, abLp);

        touchGuardBox = check("FocalTech touch guard (disable edge-palm, charger mode, ESD reset; root)");
        touchGuardBox.setChecked(Prefs.bool(this, Prefs.TOUCH_GUARD, true));
        touchGuardBox.setOnCheckedChangeListener((buttonView, isChecked) ->
                Prefs.sp(this).edit().putBoolean(Prefs.TOUCH_GUARD, isChecked).apply());
        LinearLayout.LayoutParams tgLp = matchWrap();
        tgLp.topMargin = dp(10);
        optionsCard.addView(touchGuardBox, tgLp);
        LinearLayout.LayoutParams optionsCardLp = matchWrap();
        optionsCardLp.topMargin = dp(14);
        root.addView(optionsCard, optionsCardLp);

        LinearLayout stateCard = card();
        stateCard.addView(sectionHeader("DEVICE STATE"));
        batteryText = text("", 14, "#CBD5E1", false);
        LinearLayout.LayoutParams batLp = matchWrap();
        batLp.topMargin = dp(8);
        stateCard.addView(batteryText, batLp);
        lastStatus = text("", 13, "#94A3B8", false);
        LinearLayout.LayoutParams stLp = matchWrap();
        stLp.topMargin = dp(6);
        stateCard.addView(lastStatus, stLp);
        LinearLayout.LayoutParams stateCardLp = matchWrap();
        stateCardLp.topMargin = dp(14);
        root.addView(stateCard, stateCardLp);

        startButton = button("Start Game Mode", "#8B5CF6", "#FFFFFF");
        startButton.setTextSize(17);
        startButton.setOnClickListener(v -> startGameMode());
        LinearLayout.LayoutParams startLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56));
        startLp.topMargin = dp(18);
        root.addView(startButton, startLp);

        LinearLayout helpCard = card();
        helpCard.addView(sectionHeader("HOW TO USE"));
        TextView help = text(
                "1. Start Shizuku (ADB or root) and grant it, then tap Refresh.\n"
                        + "2. Choose the game you want to pin.\n"
                        + "3. Tap Start Game Mode.\n\n"
                        + "Game Mode uses Android's built-in Screen Pinning. When the root-only 3-button "
                        + "navigation option is enabled, navigation is switched to 3-button mode while pinned, "
                        + "so gesture navigation cannot unpin the game. Back/Overview/Home keys are filtered while "
                        + "pinned. The 3-button bar is not hidden by Game Mode; games that use immersive mode hide "
                        + "it themselves.\n\n"
                        + "To leave: hold Volume Up + Volume Down together for about 1 second. A confirmation overlay "
                        + "appears over the pinned game. Keep Playing returns to the game; End Game Mode unpins and "
                        + "restores everything. Single Volume Up/Down presses still work normally; the combination is read passively from the physical input device.\n\n"
                        + "Bypass charging and the FocalTech touch guard need root and can be switched off above. "
                        + "They are skipped when root is not available. Shizuku and root do not survive a reboot.\n\n"
                        + "No system app, no Device Owner, no account removal. AI-assisted build; verify before relying on it.",
                13, "#94A3B8", false);
        help.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams helpLp = matchWrap();
        helpLp.topMargin = dp(8);
        helpCard.addView(help, helpLp);
        LinearLayout.LayoutParams helpCardLp = matchWrap();
        helpCardLp.topMargin = dp(14);
        root.addView(helpCard, helpCardLp);

        scroll.addView(root);
        return scroll;
    }

    private void loadState() {
        String pkg = Prefs.str(this, Prefs.GAME_PKG, "");
        String label = Prefs.str(this, Prefs.GAME_LABEL, "");
        if (label == null || label.isEmpty() || "null".equals(label)) {
            label = GameModeController.label(this, pkg);
        }
        boolean hasGame = pkg != null && !pkg.isEmpty();
        gameTitle.setText(hasGame && !label.isEmpty() ? label : "No game selected");
        gamePackage.setText(hasGame ? pkg : "Pick an installed game to pin.");
        navSwitchBox.setChecked(Prefs.bool(this, Prefs.SWITCH_NAV, true));
        autoBypassBox.setChecked(Prefs.bool(this, Prefs.AUTO_BYPASS, true));
        touchGuardBox.setChecked(Prefs.bool(this, Prefs.TOUCH_GUARD, true));
        batteryText.setText(BatteryInfo.read(this).describe());
        String status = Prefs.str(this, Prefs.LAST_STATUS, "");
        boolean active = Prefs.isActive(this) && GameModeService.isRunning();
        if (!active && (status == null || status.isEmpty() || status.startsWith("Pinned "))) {
            status = hasGame && label != null && !label.isEmpty()
                    ? "Selected " + label + ". Not pinned."
                    : "No session yet.";
        }
        lastStatus.setText(status);
        activeCard.setVisibility(active ? LinearLayout.VISIBLE : LinearLayout.GONE);
        if (active) {
            String activeGame = label == null || label.isEmpty() ? pkg : label;
            activeText.setText(activeGame + " is pinned. Hold Vol Up + Vol Down for the exit confirmation.");
        }
        updateStartEnabled(hasGame, active);
    }

    private void updateStartEnabled(boolean hasGame, boolean active) {
        if (startButton != null) {
            startButton.setEnabled(Privilege.isReady() && hasGame && !active);
            startButton.setAlpha(startButton.isEnabled() ? 1f : 0.45f);
        }
    }

    private void refreshPrivilege() {
        if (executor.isShutdown()) {
            return;
        }
        executor.execute(() -> {
            Privilege.refresh();
            runOnUiThread(() -> {
                updatePrivilegeUi();
                if (Prefs.bool(this, Prefs.PENDING_RESTORE, false)
                        && !GameModeService.isRunning()) {
                    executor.execute(() -> {
                        SessionOps.recoverIfPending(this);
                        runOnUiThread(this::loadState);
                    });
                }
            });
        });
    }

    private void updatePrivilegeUi() {
        privilegeTitle.setText(Privilege.label());
        privilegeDetail.setText(Privilege.detail());
        if (Privilege.isRoot()) {
            privilegeTitle.setTextColor(color("#34D399"));
        } else if (Privilege.isReady()) {
            privilegeTitle.setTextColor(color("#FBBF24"));
        } else {
            privilegeTitle.setTextColor(color("#F87171"));
        }
        boolean alive = Privilege.shizukuAlive();
        boolean granted = Privilege.shizukuGranted();
        grantShizuku.setEnabled(alive && !granted);
        grantShizuku.setAlpha(grantShizuku.isEnabled() ? 1f : 0.45f);
        grantShizuku.setText(granted ? "Shizuku granted" : "Grant Shizuku");
        String pkg = Prefs.str(this, Prefs.GAME_PKG, "");
        updateStartEnabled(pkg != null && !pkg.isEmpty(), Prefs.isActive(this));
    }

    private void grantShizuku() {
        if (!Privilege.shizukuAlive()) {
            Toast.makeText(this, "Start Shizuku first (ADB/root), then tap Refresh.", Toast.LENGTH_LONG).show();
            return;
        }
        if (Privilege.shizukuGranted()) {
            refreshPrivilege();
            return;
        }
        Privilege.requestShizuku(REQ_SHIZUKU);
        Toast.makeText(this, "Approve the Shizuku permission prompt.", Toast.LENGTH_SHORT).show();
    }

    private void pickGame() {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_LAUNCHER);
        PackageManager pm = getPackageManager();
        List<ResolveInfo> resolved;
        if (Build.VERSION.SDK_INT >= 33) {
            resolved = pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0));
        } else {
            resolved = pm.queryIntentActivities(intent, 0);
        }
        List<AppEntry> apps = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (ResolveInfo ri : resolved) {
            ActivityInfo ai = ri.activityInfo;
            if (ai == null || getPackageName().equals(ai.packageName) || !seen.add(ai.packageName)) {
                continue;
            }
            CharSequence label = ri.loadLabel(pm);
            String name = label == null ? ai.packageName : label.toString();
            String component = new ComponentName(ai.packageName, ai.name).flattenToString();
            apps.add(new AppEntry(name, ai.packageName, component));
        }
        Collections.sort(apps, (a, b) -> a.label.toLowerCase(Locale.US)
                .compareTo(b.label.toLowerCase(Locale.US)));
        if (apps.isEmpty()) {
            Toast.makeText(this, "No launchable apps found.", Toast.LENGTH_SHORT).show();
            return;
        }
        String currentPkg = Prefs.str(this, Prefs.GAME_PKG, "");
        int checked = -1;
        String[] labels = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) {
            AppEntry app = apps.get(i);
            labels[i] = app.label + "\n" + app.pkg;
            if (app.pkg.equals(currentPkg)) {
                checked = i;
            }
        }
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Choose a game")
                .setSingleChoiceItems(labels, checked, (d, which) -> {
                    AppEntry app = apps.get(which);
                    SharedPreferences.Editor editor = Prefs.sp(this).edit()
                            .putString(Prefs.GAME_PKG, app.pkg)
                            .putString(Prefs.GAME_LABEL, app.label)
                            .putString(Prefs.GAME_COMPONENT, app.component);
                    if (!Prefs.isActive(this)) {
                        editor.putString(Prefs.LAST_STATUS,
                                "Selected " + app.label + ". Not pinned.");
                    }
                    editor.apply();
                    loadState();
                    d.dismiss();
                })
                .setNegativeButton("Cancel", null)
                .create();
        dialog.show();
    }

    private void startGameMode() {
        if (!Privilege.isReady()) {
            Toast.makeText(this, "Start Shizuku or grant root first.", Toast.LENGTH_LONG).show();
            return;
        }
        String pkg = Prefs.str(this, Prefs.GAME_PKG, "");
        if (pkg == null || pkg.isEmpty()) {
            Toast.makeText(this, "Choose a game first.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQ_NOTIFICATIONS);
        }
        Intent service = new Intent(this, GameModeService.class)
                .setAction(GameModeService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(service);
        } else {
            startService(service);
        }
        finish();
    }

    private void confirmStopFromApp() {
        new AlertDialog.Builder(this)
                .setTitle("End Game Mode?")
                .setMessage("Unpin the game, restore navigation and charging settings, and leave Game Mode?")
                .setPositiveButton("End Game Mode", (d, w) -> {
                    startService(new Intent(this, GameModeService.class)
                            .setAction(GameModeService.ACTION_STOP));
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    private LinearLayout card() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color("#151B23"));
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(1), color("#334155"));
        layout.setBackground(bg);
        return layout;
    }

    private TextView sectionHeader(String text) {
        TextView view = text(text, 11, "#22D3EE", true);
        view.setLetterSpacing(0.12f);
        return view;
    }

    private TextView text(String value, float size, String hex, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color(hex));
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    private CheckBox check(String text) {
        CheckBox box = new CheckBox(this);
        box.setText(text);
        box.setTextSize(14);
        box.setTextColor(color("#CBD5E1"));
        box.setButtonTintList(ColorStateList.valueOf(color("#8B5CF6")));
        box.setPadding(0, dp(2), 0, dp(2));
        return box;
    }

    private Button button(String text, String bg, String fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(color(fg));
        b.setPadding(dp(10), 0, dp(10), 0);
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color(bg));
        drawable.setCornerRadius(dp(12));
        drawable.setStroke(dp(1), color(bg.equals("#8B5CF6") ? "#A78BFA" : "#334155"));
        b.setBackground(drawable);
        b.setStateListAnimator(null);
        return b;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private int color(String hex) {
        return Color.parseColor(hex);
    }

    private static final class AppEntry {
        final String label;
        final String pkg;
        final String component;

        AppEntry(String label, String pkg, String component) {
            this.label = label;
            this.pkg = pkg;
            this.component = component;
        }
    }
}
