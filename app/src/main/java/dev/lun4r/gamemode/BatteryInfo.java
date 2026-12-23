package dev.lun4r.gamemode;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;

public final class BatteryInfo {
    public final int level;
    public final int plugged;
    public final int status;
    public final int tempTenths;

    private BatteryInfo(int level, int plugged, int status, int tempTenths) {
        this.level = level;
        this.plugged = plugged;
        this.status = status;
        this.tempTenths = tempTenths;
    }

    public static BatteryInfo read(Context context) {
        Intent intent = context.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (intent == null) {
            return new BatteryInfo(-1, 0, BatteryManager.BATTERY_STATUS_UNKNOWN, 0);
        }
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int percent = (level >= 0 && scale > 0) ? Math.round(level * 100f / scale) : -1;
        int plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        int temp = intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        return new BatteryInfo(percent, plugged, status, temp);
    }

    public boolean isPlugged() {
        return plugged != 0;
    }

    public boolean isCharging() {
        return status == BatteryManager.BATTERY_STATUS_CHARGING;
    }

    public String pluggedLabel() {
        switch (plugged) {
            case BatteryManager.BATTERY_PLUGGED_AC:
                return "AC";
            case BatteryManager.BATTERY_PLUGGED_USB:
                return "USB";
            case BatteryManager.BATTERY_PLUGGED_WIRELESS:
                return "wireless";
            case BatteryManager.BATTERY_PLUGGED_DOCK:
                return "dock";
            default:
                return "battery";
        }
    }

    public String describe() {
        String levelText = level < 0 ? "battery ?" : level + "%";
        String state = isCharging() ? "charging" : (isPlugged() ? "plugged, not charging" : "on battery");
        return levelText + " · " + pluggedLabel() + " · " + state
                + " · " + String.format(java.util.Locale.US, "%.1f°C", tempTenths / 10f);
    }
}
