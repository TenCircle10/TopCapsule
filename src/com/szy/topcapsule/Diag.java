package com.szy.topcapsule;

import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageInfo;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * 诊断日志：内存环形缓冲 + 一键生成报告，便于把问题反馈给开发者。
 * 所有内容仅保存在本机内存/剪贴板，由用户主动分享，应用不会自动上传任何数据。
 */
public final class Diag {

    private static final int MAX_LINES = 240;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static final SimpleDateFormat TS =
            new SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault());

    private Diag() {}

    public static synchronized void log(String tag, String msg) {
        try {
            LINES.addLast(TS.format(new Date()) + " " + tag + ": " + msg);
            while (LINES.size() > MAX_LINES) LINES.removeFirst();
        } catch (Throwable ignored) {}
    }

    public static void log(String tag, String msg, Throwable t) {
        String extra = t == null ? "" : " -> " + t.getClass().getSimpleName() + ": " + t.getMessage();
        log(tag, msg + extra);
    }

    public static synchronized String dumpLogs() {
        if (LINES.isEmpty()) return "(暂无运行日志)\n";
        StringBuilder sb = new StringBuilder();
        for (String l : LINES) sb.append(l).append('\n');
        return sb.toString();
    }

    public static synchronized void clear() { LINES.clear(); }

    /** 生成完整诊断报告：设备、版本、权限状态、关键设置、最近异常与运行日志 */
    public static String report(Context c) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append("==== 顶栏胶囊（TopCapsule）诊断报告 ====\n");
        sb.append("生成时间: ").append(new Date().toString()).append('\n');
        sb.append("应用版本: ").append(version(c)).append('\n');

        DeviceProfile p = new DeviceProfile(c);
        sb.append("机型: ").append(android.os.Build.MANUFACTURER).append(' ')
                .append(android.os.Build.MODEL).append(" / Android ")
                .append(android.os.Build.VERSION.RELEASE)
                .append(" (SDK ").append(p.sdkLevel).append(")\n");
        sb.append("屏幕: ").append(p.screenWdp).append("x").append(p.screenHdp)
                .append("dp, ").append(p.densityDpi).append("dpi\n");
        sb.append("ABI: ").append(android.os.Build.SUPPORTED_ABIS.length > 0
                ? android.os.Build.SUPPORTED_ABIS[0] : "-").append('\n');

        SettingsStore st = new SettingsStore(c);
        sb.append("无障碍服务: ").append(IslandAccessibilityService.isConnected() ? "已连接" : "未连接").append('\n');
        sb.append("通知使用权: ").append(IslandNotificationListener.isConnected() ? "已连接" : "未连接").append('\n');
        boolean dnd = false;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            dnd = nm != null && nm.isNotificationPolicyAccessGranted();
        } catch (Throwable ignored) {}
        sb.append("勿扰授权: ").append(dnd ? "已授权" : "未授权").append('\n');
        sb.append("安全模式: ").append(st.safeMode() ? "开启（已暂停绘制）" : "关闭").append('\n');

        sb.append("\n---- 关键设置 ----\n");
        String[] themeNames = {"深色", "浅色", "毛玻璃", "跟随封面", "液态玻璃"};
        int th = st.theme();
        sb.append("主题: ").append(th >= 0 && th < themeNames.length ? themeNames[th] : String.valueOf(th)).append('\n');
        sb.append("偏移: x=").append(st.offsetX()).append("dp y=").append(st.offsetY()).append("dp\n");
        sb.append("宽度缩放: ").append(Math.round(st.widthScale() * 100)).append("%\n");
        sb.append("背景不透明度: ").append(Math.round(st.bgAlpha() * 100)).append("%\n");
        sb.append("圆角缩放: ").append(Math.round(st.radiusScale() * 100)).append("%\n");
        sb.append("字号缩放: ").append(Math.round(st.fontScale() * 100)).append("%\n");
        sb.append("空闲时钟: ").append(st.clockEnabled() ? (st.clockDate() ? "开(含日期)" : "开") : "关").append('\n');
        sb.append("空闲封面: ").append(st.idleCover() ? "开" : "关").append('\n');
        String[] filterNames = {"关闭", "白名单", "黑名单"};
        int fm = st.appFilterMode();
        sb.append("应用过滤: ").append(fm >= 0 && fm < filterNames.length ? filterNames[fm] : String.valueOf(fm)).append('\n');
        sb.append("勿扰时段: ").append(st.dndEnabled() ? fmtMin(st.dndStartMin()) + " - " + fmtMin(st.dndEndMin()) : "关").append('\n');
        sb.append("手势(单击/双击/长按): ").append(st.gestureClick()).append('/')
                .append(st.gestureDouble()).append('/').append(st.gestureLong()).append('\n');

        sb.append("\n---- 上次异常 ----\n");
        String crash = IslandApp.last(c);
        if (crash == null || crash.isEmpty()) {
            sb.append("(无记录)\n");
        } else {
            sb.append(crash.length() > 2000 ? crash.substring(0, 2000) + "\n…(已截断)" : crash).append('\n');
        }

        sb.append("\n---- 运行日志（最近 ").append(MAX_LINES).append(" 条） ----\n");
        sb.append(dumpLogs());
        sb.append("\n==== 报告结束 ====\n");
        return sb.toString();
    }

    private static String version(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Throwable t) {
            return "1.0.0";
        }
    }

    private static String fmtMin(int m) {
        int h = (m / 60) % 24, mm = m % 60;
        return String.format(Locale.getDefault(), "%02d:%02d", h, mm);
    }

    /** 复制文本到剪贴板，返回是否成功 */
    public static boolean copy(Context c, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null) return false;
            cm.setPrimaryClip(ClipData.newPlainText("TopCapsule 诊断日志", text));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
