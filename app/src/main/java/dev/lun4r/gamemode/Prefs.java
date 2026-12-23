package dev.lun4r.gamemode;

import android.content.Context;
import android.content.SharedPreferences;

public final class Prefs {
    private static final String NAME = "game_mode";

    public static final String ACTIVE = "active";
    public static final String GAME_PKG = "game_pkg";
    public static final String GAME_COMPONENT = "game_component";
    public static final String GAME_LABEL = "game_label";
    public static final String AUTO_BYPASS = "auto_bypass";
    public static final String TOUCH_GUARD = "touch_guard";
    public static final String SWITCH_NAV = "switch_nav";
    public static final String NAV_CHANGED = "nav_changed";
    public static final String APPLIED = "applied";
    public static final String PENDING_RESTORE = "pending_restore";
    public static final String LAST_STATUS = "last_status";

    public static final String ORIG_NAV_MODE = "orig_nav_mode";
    public static final String ORIG_A11Y_SERVICES = "orig_a11y_services";
    public static final String ORIG_A11Y_ENABLED = "orig_a11y_enabled";

    public static final String UI_STYLE = "ui_style";
    public static final String SETUP_DONE = "setup_done";
    public static final String THEME_MODE = "theme_mode";
    public static final String WALLPAPER_ACCENT = "wallpaper_accent";

    public static final String FTS_DIR = "fts_dir";
    public static final String ORIG_EDGEPALM = "orig_edgepalm";
    public static final String ORIG_CHARGER = "orig_charger";
    public static final String ORIG_ESD = "orig_esd";
    public static final String TOUCH_GUARD_APPLIED = "touch_guard_applied";
    public static final String ORIG_CURRENT_CMD = "orig_current_cmd";
    public static final String ORIG_EN_POWER_PATH = "orig_en_power_path";
    public static final String BYPASS_ACTIVE = "bypass_active";
    public static final String ORIG_DISABLE = "orig_disable";
    public static final String BYPASS_METHOD = "bypass_method";

    private Prefs() {
    }

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public static boolean isActive(Context c) {
        return sp(c).getBoolean(ACTIVE, false);
    }

    public static void setActive(Context c, boolean active) {
        sp(c).edit().putBoolean(ACTIVE, active).apply();
    }

    public static boolean bool(Context c, String key, boolean def) {
        return sp(c).getBoolean(key, def);
    }

    public static String str(Context c, String key, String def) {
        return sp(c).getString(key, def);
    }

    public static void putString(Context c, String key, String value) {
        sp(c).edit().putString(key, value == null ? "null" : value).apply();
    }

    public static void setStatus(Context c, String value) {
        sp(c).edit().putString(LAST_STATUS, value).apply();
    }
}
