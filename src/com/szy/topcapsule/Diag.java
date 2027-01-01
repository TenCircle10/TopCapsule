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
        // 无 Context 时返回中文占位，report() 会覆盖为本地化文本
        if (LINES.isEmpty()) return "(暂无运行日志)\n";
        StringBuilder sb = new StringBuilder();
        for (String l : LINES) sb.append(l).append('\n');
        return sb.toString();
    }

    public static synchronized void clear() { LINES.clear(); }

    /** 生成完整诊断报告：设备、版本、权限状态、关键设置、最近异常与运行日志 */
    public static String report(Context c) {
        StringBuilder sb = new StringBuilder(4096);
        sb.append(Loc.t(c, "==== 顶栏胶囊（TopCapsule）诊断报告 ====\n"));
        sb.append(Loc.t(c, "生成时间: ")).append(new Date().toString()).append('\n');
        sb.append(Loc.t(c, "应用版本: ")).append(version(c)).append('\n');

        DeviceProfile p = new DeviceProfile(c);
        sb.append(Loc.t(c, "机型: ")).append(android.os.Build.MANUFACTURER).append(' ')
                .append(android.os.Build.MODEL).append(" / Android ")
                .append(android.os.Build.VERSION.RELEASE)
                .append(" (SDK ").append(p.sdkLevel).append(")\n");
        sb.append(Loc.t(c, "屏幕: ")).append(p.screenWdp).append("x").append(p.screenHdp)
                .append("dp, ").append(p.densityDpi).append("dpi\n");
        sb.append("ABI: ").append(android.os.Build.SUPPORTED_ABIS.length > 0
                ? android.os.Build.SUPPORTED_ABIS[0] : "-").append('\n');

        SettingsStore st = new SettingsStore(c);
        sb.append(Loc.t(c, "无障碍服务: ")).append(Loc.t(c, IslandAccessibilityService.isConnected() ? "已连接" : "未连接")).append('\n');
        sb.append(Loc.t(c, "通知使用权: ")).append(Loc.t(c, IslandNotificationListener.isConnected() ? "已连接" : "未连接")).append('\n');
        boolean dnd = false;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            dnd = nm != null && nm.isNotificationPolicyAccessGranted();
        } catch (Throwable ignored) {}
        sb.append(Loc.t(c, "勿扰授权: ")).append(Loc.t(c, dnd ? "已授权" : "未授权")).append('\n');
        sb.append(Loc.t(c, "安全模式: ")).append(st.safeMode() ? Loc.t(c, "开启（已暂停绘制）") : Loc.t(c, "关")).append('\n');
        int lang = st.language();
        sb.append(Loc.t(c, "语言: ")).append(lang == SettingsStore.LANG_ZH ? "简体中文"
                : lang == SettingsStore.LANG_EN ? "English" : Loc.t(c, "跟随系统")).append('\n');

        sb.append(Loc.t(c, "\n---- 关键设置 ----\n"));
        String[] themeNames = {"深色", "浅色", "毛玻璃", "跟随封面", "液态玻璃"};
        int th = st.theme();
        sb.append(Loc.t(c, "主题: ")).append(th >= 0 && th < themeNames.length
                ? Loc.t(c, themeNames[th]) : String.valueOf(th)).append('\n');
        sb.append(Loc.t(c, "偏移: x=")).append(st.offsetX()).append("dp y=").append(st.offsetY()).append("dp\n");
        sb.append(Loc.t(c, "宽度缩放: ")).append(Math.round(st.widthScale() * 100)).append("%\n");
        sb.append(Loc.t(c, "背景不透明度: ")).append(Math.round(st.bgAlpha() * 100)).append("%\n");
        sb.append(Loc.t(c, "圆角缩放: ")).append(Math.round(st.radiusScale() * 100)).append("%\n");
        sb.append(Loc.t(c, "字号缩放: ")).append(Math.round(st.fontScale() * 100)).append("%\n");
        sb.append(Loc.t(c, "液态玻璃: 强度 ")).append(Math.round(st.lgIntensity() * 100)).append("% ")
                .append(Loc.t(c, "速度 ")).append(Math.round(st.lgSpeed() * 100)).append("%\n");
        sb.append(Loc.t(c, "空闲时钟: ")).append(st.clockEnabled()
                ? (st.clockDate() ? Loc.t(c, "开(含日期)") : Loc.t(c, "开")) : Loc.t(c, "关")).append('\n');
        sb.append(Loc.t(c, "时钟格式: ")).append(st.clock12h() ? Loc.t(c, "12 小时制") : Loc.t(c, "24 小时制"))
                .append(st.clockSeconds() ? Loc.t(c, "（含秒）") : "").append('\n');
        sb.append(Loc.t(c, "空闲封面: ")).append(st.idleCover() ? Loc.t(c, "开") : Loc.t(c, "关")).append('\n');
        String[] filterNames = {"关闭", "白名单", "黑名单"};
        int fm = st.appFilterMode();
        sb.append(Loc.t(c, "应用过滤: ")).append(fm == 0 ? Loc.t(c, "关")
                : fm >= 0 && fm < filterNames.length ? Loc.t(c, filterNames[fm]) : String.valueOf(fm)).append('\n');
        sb.append(Loc.t(c, "勿扰时段: ")).append(st.dndEnabled() ? fmtMin(st.dndStartMin()) + " - " + fmtMin(st.dndEndMin()) : Loc.t(c, "关")).append('\n');
        sb.append(Loc.t(c, "手势(单击/双击/长按): ")).append(st.gestureClick()).append('/')
                .append(st.gestureDouble()).append('/').append(st.gestureLong()).append('\n');
        StringBuilder qb = new StringBuilder();
        for (String k : st.quickButtons()) { if (qb.length() > 0) qb.append(','); qb.append(k); }
        sb.append(Loc.t(c, "快捷按钮: ")).append(qb).append('\n');
        sb.append(Loc.t(c, "分应用外观: ")).append(st.appLookCount()).append(' ').append(Loc.t(c, "个应用")).append('\n');

        sb.append(Loc.t(c, "\n---- 上次异常 ----\n"));
        String crash = IslandApp.last(c);
        if (crash == null || crash.isEmpty()) {
            sb.append(Loc.t(c, "(无记录)\n"));
        } else {
            sb.append(crash.length() > 2000 ? crash.substring(0, 2000) + Loc.t(c, "\n…(已截断)") : crash).append('\n');
        }

        sb.append(Loc.t(c, "\n---- 运行日志（最近 ")).append(MAX_LINES).append(Loc.t(c, " 条） ----\n"));
        if (LINES.isEmpty()) sb.append(Loc.t(c, "(暂无运行日志)\n")); else sb.append(dumpLogs());
        sb.append(Loc.t(c, "\n==== 报告结束 ====\n"));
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
            cm.setPrimaryClip(ClipData.newPlainText(Loc.t(c, "TopCapsule 诊断日志"), text));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}
