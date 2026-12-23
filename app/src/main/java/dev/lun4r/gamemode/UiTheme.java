package dev.lun4r.gamemode;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.os.Build;

public final class UiTheme {
    public static final String STYLE_LEGACY = "legacy";
    public static final String STYLE_EXPRESSIVE = "expressive";
    public static final String THEME_DARK = "dark";
    public static final String THEME_LIGHT = "light";

    public final boolean expressive;
    public final boolean light;
    public final boolean wallpaperAccent;

    public final int bg;
    public final int surface;
    public final int surface2;
    public final int text;
    public final int textSoft;
    public final int muted;
    public final int border;
    public final int cardStroke;
    public final int accent;
    public final int onAccent;
    public final int accentContainer;
    public final int onAccentContainer;
    public final int accentBorder;
    public final int highlight;
    public final int success;
    public final int warning;
    public final int error;
    public final int dangerContainer;
    public final int corner;
    public final int buttonCorner;

    private UiTheme(Context context, boolean expressive, boolean light, boolean wallpaperAccent) {
        this.expressive = expressive;
        this.light = light;
        this.wallpaperAccent = wallpaperAccent;

        if (light) {
            bg = Color.parseColor("#F3F5FA");
            surface = Color.parseColor("#FFFFFF");
            surface2 = Color.parseColor("#E9EDF5");
            text = Color.parseColor("#111827");
            textSoft = Color.parseColor("#334155");
            muted = Color.parseColor("#5B6472");
            border = Color.parseColor("#D6DCE8");
            success = Color.parseColor("#047857");
            warning = Color.parseColor("#B45309");
            error = Color.parseColor("#B91C1C");
            dangerContainer = Color.parseColor("#FEE2E2");
        } else {
            bg = Color.parseColor(expressive ? "#0E1116" : "#0B0F14");
            surface = Color.parseColor(expressive ? "#171C24" : "#151B23");
            surface2 = Color.parseColor(expressive ? "#232A35" : "#1E2632");
            text = Color.parseColor("#F8FAFC");
            textSoft = Color.parseColor("#CBD5E1");
            muted = Color.parseColor("#94A3B8");
            border = Color.parseColor("#334155");
            success = Color.parseColor("#34D399");
            warning = Color.parseColor("#FBBF24");
            error = Color.parseColor("#F87171");
            dangerContainer = Color.parseColor("#3B1318");
        }

        int defaultAccent = Color.parseColor("#8B5CF6");
        int dynAccent = defaultAccent;
        int dynContainer = Color.TRANSPARENT;
        if (wallpaperAccent && Build.VERSION.SDK_INT >= 31) {
            dynAccent = dynamicColor(context, android.R.color.system_accent1_500, defaultAccent);
            dynContainer = dynamicColor(context,
                    light ? android.R.color.system_accent1_100 : android.R.color.system_accent1_800,
                    Color.TRANSPARENT);
        }
        accent = dynAccent;
        onAccent = contrastOn(accent);
        accentContainer = dynContainer != Color.TRANSPARENT
                ? dynContainer
                : mix(surface, accent, light ? 0.14f : 0.22f);
        onAccentContainer = text;
        accentBorder = mix(accent, light ? Color.WHITE : Color.BLACK, 0.25f);
        highlight = wallpaperAccent ? accent
                : (light ? Color.parseColor("#0E7490") : Color.parseColor("#22D3EE"));
        cardStroke = expressive ? mix(surface, border, 0.55f) : border;
        corner = expressive ? 28 : 18;
        buttonCorner = expressive ? 26 : 12;
    }

    public static UiTheme read(Context context) {
        SharedPreferences sp = Prefs.sp(context);
        String style = sp.getString(Prefs.UI_STYLE, STYLE_EXPRESSIVE);
        String mode = sp.getString(Prefs.THEME_MODE, THEME_DARK);
        boolean wallpaper = sp.getBoolean(Prefs.WALLPAPER_ACCENT, false);
        return new UiTheme(context,
                !STYLE_LEGACY.equals(style),
                THEME_LIGHT.equals(mode),
                wallpaper);
    }

    public static int mix(int base, int overlay, float overlayAlpha) {
        float a = Math.max(0f, Math.min(1f, overlayAlpha));
        int br = Color.red(base), bg = Color.green(base), bb = Color.blue(base);
        int or = Color.red(overlay), og = Color.green(overlay), ob = Color.blue(overlay);
        int r = Math.round(br * (1f - a) + or * a);
        int g = Math.round(bg * (1f - a) + og * a);
        int b = Math.round(bb * (1f - a) + ob * a);
        return Color.rgb(r, g, b);
    }

    private static int dynamicColor(Context context, int resId, int fallback) {
        try {
            return context.getColor(resId);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static int contrastOn(int background) {
        double lum = (0.299 * Color.red(background)
                + 0.587 * Color.green(background)
                + 0.114 * Color.blue(background)) / 255.0;
        return lum > 0.62 ? Color.BLACK : Color.WHITE;
    }
}
