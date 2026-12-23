package dev.lun4r.gamemode;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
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
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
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
    private UiTheme theme;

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
        theme = UiTheme.read(this);
        setContentView(buildUi());
        applySystemBars();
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
        if (theme.expressive) {
            GradientDrawable page = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{theme.bg, UiTheme.mix(theme.bg, theme.accentContainer, 0.55f)});
            scroll.setBackground(page);
        } else {
            scroll.setBackgroundColor(theme.bg);
        }

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(theme.expressive ? 16 : 20), dp(theme.expressive ? 18 : 26),
                dp(theme.expressive ? 16 : 20), dp(34));
        addHeader(root);

        activeCard = card();
        TextView activeLabel = text("GAME MODE ACTIVE", 11, theme.highlight, true);
        activeLabel.setLetterSpacing(0.12f);
        activeCard.addView(activeLabel);
        activeText = text("The selected game is pinned. Hold Volume Up + Volume Down to show the exit confirmation.", 14, theme.textSoft, false);
        LinearLayout.LayoutParams activeTextLp = matchWrap();
        activeTextLp.topMargin = dp(6);
        activeCard.addView(activeText, activeTextLp);
        LinearLayout activeButtons = new LinearLayout(this);
        activeButtons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams activeBtnsLp = matchWrap();
        activeBtnsLp.topMargin = dp(12);
        Button resume = button("Return to Game", theme.accent, theme.onAccent);
        resume.setOnClickListener(v -> {
            if (!GameModeController.launchGame(this)) {
                GameModeController.launchGameShell(this);
            }
        });
        Button stop = button("End Game Mode", theme.dangerContainer, theme.error);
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
        privilegeTitle = text("Checking…", 19, theme.text, true);
        LinearLayout.LayoutParams ptLp = matchWrap();
        ptLp.topMargin = dp(8);
        privCard.addView(privilegeTitle, ptLp);
        privilegeDetail = text("", 13, theme.muted, false);
        LinearLayout.LayoutParams pdLp = matchWrap();
        pdLp.topMargin = dp(4);
        privCard.addView(privilegeDetail, pdLp);

        LinearLayout privButtons = new LinearLayout(this);
        privButtons.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams pbLp = matchWrap();
        pbLp.topMargin = dp(12);
        grantShizuku = button("Grant Shizuku", theme.surface2, theme.text);
        grantShizuku.setOnClickListener(v -> grantShizuku());
        Button openShizuku = button("Open Shizuku", theme.surface2, theme.text);
        openShizuku.setOnClickListener(v -> GameModeController.openShizuku(this));
        Button refresh = button("Refresh", theme.surface2, theme.text);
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
        gameTitle = text("No game selected", 19, theme.text, true);
        LinearLayout.LayoutParams gtLp = matchWrap();
        gtLp.topMargin = dp(8);
        gameCard.addView(gameTitle, gtLp);
        gamePackage = text("", 12, theme.muted, false);
        LinearLayout.LayoutParams gpLp = matchWrap();
        gpLp.topMargin = dp(2);
        gameCard.addView(gamePackage, gpLp);
        Button pick = button("Choose Game", theme.surface2, theme.text);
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
        batteryText = text("", 14, theme.textSoft, false);
        LinearLayout.LayoutParams batLp = matchWrap();
        batLp.topMargin = dp(8);
        stateCard.addView(batteryText, batLp);
        lastStatus = text("", 13, theme.muted, false);
        LinearLayout.LayoutParams stLp = matchWrap();
        stLp.topMargin = dp(6);
        stateCard.addView(lastStatus, stLp);
        LinearLayout.LayoutParams stateCardLp = matchWrap();
        stateCardLp.topMargin = dp(14);
        root.addView(stateCard, stateCardLp);

        startButton = button("Start Game Mode", theme.accent, theme.onAccent);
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
                13, theme.muted, false);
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
            privilegeTitle.setTextColor(theme.success);
        } else if (Privilege.isReady()) {
            privilegeTitle.setTextColor(theme.warning);
        } else {
            privilegeTitle.setTextColor(theme.error);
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

    private void applySystemBars() {
        Window window = getWindow();
        window.setBackgroundDrawable(new ColorDrawable(theme.bg));
        window.setStatusBarColor(theme.bg);
        window.setNavigationBarColor(theme.bg);
        View decor = window.getDecorView();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController controller = decor.getWindowInsetsController();
            if (controller != null) {
                int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(theme.light ? mask : 0, mask);
            }
        } else {
            int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (theme.light) {
                flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            }
            decor.setSystemUiVisibility(flags);
        }
    }

    private void addHeader(LinearLayout root) {
        if (theme.expressive) {
            LinearLayout hero = new LinearLayout(this);
            hero.setOrientation(LinearLayout.VERTICAL);
            hero.setPadding(dp(24), dp(20), dp(16), dp(24));
            GradientDrawable bg = new GradientDrawable(
                    GradientDrawable.Orientation.TL_BR,
                    new int[]{theme.accentContainer, theme.surface});
            bg.setCornerRadius(dp(32));
            bg.setStroke(dp(1), theme.accentBorder);
            hero.setBackground(bg);

            LinearLayout headerRow = new LinearLayout(this);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            headerRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout titleColumn = new LinearLayout(this);
            titleColumn.setOrientation(LinearLayout.VERTICAL);
            TextView kicker = text("ANDROID GAME CONFIG", 11, theme.accent, true);
            kicker.setLetterSpacing(0.14f);
            titleColumn.addView(kicker);
            TextView title = text("LUN4R's Game Config", 31, theme.text, true);
            LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            titleLp.topMargin = dp(8);
            titleColumn.addView(title, titleLp);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            headerRow.addView(titleColumn, colLp);
            Button menu = menuButton();
            menu.setOnClickListener(this::showOverflowMenu);
            LinearLayout.LayoutParams menuLp = new LinearLayout.LayoutParams(dp(46), dp(46));
            menuLp.leftMargin = dp(8);
            menuLp.topMargin = dp(2);
            headerRow.addView(menu, menuLp);
            hero.addView(headerRow, matchWrap());

            TextView subtitle = text("Modern · screen pinning · volume-key exit",
                    14, theme.muted, false);
            LinearLayout.LayoutParams subLp = matchWrap();
            subLp.topMargin = dp(6);
            hero.addView(subtitle, subLp);
            root.addView(hero, matchWrap());
        } else {
            LinearLayout headerRow = new LinearLayout(this);
            headerRow.setOrientation(LinearLayout.HORIZONTAL);
            headerRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout titleColumn = new LinearLayout(this);
            titleColumn.setOrientation(LinearLayout.VERTICAL);
            TextView title = text("LUN4R's Game Config", 28, theme.text, true);
            titleColumn.addView(title);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            headerRow.addView(titleColumn, colLp);
            Button menu = menuButton();
            menu.setOnClickListener(this::showOverflowMenu);
            headerRow.addView(menu, new LinearLayout.LayoutParams(dp(46), dp(46)));
            root.addView(headerRow, matchWrap());
            TextView subtitle = text("Legacy · system screen pinning · volume-key exit",
                    14, theme.muted, false);
            LinearLayout.LayoutParams subLp = matchWrap();
            subLp.topMargin = dp(4);
            root.addView(subtitle, subLp);
        }
    }

    private Button menuButton() {
        Button button = new Button(this);
        button.setText("⋮");
        button.setContentDescription("More options");
        button.setAllCaps(false);
        button.setTextSize(22);
        button.setTextColor(theme.text);
        button.setPadding(0, 0, 0, dp(2));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface2);
        bg.setCornerRadius(dp(23));
        bg.setStroke(dp(1), theme.border);
        button.setBackground(bg);
        button.setStateListAnimator(null);
        return button;
    }

    private void showOverflowMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenu().add(0, 1, 0, "Appearance");
        popup.getMenu().add(0, 2, 1, "About");
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == 1) {
                showAppearanceDialog();
                return true;
            }
            if (item.getItemId() == 2) {
                showAboutDialog();
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void showAppearanceDialog() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(2), 0, dp(2), 0);
        String style = Prefs.str(this, Prefs.UI_STYLE, UiTheme.STYLE_EXPRESSIVE);
        String mode = Prefs.str(this, Prefs.THEME_MODE, UiTheme.THEME_DARK);
        boolean wallpaper = Prefs.bool(this, Prefs.WALLPAPER_ACCENT, false);
        addChoiceRow(content, "UI STYLE",
                new String[]{"Legacy", "Modern"},
                new String[]{UiTheme.STYLE_LEGACY, UiTheme.STYLE_EXPRESSIVE},
                style, Prefs.UI_STYLE);
        addChoiceRow(content, "THEME",
                new String[]{"Dark", "Light"},
                new String[]{UiTheme.THEME_DARK, UiTheme.THEME_LIGHT},
                mode, Prefs.THEME_MODE);
        addChoiceRow(content, "ACCENT",
                new String[]{"Default", "Wallpaper (Material You)"},
                new String[]{"default", "wallpaper"},
                wallpaper ? "wallpaper" : "default", Prefs.WALLPAPER_ACCENT);
        TextView note = text(
                "Modern uses Material 3 Expressive styling. Wallpaper accent uses Android's "
                        + "dynamic system palette on Android 12+ and falls back to default when unavailable.",
                12, theme.muted, false);
        note.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams noteLp = matchWrap();
        noteLp.topMargin = dp(12);
        content.addView(note, noteLp);
        showThemedDialog("Appearance", content);
    }

    private void showAboutDialog() {
        String version = "1.4.0";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
        }
        String message = "AI-assisted coding warning: LUN4R's Game Config was built with substantial AI "
                + "coding assistance under human direction and tested on the target tablet. Review the "
                + "source and use it at your own risk — especially root-level charging and touchscreen "
                + "changes, which are experimental.\n\n"
                + "LUN4R's Game Config is a regular (non-system) Android app for guided game sessions on "
                + "tablets. It uses Android Screen Pinning, filters navigation keys, provides a Volume Up + "
                + "Volume Down hold exit confirmation, and optionally switches to root-only 3-button "
                + "navigation. With root it can also apply MediaTek bypass charging and FocalTech touch "
                + "tuning while you play, then restore everything on exit.\n\n"
                + "It does not require a system-app install, Device Owner, or account removal. Shizuku or "
                + "root is required for privileged actions; Shizuku and root do not survive a reboot.\n\n"
                + "Version: " + version + "\n"
                + "License: MIT\n"
                + "Source: github.com/LUN4R-CR45H/LUN4Rs-Game-Config";
        TextView content = text(message, 14, theme.textSoft, false);
        content.setLineSpacing(dp(3), 1f);
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(true);
        LinearLayout.LayoutParams contentLp = matchWrap();
        contentLp.topMargin = dp(12);
        scroll.addView(content, contentLp);
        showThemedDialog("About", scroll);
    }

    private void showThemedDialog(String title, View body) {
        Dialog dialog = new Dialog(this);
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(dp(22), dp(20), dp(22), dp(20));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface);
        bg.setCornerRadius(dp(26));
        bg.setStroke(dp(1), theme.border);
        panel.setBackground(bg);
        panel.addView(text(title, 22, theme.text, true));
        LinearLayout.LayoutParams bodyLp = matchWrap();
        bodyLp.topMargin = dp(6);
        panel.addView(body, bodyLp);
        Button close = button("Close", theme.accent, theme.onAccent);
        close.setOnClickListener(v -> dialog.dismiss());
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        closeLp.topMargin = dp(16);
        panel.addView(close, closeLp);
        dialog.setContentView(panel);
        dialog.setOnShowListener(d -> {
            Window window = dialog.getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                int width = (int) (getResources().getDisplayMetrics().widthPixels * 0.9f);
                window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT);
            }
        });
        dialog.show();
    }

    private void addChoiceRow(LinearLayout parent, String label, String[] titles, String[] values,
                              String current, String prefKey) {
        TextView labelView = text(label, 11, theme.muted, true);
        labelView.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams labelLp = matchWrap();
        labelLp.topMargin = dp(12);
        parent.addView(labelView, labelLp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rowLp = matchWrap();
        rowLp.topMargin = dp(6);
        for (int i = 0; i < titles.length; i++) {
            final String value = values[i];
            Button chip = chipButton(titles[i], value.equals(current), () -> {
                boolean changed;
                if (Prefs.WALLPAPER_ACCENT.equals(prefKey)) {
                    boolean newValue = "wallpaper".equals(value);
                    changed = Prefs.bool(this, prefKey, false) != newValue;
                    Prefs.sp(this).edit().putBoolean(prefKey, newValue).apply();
                } else {
                    changed = !value.equals(Prefs.str(this, prefKey, ""));
                    Prefs.sp(this).edit().putString(prefKey, value).apply();
                }
                if (changed) {
                    recreate();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
            if (i > 0) {
                lp.leftMargin = dp(6);
            }
            row.addView(chip, lp);
        }
        parent.addView(row, rowLp);
    }

    private Button chipButton(String label, boolean selected, Runnable onClick) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTypeface(Typeface.DEFAULT_BOLD);
        button.setTextColor(selected ? theme.onAccent : theme.textSoft);
        button.setPadding(dp(8), 0, dp(8), 0);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(selected ? theme.accent : theme.surface2);
        bg.setCornerRadius(dp(theme.expressive ? 22 : 12));
        bg.setStroke(dp(1), selected ? theme.accentBorder : theme.border);
        button.setBackground(bg);
        button.setStateListAnimator(null);
        button.setOnClickListener(v -> onClick.run());
        return button;
    }

    private LinearLayout card() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.surface);
        bg.setCornerRadius(dp(theme.corner));
        bg.setStroke(dp(1), theme.cardStroke);
        layout.setBackground(bg);
        return layout;
    }

    private TextView sectionHeader(String text) {
        TextView view = text(text, theme.expressive ? 13 : 11, theme.highlight, true);
        view.setLetterSpacing(theme.expressive ? 0.04f : 0.12f);
        return view;
    }

    private TextView text(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return view;
    }

    private CheckBox check(String text) {
        CheckBox box = new CheckBox(this);
        box.setText(text);
        box.setTextSize(14);
        box.setTextColor(theme.textSoft);
        box.setButtonTintList(ColorStateList.valueOf(theme.accent));
        box.setPadding(0, dp(2), 0, dp(2));
        return box;
    }

    private Button button(String text, int bgColor, int fgColor) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(14);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setTextColor(fgColor);
        b.setPadding(dp(10), 0, dp(10), 0);
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(bgColor);
        drawable.setCornerRadius(dp(theme.buttonCorner));
        drawable.setStroke(dp(1), bgColor == theme.accent ? theme.accentBorder : theme.border);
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
