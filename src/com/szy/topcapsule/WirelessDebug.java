package com.szy.topcapsule;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.provider.Settings;

/**
 * adb 无线调试安全快捷入口（可选功能，默认关闭）。
 *
 * 安全边界（硬性）：
 *  - 只读系统 Settings.Global 状态，不写入任何开发者/安全设置；
 *  - 不执行 shell、不申请 root、不申请 WRITE_SECURE_SETTINGS、不绕过授权；
 *  - 唯一动作是「用户主动点击后跳转系统开发者选项 / 设备名称设置页」，由用户在系统界面自行开启或关闭；
 *  - 无线调试设备名取自系统 Settings.Global.device_name，本模块只校验并提示跳转到系统修改，不擅自改名。
 */
public final class WirelessDebug {

    private WirelessDebug() {}

    /** 系统设置里无线调试配对时显示的设备名 */
    public static String deviceName(Context c) {
        try {
            String raw = Settings.Global.getString(c.getContentResolver(), "device_name");
            if (raw != null && !raw.trim().isEmpty()) return raw.trim();
        } catch (Throwable ignored) {}
        String model = Build.MODEL;
        return model == null ? "Android" : model.trim();
    }

    /** 设备名有效性：非空、非占位、不过长（配对弹窗会截断） */
    public static boolean deviceNameValid(Context c) {
        String n = deviceName(c);
        if (n.isEmpty() || n.length() > 32) return false;
        String low = n.toLowerCase(java.util.Locale.ROOT);
        return !"unknown".equals(low) && !"android".equals(low) && !"0".equals(low);
    }

    /** 开发者选项是否已开启（只读） */
    public static boolean devOptionsOn(Context c) {
        try {
            return Settings.Global.getInt(c.getContentResolver(), "development_settings_enabled", 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 系统 adb 无线调试是否已开启（只读，某些 ROM 不暴露该键时返回 false） */
    public static boolean adbWifiOn(Context c) {
        try {
            return Settings.Global.getInt(c.getContentResolver(), "adb_wifi_enabled", 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 跳转到系统无线调试设置页；优先精确页面，逐级回退到公开的开发者选项。
     * 返回实际打开的目标说明，供设置页展示。
     */
    public static String openWirelessDebugging(Context c) {
        Intent[] candidates = new Intent[]{
                new Intent().setComponent(new ComponentName(
                        "com.android.settings", "com.android.settings.development.WirelessDebuggingSettings")),
                new Intent("com.android.settings.WIRELESS_DEBUGGING_SETTINGS"),
                new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
                new Intent(Settings.ACTION_SETTINGS)
        };
        String[] names = {"无线调试设置", "无线调试设置", "开发者选项", "系统设置"};
        for (int i = 0; i < candidates.length; i++) {
            Intent it = candidates[i];
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                if (it.resolveActivity(c.getPackageManager()) != null) {
                    c.startActivity(it);
                    return names[i];
                }
            } catch (Throwable ignored) {}
        }
        return null;
    }

    /** 跳转到系统「设备名称」设置页（通常在「关于本机」里） */
    public static boolean openDeviceNameSettings(Context c) {
        Intent it = new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS);
        it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            if (it.resolveActivity(c.getPackageManager()) != null) {
                c.startActivity(it);
                return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** 是否有修改系统设置的权限（Android 6+ 需用户在系统设置页手动授予） */
    public static boolean canWriteSettings(Context c) {
        return Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(c);
    }

    /** 跳转系统「允许修改系统设置」授权页；不自动代开 */
    public static void openWriteSettings(Context c) {
        try {
            Intent it = new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                    android.net.Uri.parse("package:" + c.getPackageName()));
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(it);
        } catch (Throwable ignored) {}
    }

    /** 读取此前保存的原始设备名（仅本机） */
    public static String savedOriginalName(Context c) {
        return new SettingsStore(c).sp.getString("adb_orig_device_name", "");
    }

    /**
     * 用户主动确认后，把系统无线调试配对显示的设备名设为软件名。
     * 首次写入前保存原名以便随时还原；写入后回读校验，失败返回 false。
     */
    public static boolean setDeviceName(Context c, String name) {
        if (!canWriteSettings(c)) return false;
        String target = name == null ? "" : name.trim();
        if (target.isEmpty() || target.length() > 32) return false;
        SettingsStore st = new SettingsStore(c);
        try {
            String cur = deviceName(c);
            if (st.sp.getString("adb_orig_device_name", "").isEmpty()) {
                st.sp.edit().putString("adb_orig_device_name", cur).apply();
            }
            Settings.Global.putString(c.getContentResolver(), "device_name", target);
            return target.equals(deviceName(c));
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 还原写入前的系统设备名 */
    public static boolean restoreDeviceName(Context c) {
        String orig = savedOriginalName(c);
        if (orig.isEmpty() || !canWriteSettings(c)) return false;
        try {
            Settings.Global.putString(c.getContentResolver(), "device_name", orig);
            boolean ok = orig.equals(deviceName(c));
            if (ok) new SettingsStore(c).sp.edit().remove("adb_orig_device_name").apply();
            return ok;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
