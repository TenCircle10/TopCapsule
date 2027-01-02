package com.szy.topcapsule;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 全局设置存取。 */
public class SettingsStore {
    private static final String P = "capsule_prefs";
    public static final String SELF_PKG = "com.szy.topcapsule";

    /** 外观主题 */
    public static final int THEME_DARK = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_GLASS = 2;
    public static final int THEME_ART = 3;
    public static final int THEME_LIQUID = 4;
    /** OLED 纯黑主题：纯黑底省电，手动选择 */
    public static final int THEME_OLED = 5;

    /** 应用过滤模式 */
    public static final int FILTER_OFF = 0;
    public static final int FILTER_WHITELIST = 1;
    public static final int FILTER_BLACKLIST = 2;

    /** 手势动作 */
    public static final int GESTURE_DEFAULT = 0;
    public static final int GESTURE_QUICK = 1;
    public static final int GESTURE_LOCK = 2;
    public static final int GESTURE_NONE = 3;

    private static int clampInt(int v, int lo, int hi) { return v < lo ? lo : (v > hi ? hi : v); }

    public final SharedPreferences sp;

    /** 默认「无干扰」屏蔽通知的包名：工具/更新/阅读/笔记类常驻或低频通知不弹胶囊 */
    private static final String[] DEFAULT_NOISE_BLOCKED = {
            "com.github.catfriend1.syncthingandroid",   // Syncthing-Fork
            "com.predidit.kazumi",                      // Kazumi
            "org.fdroid.fdroid",                        // F-Droid
            "zed.rainxch.githubstore",                  // KomiStore
            "org.nsh07.pomodoro",                       // Tomato 番茄钟
            "io.legato.kazusa",                         // Legado MD3
            "io.legado.app.release",                    // Legado 原版包名（部分分支沿用）
            "com.xnotes"                                // XNotes 手写笔记
    };
    /** 默认在胶囊显示范围中隐藏的应用：顶部有工具栏、容易与胶囊重叠的笔记应用 */
    private static final String DEFAULT_HIDE_IN = "com.xnotes";

    private final Context ctx;

    public SettingsStore(Context c) {
        ctx = c.getApplicationContext();
        sp = ctx.getSharedPreferences(P, Context.MODE_PRIVATE);
        seedDefaults();
    }

    /** 1.2 升级默认值：只执行一次，之后完全以用户设置为准 */
    private void seedDefaults() {
        if (sp.getBoolean("seed_v12", false)) return;
        SharedPreferences.Editor ed = sp.edit();
        Set<String> blocked = sp.getStringSet("notif_blocked", null);
        Set<String> nb = blocked == null ? new HashSet<String>() : new HashSet<String>(blocked);
        for (String p : DEFAULT_NOISE_BLOCKED) nb.add(p);
        ed.putStringSet("notif_blocked", nb);
        if (!sp.contains("app_filter_mode")) {
            ed.putInt("app_filter_mode", FILTER_BLACKLIST);
            Set<String> bl = new HashSet<String>();
            bl.add(DEFAULT_HIDE_IN);
            ed.putStringSet("filter_blacklist", bl);
        }
        ed.putBoolean("seed_v12", true).apply();
    }

    public boolean musicEnabled()      { return sp.getBoolean("music", true); }
    public boolean chargingEnabled()   { return sp.getBoolean("charging", true); }
    public boolean timerEnabled()      { return sp.getBoolean("timer", true); }
    public boolean notifEnabled()      { return sp.getBoolean("notif", true); }
    public boolean headsetEnabled()    { return sp.getBoolean("headset", true); }
    public boolean volumeEnabled()     { return sp.getBoolean("volume", true); }
    /** 常驻显示（默认）：空闲也留一枚小胶囊 */
    public boolean alwaysOn()          { return sp.getBoolean("always_on", true); }
    public boolean idleVisible()       { return alwaysOn(); }
    /** 空闲胶囊与快捷面板用「底层封面」作背景 */
    public boolean idleCover()         { return sp.getBoolean("idle_cover", true); }

    // ---------- 展开卡独立外观（与收起态胶囊解耦） ----------
    /** 展开卡不透明度 0.15~1.0（默认 1.0） */
    public float expandedBgAlpha() { return clamp(sp.getFloat("expanded_bg_alpha", 1f), 0.15f, 1f); }
    /** 展开卡自定义背景色：0 = 跟随生效主题；非 0 时覆盖渐变底色 */
    public int expandedBgColor()   { return sp.getInt("expanded_bg_color", 0); }
    /** 展开卡材质覆盖：0 跟随主题 / 1 毛玻璃 / 2 液态玻璃 */
    public int expandedGlassMode() { return clampInt(sp.getInt("expanded_glass_mode", 0), 0, 2); }
    /** 卫星球视觉重心微调（dp）：整组朝卫星球一侧小幅偏移，抵消胶囊的视觉重量 */
    public float opticalBiasDp() { return clamp(sp.getFloat("optical_bias_dp", 4f), 0f, 10f); }
    /** 卫星球单击 / 双击 / 长按动作（见 SatelliteActions） */
    public int satClick() { return SatelliteActions.clamp(sp.getInt("sat_click", SatelliteActions.ACT_SWAP)); }
    public int satDouble() { return SatelliteActions.clamp(sp.getInt("sat_double", SatelliteActions.ACT_NONE)); }
    public int satLong() { return SatelliteActions.clamp(sp.getInt("sat_long", SatelliteActions.ACT_OPEN_CARD)); }
    /** 卫星球总开关与分来源开关（隐私绿点另有 privacy_dots 开关） */
    public boolean satEnabled() { return sp.getBoolean("sat_enabled", true); }
    public boolean satMusic()   { return sp.getBoolean("sat_music", true); }
    public boolean satBt()      { return sp.getBoolean("sat_bt", true); }
    public boolean satSync()    { return sp.getBoolean("sat_sync", true); }
    /** 设置页按钮点击水波纹（涟漪）反馈 */
    public boolean uiRipple()   { return sp.getBoolean("ui_ripple", true); }

    // ---------- 空闲小组件轮播 ----------
    public boolean idleShowUnread()  { return sp.getBoolean("idle_show_unread", false); }
    public boolean idleShowAlarm()   { return sp.getBoolean("idle_show_alarm", false); }
    public boolean idleShowBattery() { return sp.getBoolean("idle_show_battery", false); }
    public boolean idleShowNet()     { return sp.getBoolean("idle_show_net", false); }
    /** 空闲显隐时段（支持跨零点）；关闭时段时始终显示 */
    public boolean idleWindowEnabled() { return sp.getBoolean("idle_window", false); }
    public int idleStartMin() { return sp.getInt("idle_start", 8 * 60); }
    public int idleEndMin()   { return sp.getInt("idle_end", 23 * 60); }
    public void setIdleWindow(int s, int e) { sp.edit().putInt("idle_start", s).putInt("idle_end", e).apply(); }
    public boolean idleInWindow() {
        if (!idleWindowEnabled()) return true;
        Calendar cal = Calendar.getInstance();
        int now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        int s = idleStartMin(), e = idleEndMin();
        if (s == e) return true;
        if (s < e) return now >= s && now < e;
        return now >= s || now < e;
    }
    /** 隐私指示灯（统一小绿点：相机或麦克风使用中） */
    public boolean privacyDots()       { return sp.getBoolean("privacy_dots", true); }
    /** 隐私小绿点呼吸闪烁（可选） */
    public boolean privacyPulse()      { return sp.getBoolean("privacy_pulse", false); }
    /** 下拉状态栏联动：0 关闭 / 1 下拉时始终隐藏 / 2 下拉时跟随显隐（反转） */
    public int shadeMode() { return clampInt(sp.getInt("shade_mode", 0), 0, 2); }
    public void setShadeMode(int m) { sp.edit().putInt("shade_mode", clampInt(m, 0, 2)).apply(); }
    /** 锁屏亮屏时是否显示胶囊；熄屏一律不刷新也不显示 */
    public boolean lockScreenShow() { return sp.getBoolean("lock_screen_show", true); }
    public boolean hapticsEnabled()    { return sp.getBoolean("haptics", true); }
    /** 动效风格：0 舒缓  1 标准  2 利落（统一缩放展开/收起弹簧速度与回弹） */
    public int motionStyle() {
        int v = sp.getInt("motion_style", 1);
        return v < 0 || v > 2 ? 1 : v;
    }
    public void setMotionStyle(int v) { sp.edit().putInt("motion_style", v).apply(); }
    /** 是否解析 Battery Monitor 常驻通知，把温度/电压/电流显示到电池胶囊 */
    public boolean batteryMonitorEnabled() { return sp.getBoolean("bm_battery", true); }
    /** 是否解析 Tomato 番茄钟常驻通知，显示倒计时胶囊（只读） */
    public boolean tomatoEnabled() { return sp.getBoolean("tomato_capsule", true); }

    // ---------- 内置电量与温度提醒 ----------
    public boolean batteryAlertEnabled() { return sp.getBoolean("battery_alert", true); }
    public boolean tempAlertEnabled()    { return sp.getBoolean("temp_alert", true); }
    /** 低电量阈值 5~40%，默认 20% */
    public int lowBatteryPct() {
        return Math.max(5, Math.min(40, (int) sp.getFloat("low_battery_pct", 20f)));
    }
    /** 紧急低电量阈值 1~20%，默认 10% */
    public int critBatteryPct() {
        return Math.max(1, Math.min(20, (int) sp.getFloat("crit_battery_pct", 10f)));
    }
    /** 高电量阈值 70~100%，默认 90% */
    public int highBatteryPct() {
        return Math.max(70, Math.min(100, (int) sp.getFloat("high_battery_pct", 90f)));
    }
    public void setBatteryPreset(int low, int crit, int high) {
        sp.edit().putFloat("low_battery_pct", low)
                .putFloat("crit_battery_pct", crit)
                .putFloat("high_battery_pct", high).apply();
    }
    /** 电量图标分档阈值：高/中、中/低（全部可自定义） */
    public int batteryHighMidPct() {
        return Math.max(40, Math.min(90, (int) sp.getFloat("battery_high_mid_pct", 60f)));
    }
    public int batteryMidLowPct() {
        return Math.max(5, Math.min(50, (int) sp.getFloat("battery_mid_low_pct", 25f)));
    }
    /** 高温提醒阈值（°C）：充电 / 未充电 / 解除，均可自定义 */
    public int tempChargingC() {
        return Math.max(35, Math.min(55, (int) sp.getFloat("temp_charging_c", 40f)));
    }
    public int tempIdleC() {
        return Math.max(35, Math.min(60, (int) sp.getFloat("temp_idle_c", 43f)));
    }
    public int tempClearC() {
        return Math.max(30, Math.min(45, (int) sp.getFloat("temp_clear_c", 38f)));
    }
    /** 重要应用（通知优先级名单内）提醒：无胶囊时自动跳出 / 胶囊左右抖动 */
    public boolean importantPop()   { return sp.getBoolean("important_pop", true); }
    public boolean importantShake() { return sp.getBoolean("important_shake", true); }
    /** 开机自启（RECEIVE_BOOT_COMPLETED）：仅拉起前台保活，不自动回写无障碍开关 */
    public boolean bootAutostart() { return sp.getBoolean("boot_autostart", false); }
    public void setBootAutostart(boolean v) { sp.edit().putBoolean("boot_autostart", v).apply(); }
    public boolean landscapeHide()     { return sp.getBoolean("landscape_hide", false); }

    /** 歌词（离线缓存 + 在线拉取） */
    public boolean lyricsEnabled()     { return sp.getBoolean("lyrics", true); }
    public boolean onlineLyrics()      { return sp.getBoolean("online_lyrics", true); }
    /** 展开卡片显示译文（收起态只显示原歌词） */
    public boolean lyricsTranslation() { return sp.getBoolean("lyrics_translation", true); }
    /** 歌词行数：0 单行  1 多行（上下句虚化） */
    public int lyricsLines() {
        int v = sp.getInt("lyrics_lines", 0);
        return v < 0 || v > 1 ? 0 : v;
    }
    public void setLyricsLines(int v) { sp.edit().putInt("lyrics_lines", v).apply(); }
    /** 歌词字号 0.8~1.4 */
    public float lyricsFontScale()     { return clamp(sp.getFloat("lyrics_font_scale", 1f), 0.8f, 1.4f); }
    // ---------- 细粒度字号（sp 绝对值；0 值 = 用默认） ----------
    /** 展开卡歌名 */
    public float songTitleSp()   { return orDef("song_title_sp", 15f); }
    /** 展开卡歌手 */
    public float songArtistSp()  { return orDef("song_artist_sp", 10.5f); }
    /** 歌词单句 / 多行当前列 */
    public float lyricLineSp()   { return orDef("lyric_line_sp", 14f); }
    /** 译文 */
    public float lyricTransSp()  { return orDef("lyric_trans_sp", 12f); }
    /** 窄条歌名 */
    public float miniTitleSp()   { return orDef("mini_title_sp", 13f); }
    /** 窄条歌词 */
    public float miniLyricSp()   { return orDef("mini_lyric_sp", 13f); }
    /** 空闲时钟 */
    public float idleClockSp()   { return orDef("idle_clock_sp", 12.5f); }
    /** 通知标题 / 正文 */
    public float notifTitleSp()  { return orDef("notif_title_sp", 15f); }
    public float notifTextSp()   { return orDef("notif_text_sp", 12.5f); }

    private float orDef(String k, float def) {
        float v = sp.getFloat(k, 0f);
        return v > 0f ? v : def;
    }

    /** 空闲胶囊显示时钟 / 日期 */
    public boolean clockEnabled()      { return sp.getBoolean("clock", true); }
    public boolean clockDate()         { return sp.getBoolean("clock_date", false); }

    // ---------- 位置与尺寸（范围放宽，可为负） ----------
    public float offsetY()   { return sp.getFloat("offset_y", 0f); }
    public float offsetX()   { return sp.getFloat("offset_x", 0f); }
    /** 收起（单行）胶囊宽度倍率 0.4~3.0 */
    public float widthScale(){ return clamp(sp.getFloat("width_scale", 1f), 0.4f, 3f); }
    /** 展开卡片宽度与收起单行同宽 */
    public boolean expandedWidthSame() { return sp.getBoolean("expanded_width_same", false); }
    /** 展开卡片宽度倍率 0.4~2.0（相对屏幕自适应基准宽度） */
    public float expandedWidthScale() { return clamp(sp.getFloat("expanded_width_scale", 1f), 0.4f, 2f); }
    /** 背景不透明度 0.35~1.0 */
    public float bgAlpha()   { return clamp(sp.getFloat("bg_alpha", 0.92f), 0.35f, 1f); }
    /** 圆角缩放 0.4~1.6 */
    public float radiusScale() { return clamp(sp.getFloat("radius_scale", 1f), 0.4f, 1.6f); }
    /** 字号缩放 0.85~1.25 */
    public float fontScale() { return clamp(sp.getFloat("font_scale", 1f), 0.85f, 1.25f); }
    /** 胶囊自身高度缩放 0.6~1.6；收起态的文字、图标、宽度随之等比缩放 */
    public float heightScale() { return clamp(sp.getFloat("height_scale", 1f), 0.6f, 1.6f); }
    /** 是否允许在屏幕上直接拖动胶囊调整位置；关闭后位置固定，只能在设置里调 */
    public boolean dragMoveEnabled() { return sp.getBoolean("drag_move", true); }

    // ---------- 展开卡片背景 ----------
    public static final int PANEL_BG_THEME = 0, PANEL_BG_SOLID = 1, PANEL_BG_NONE = 2;
    public int panelBg() {
        int v = sp.getInt("panel_bg", PANEL_BG_THEME);
        return v < 0 || v > 2 ? PANEL_BG_THEME : v;
    }
    public void setPanelBg(int v) { sp.edit().putInt("panel_bg", v).apply(); }
    public int panelBgColor() { return sp.getInt("panel_bg_color", 0xFF17171C); }
    public void setPanelBgColor(int color) { sp.edit().putInt("panel_bg_color", color).apply(); }

    // ---------- 外观配色 ----------
    /** 强调色（快捷面板按钮、进度条等） */
    public int accentColor() { return sp.getInt("accent_color", 0xFF0A84FF); }

    // ---------- 手势 / 唤出方式 ----------
    /** 单击胶囊：0 默认（展开当前卡片/空闲时打开快捷面板） 1 总是快捷面板 2 锁屏 3 无动作 */
    public int gestureClick() { return sp.getInt("gesture_click", GESTURE_DEFAULT); }
    /** 双击胶囊：0 锁屏 1 快捷面板 2 无动作 */
    public int gestureDouble() { return sp.getInt("gesture_double", GESTURE_LOCK); }
    /** 长按胶囊：0 默认 1 快捷面板 2 锁屏 3 无动作 */
    public int gestureLong() { return sp.getInt("gesture_long", GESTURE_DEFAULT); }
    /** 上滑胶囊：0 收起隐藏 1 快捷面板 2 打开当前应用 3 锁屏 4 无动作 */
    public int gestureSwipeUp() {
        int v = sp.getInt("gesture_swipe_up", 0);
        return v < 0 || v > 4 ? 0 : v;
    }
    /** 展开态上滑：0 收起为横向胶囊 1 收起隐藏 2 快捷面板 3 打开当前应用 4 锁屏 5 无动作 */
    public int gestureExpandedSwipeUp() {
        int v = sp.getInt("gesture_expanded_swipe_up", 0);
        return v < 0 || v > 5 ? 0 : v;
    }
    public int getInt(String k, int def) { return sp.getInt(k, def); }

    public void putGesture(String key, int v) { sp.edit().putInt(key, v).apply(); }
    public void putAccent(int color) { sp.edit().putInt("accent_color", color).apply(); }

    // ---------- 应用显示范围过滤（胶囊在哪些应用上显示） ----------
    public int appFilterMode() { return sp.getInt("app_filter_mode", FILTER_BLACKLIST); }
    public void setAppFilterMode(int m) { sp.edit().putInt("app_filter_mode", m).apply(); }

    private String filterKey() {
        return appFilterMode() == FILTER_WHITELIST ? "filter_whitelist" : "filter_blacklist";
    }

    private Set<String> filterSet() {
        Set<String> s = sp.getStringSet(filterKey(), null);
        return s == null ? new HashSet<String>() : new HashSet<String>(s);
    }

    public boolean inFilterSet(String pkg) {
        return pkg != null && filterSet().contains(pkg);
    }

    public void setFilterPkg(String pkg, boolean on) {
        if (pkg == null || appFilterMode() == FILTER_OFF) return;
        Set<String> s = filterSet();
        if (on) s.add(pkg); else s.remove(pkg);
        sp.edit().putStringSet(filterKey(), s).apply();
    }

    public void clearFilterSet() { sp.edit().remove(filterKey()).apply(); }

    /** 当前前台应用是否应当隐藏胶囊 */
    public boolean isCapsuleHiddenIn(String pkg) {
        int mode = appFilterMode();
        if (mode == FILTER_OFF || pkg == null || pkg.isEmpty()) return false;
        if (SELF_PKG.equals(pkg)) return false;
        boolean in = filterSet().contains(pkg);
        return mode == FILTER_WHITELIST ? !in : in;
    }

    // ---------- 通知过滤与勿扰时段 ----------
    public boolean dndEnabled() { return sp.getBoolean("dnd_enabled", false); }
    public int dndStartMin() { return sp.getInt("dnd_start", 23 * 60); }
    public int dndEndMin() { return sp.getInt("dnd_end", 7 * 60); }

    public void setDnd(int startMin, int endMin) {
        sp.edit().putInt("dnd_start", startMin).putInt("dnd_end", endMin).apply();
    }

    public void putFlag(String key, boolean v) { sp.edit().putBoolean(key, v).apply(); }

    /** 当前是否处于免打扰时段（支持跨零点） */
    public boolean inDndWindow() {
        if (!dndEnabled()) return false;
        Calendar cal = Calendar.getInstance();
        int now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        int s = dndStartMin(), e = dndEndMin();
        if (s == e) return false;
        if (s < e) return now >= s && now < e;
        return now >= s || now < e;   // 跨零点，例如 23:00 → 07:00
    }

    private Set<String> notifBlockedSet() {
        Set<String> s = sp.getStringSet("notif_blocked", null);
        return s == null ? new HashSet<String>() : new HashSet<String>(s);
    }

    public boolean notifAllowed(String pkg) {
        return pkg != null && !notifBlockedSet().contains(pkg);
    }

    public void setNotifAllowed(String pkg, boolean allowed) {
        if (pkg == null) return;
        Set<String> s = notifBlockedSet();
        if (allowed) s.remove(pkg); else s.add(pkg);
        sp.edit().putStringSet("notif_blocked", s).apply();
    }

    /** 通知优先级名单（有序）：名单内的应用排在名单外之前，名单外按到达时间先后 */
    public List<String> notifPriority() {
        List<String> out = new ArrayList<>();
        String raw = sp.getString("notif_priority", "");
        if (raw != null) {
            for (String p : raw.split(",")) {
                String k = p.trim();
                if (!k.isEmpty() && !out.contains(k)) out.add(k);
            }
        }
        return out;
    }
    public void setNotifPriority(List<String> list) {
        StringBuilder sb = new StringBuilder();
        if (list != null) {
            for (String p : list) {
                if (p == null || p.trim().isEmpty() || sb.indexOf(p.trim()) >= 0) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(p.trim());
            }
        }
        sp.edit().putString("notif_priority", sb.toString()).apply();
    }
    /** 返回优先级名次（0 最高）；不在名单返回 -1 */
    public int notifPriorityRank(String pkg) {
        if (pkg == null) return -1;
        return notifPriority().indexOf(pkg);
    }

    /** 本地通知历史（最近 50 条，仅本机存储）；供设置页搜索查看 */
    public void recordNotifHistory(String pkg, String label, String title, String text) {
        try {
            org.json.JSONArray arr = new org.json.JSONArray(sp.getString("notif_history", "[]"));
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("pkg", pkg);
            o.put("label", label);
            o.put("title", title);
            o.put("text", text);
            o.put("at", System.currentTimeMillis());
            org.json.JSONArray next = new org.json.JSONArray();
            next.put(o);
            for (int i = 0; i < arr.length() && i < 49; i++) next.put(arr.get(i));
            sp.edit().putString("notif_history", next.toString()).apply();
        } catch (Throwable ignored) {}
    }

    public org.json.JSONArray notifHistory() {
        try {
            return new org.json.JSONArray(sp.getString("notif_history", "[]"));
        } catch (Throwable t) {
            return new org.json.JSONArray();
        }
    }

    /** 记录曾经弹出过通知的应用，供设置页展示 */
    public void recordNotifApp(String pkg, String label) {
        try {
            JSONObject o = seenNotifApps();
            if (o.has(pkg)) return;
            o.put(pkg, label == null ? pkg : label);
            sp.edit().putString("notif_apps", o.toString()).apply();
        } catch (Throwable ignored) {}
    }

    private JSONObject seenNotifApps() {
        try {
            return new JSONObject(sp.getString("notif_apps", "{}"));
        } catch (Throwable t) {
            return new JSONObject();
        }
    }

    /** 返回 [pkg, label] 列表，按应用名排序 */
    public List<String[]> notifAppList() {
        List<String[]> out = new ArrayList<>();
        try {
            JSONObject o = seenNotifApps();
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String pkg = it.next();
                out.add(new String[]{pkg, o.optString(pkg, pkg)});
            }
        } catch (Throwable ignored) {}
        Collections.sort(out, new java.util.Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) {
                return a[1].compareToIgnoreCase(b[1]);
            }
        });
        return out;
    }

    public int theme() { return sp.getInt("theme", THEME_DARK); }
    /** 设置页独立明暗模式（与胶囊主题完全解耦）：0 跟随系统 / 1 浅色 / 2 深色 / 3 OLED 纯黑 */
    public static final int APP_THEME_SYSTEM = 0, APP_THEME_LIGHT = 1,
            APP_THEME_DARK = 2, APP_THEME_OLED = 3;
    public int appThemeMode() { return clampInt(sp.getInt("app_theme_mode", APP_THEME_SYSTEM), 0, 3); }
    public void setAppThemeMode(int m) { sp.edit().putInt("app_theme_mode", clampInt(m, 0, 3)).apply(); }
    public void putTheme(int t) { sp.edit().putInt("theme", t).apply(); }

    // ---------- 黑夜模式 ----------
    /** 跟随系统深浅色：系统切深色时自动用深色主题（不影响手动选的 OLED） */
    public boolean themeFollowSystem() { return sp.getBoolean("theme_follow_system", false); }
    /** 夜间定时深色 */
    public boolean nightModeEnabled() { return sp.getBoolean("night_mode", false); }
    public int nightStartMin() { return sp.getInt("night_start", 22 * 60 + 30); }
    public int nightEndMin() { return sp.getInt("night_end", 7 * 60); }
    public void setNightWindow(int startMin, int endMin) {
        sp.edit().putInt("night_start", startMin).putInt("night_end", endMin).apply();
    }

    /** 当前是否处于夜间时段（支持跨零点，如 23:00 → 07:00） */
    public boolean inNightWindow() {
        if (!nightModeEnabled()) return false;
        Calendar cal = Calendar.getInstance();
        int now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE);
        int s = nightStartMin(), e = nightEndMin();
        if (s == e) return false;
        if (s < e) return now >= s && now < e;
        return now >= s || now < e;
    }

    /** 系统当前是否深色模式 */
    public boolean isSystemNight() {
        try {
            int m = ctx.getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK;
            return m == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 自动深色：跟随系统或夜间时段命中时压成深色；手动 OLED 优先级最高 */
    public int applyAutoDark(int t) {
        // 用户显式选择的材质主题不被「跟随系统 / 夜间时段」覆盖（此前液态玻璃被压成深色，等于没开）
        if (t == THEME_OLED || t == THEME_LIQUID || t == THEME_GLASS || t == THEME_ART) return t;
        if ((themeFollowSystem() && isSystemNight()) || inNightWindow()) return THEME_DARK;
        return t;
    }

    public boolean getBoolean(String k, boolean def) { return sp.getBoolean(k, def); }
    public float getFloat(String k, float def) { return sp.getFloat(k, def); }
    public void put(String k, boolean v) { sp.edit().putBoolean(k, v).apply(); }
    public void put(String k, float v)   { sp.edit().putFloat(k, v).apply(); }
    public void put(String k, int v)     { sp.edit().putInt(k, v).apply(); }

    /** 安全模式：短时间内连续崩溃后暂停胶囊绘制，避免服务反复崩溃 */
    public boolean safeMode() { return sp.getBoolean("safe_mode", false); }
    public void setSafeMode(boolean on) {
        sp.edit().putBoolean("safe_mode", on)
                .putLong("safe_mode_at", on ? System.currentTimeMillis() : 0L).apply();
    }
    /** 熔断进入时间：超过 12 小时自动解除（参考 One UI 灵动岛模块的 CrashGuard 过期策略） */
    public long safeModeAt() { return sp.getLong("safe_mode_at", 0L); }
    /** 记录熔断时的系统指纹 + 应用版本：变化即重置崩溃计数（系统或应用升级后重新观察） */
    public String guardFingerprint() { return sp.getString("guard_fp", ""); }
    public void setGuardFingerprint(String fp) { sp.edit().putString("guard_fp", fp == null ? "" : fp).apply(); }

    // ---------- 语言 ----------
    public static final int LANG_SYSTEM = 0, LANG_ZH = 1, LANG_EN = 2;
    public int language() { return sp.getInt("language", LANG_SYSTEM); }
    public void setLanguage(int l) { sp.edit().putInt("language", l).apply(); Loc.invalidate(); }

    // ---------- 时钟格式 ----------
    public boolean clockSeconds() { return sp.getBoolean("clock_seconds", false); }
    public boolean clock12h() { return sp.getBoolean("clock_12h", false); }
    /** 日期格式：0 M/d 周X  1 月日 周X  2 yyyy-MM-dd  3 M/d（无星期） */
    public int dateFormat() {
        int v = sp.getInt("date_format", 0);
        return v < 0 || v > 3 ? 0 : v;
    }
    public void setDateFormat(int f) { sp.edit().putInt("date_format", f).apply(); }

    // ---------- 液态玻璃 ----------
    /** 流光强度 0~1.5（0 关闭全部流光效果） */
    public float lgIntensity() { return clamp(sp.getFloat("lg_intensity", 1f), 0f, 1.5f); }
    /** 流光速度 0.2~3.0 倍 */
    public float lgSpeed() { return clamp(sp.getFloat("lg_speed", 1f), 0.2f, 3f); }

    // ---------- 快捷面板按钮 ----------
    public static final String QB_TORCH = "torch", QB_DND = "dnd", QB_LOCK = "lock",
            QB_SHOT = "shot", QB_BRIGHT_UP = "bright_up", QB_BRIGHT_DOWN = "bright_down",
            QB_ADB = "adb";
    public static final String[] QUICK_KEYS = {
            QB_TORCH, QB_DND, QB_LOCK, QB_SHOT, QB_BRIGHT_UP, QB_BRIGHT_DOWN, QB_ADB
    };
    /** adb 无线调试快捷入口：默认关闭，由用户主动开启 */
    public boolean adbShortcut() { return sp.getBoolean("adb_shortcut", false); }
    public static boolean isQuickKey(String k) {
        for (String q : QUICK_KEYS) if (q.equals(k)) return true;
        return false;
    }
    /** 面板上最多 3 个按钮；非法或空列表回退到 手电筒 / 勿扰 / 锁屏 */
    public List<String> quickButtons() {
        List<String> out = new ArrayList<>();
        String raw = sp.getString("quick_buttons", "torch,dnd,lock");
        if (raw != null) {
            for (String p : raw.split(",")) {
                String k = p.trim();
                if (isQuickKey(k) && !out.contains(k)) out.add(k);
                if (out.size() >= 3) break;
            }
        }
        if (out.isEmpty()) { out.add(QB_TORCH); out.add(QB_DND); out.add(QB_LOCK); }
        return out;
    }
    public void setQuickButtons(List<String> keys) {
        List<String> out = new ArrayList<>();
        if (keys != null) {
            for (String k : keys) {
                if (isQuickKey(k) && !out.contains(k) && out.size() < 3) out.add(k);
            }
        }
        if (out.isEmpty()) { out.add(QB_TORCH); out.add(QB_DND); out.add(QB_LOCK); }
        StringBuilder sb = new StringBuilder();
        for (String k : out) { if (sb.length() > 0) sb.append(','); sb.append(k); }
        sp.edit().putString("quick_buttons", sb.toString()).apply();
    }

    // ---------- 分应用外观 ----------
    private String appLookRaw;
    private JSONObject appLookCache;

    /** 解析结果按原始字符串缓存：悬浮层每帧读取主题时无需反复解析 JSON */
    private JSONObject appLookObj() {
        String raw = sp.getString("app_look", "{}");
        if (appLookCache != null && raw.equals(appLookRaw)) return appLookCache;
        try { appLookCache = new JSONObject(raw); } catch (Throwable t) { appLookCache = new JSONObject(); }
        appLookRaw = raw;
        return appLookCache;
    }
    private void saveAppLook(JSONObject o) {
        appLookRaw = o.toString();
        appLookCache = o;
        sp.edit().putString("app_look", appLookRaw).apply();
    }

    /** 某应用的主题覆盖；未设置返回全局主题 */
    public int themeForApp(String pkg) {
        int global = theme();
        if (pkg == null || pkg.isEmpty()) return global;
        JSONObject o = appLookObj().optJSONObject(pkg);
        if (o == null) return global;
        int t = o.optInt("theme", -1);
        return (t >= 0 && t <= THEME_OLED) ? t : global;
    }
    /** 某应用的强调色覆盖；未设置返回全局强调色 */
    public int accentForApp(String pkg) {
        int global = accentColor();
        if (pkg == null || pkg.isEmpty()) return global;
        JSONObject o = appLookObj().optJSONObject(pkg);
        if (o == null) return global;
        int a = o.optInt("accent", 0);
        return a != 0 ? a : global;
    }
    public int appThemeOverride(String pkg) {
        if (pkg == null) return -1;
        JSONObject o = appLookObj().optJSONObject(pkg);
        return o == null ? -1 : o.optInt("theme", -1);
    }
    public int appAccentOverride(String pkg) {
        if (pkg == null) return 0;
        JSONObject o = appLookObj().optJSONObject(pkg);
        return o == null ? 0 : o.optInt("accent", 0);
    }
    public void setAppTheme(String pkg, int t) {
        if (pkg == null || pkg.isEmpty()) return;
        try {
            JSONObject root = appLookObj();
            JSONObject o = root.optJSONObject(pkg);
            if (o == null) o = new JSONObject();
            if (t < 0 || t > THEME_OLED) o.remove("theme"); else o.put("theme", t);
            if (o.length() == 0) root.remove(pkg); else root.put(pkg, o);
            saveAppLook(root);
        } catch (Throwable ignored) {}
    }
    public void setAppAccent(String pkg, int color) {
        if (pkg == null || pkg.isEmpty()) return;
        try {
            JSONObject root = appLookObj();
            JSONObject o = root.optJSONObject(pkg);
            if (o == null) o = new JSONObject();
            if (color == 0) o.remove("accent"); else o.put("accent", color);
            if (o.length() == 0) root.remove(pkg); else root.put(pkg, o);
            saveAppLook(root);
        } catch (Throwable ignored) {}
    }
    public void removeAppLook(String pkg) {
        if (pkg == null) return;
        try {
            JSONObject root = appLookObj();
            if (root.has(pkg)) { root.remove(pkg); saveAppLook(root); }
        } catch (Throwable ignored) {}
    }
    public int appLookCount() { return appLookObj().length(); }

    // ---------- 设置备份 / 恢复 ----------
    /** 将全部设置序列化为带元信息的 JSON 文本；失败返回 null */
    public String backupJson() {
        try {
            JSONObject root = new JSONObject();
            root.put("app", "TopCapsule");
            root.put("schema", 1);
            root.put("created", System.currentTimeMillis());
            JSONObject data = new JSONObject();
            for (Map.Entry<String, ?> e : sp.getAll().entrySet()) {
                String k = e.getKey();
                if ("safe_mode".equals(k)) continue;   // 不备份熔断状态
                Object v = e.getValue();
                if (v instanceof Boolean || v instanceof Integer || v instanceof Long
                        || v instanceof Float || v instanceof String) {
                    data.put(k, v);
                } else if (v instanceof Set) {
                    JSONArray arr = new JSONArray();
                    for (Object o : (Set<?>) v) arr.put(String.valueOf(o));
                    data.put(k, arr);
                }
            }
            root.put("prefs", data);
            return root.toString(2);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 从 backupJson() 生成的文本恢复全部设置（覆盖当前值）；格式不合法返回 false */
    public boolean restoreJson(String json) {
        if (json == null || json.trim().isEmpty()) return false;
        try {
            JSONObject root = new JSONObject(json);
            if (!"TopCapsule".equals(root.optString("app"))) return false;
            JSONObject data = root.optJSONObject("prefs");
            if (data == null) return false;
            SharedPreferences.Editor ed = sp.edit().clear();
            Iterator<String> it = data.keys();
            while (it.hasNext()) {
                String k = it.next();
                Object v = data.opt(k);
                if (v == null || v == JSONObject.NULL) continue;
                if (v instanceof Boolean) ed.putBoolean(k, (Boolean) v);
                else if (v instanceof Integer) ed.putInt(k, (Integer) v);
                else if (v instanceof Long) ed.putLong(k, (Long) v);
                else if (v instanceof Number) ed.putFloat(k, ((Number) v).floatValue());
                else if (v instanceof String) ed.putString(k, (String) v);
                else if (v instanceof JSONArray) {
                    JSONArray arr = (JSONArray) v;
                    Set<String> set = new HashSet<>();
                    for (int i = 0; i < arr.length(); i++) set.add(arr.optString(i));
                    ed.putStringSet(k, set);
                }
            }
            ed.apply();
            Loc.invalidate();
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }
}
