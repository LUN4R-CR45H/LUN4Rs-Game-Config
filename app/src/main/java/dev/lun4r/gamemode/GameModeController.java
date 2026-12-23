package dev.lun4r.gamemode;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.util.Log;

public final class GameModeController {
    private static final String TAG = "GameModeController";
    private static final String SHIZUKU_PACKAGE = "moe.shizuku.privileged.api";

    private GameModeController() {
    }

    public static boolean launchGame(Context context) {
        String pkg = Prefs.str(context, Prefs.GAME_PKG, "");
        String component = Prefs.str(context, Prefs.GAME_COMPONENT, "");
        Intent intent = null;
        if (pkg != null && !pkg.isEmpty()) {
            intent = context.getPackageManager().getLaunchIntentForPackage(pkg);
        }
        if (intent == null && component != null && !component.isEmpty()) {
            ComponentName cn = ComponentName.unflattenFromString(component);
            if (cn != null) {
                intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_LAUNCHER);
                intent.setComponent(cn);
            }
        }
        if (intent == null) {
            return false;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        try {
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            Log.w(TAG, "launchGame failed", t);
            return false;
        }
    }

    public static boolean launchGameShell(Context context) {
        String component = Prefs.str(context, Prefs.GAME_COMPONENT, "");
        if (component == null || component.isEmpty()) {
            return false;
        }
        ComponentName cn = ComponentName.unflattenFromString(component);
        if (cn == null) {
            return false;
        }
        Privilege.Result result = Privilege.run(
                "am start -n " + cn.flattenToShortString(), 3500);
        return result.ok() && !result.stdout.contains("Error");
    }

    public static void launchMain(Context context) {
        Intent intent = new Intent(context, MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_CLEAR_TOP
                | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        try {
            context.startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "launchMain failed", t);
        }
    }

    public static void openShizuku(Context context) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(SHIZUKU_PACKAGE);
        if (intent == null) {
            return;
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Throwable t) {
            Log.w(TAG, "openShizuku failed", t);
        }
    }

    public static String launchComponent(Context context, String pkg) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(pkg);
        if (intent == null || intent.getComponent() == null) {
            return "";
        }
        return intent.getComponent().flattenToString();
    }

    public static String label(Context context, String pkg) {
        if (pkg == null || pkg.isEmpty()) {
            return "";
        }
        try {
            PackageManager pm = context.getPackageManager();
            CharSequence label = pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0));
            return label == null ? pkg : label.toString();
        } catch (Throwable t) {
            return pkg;
        }
    }
}
