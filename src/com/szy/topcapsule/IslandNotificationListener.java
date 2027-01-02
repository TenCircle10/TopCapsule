package com.szy.topcapsule;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.ArrayList;
import java.util.List;

/**
 * 通知使用权服务：
 *  1) 以监听器身份访问 MediaSession → 音乐胶囊（由 MediaBridge 统一处理）
 *  2) 捕获新通知 → 胶囊提醒，并遵循免打扰时段与应用通知过滤设置
 */
public class IslandNotificationListener extends NotificationListenerService {

    private static final String TAG = "TopCapsuleNLS";
    private static volatile IslandNotificationListener sInstance;

    public static boolean isConnected() { return sInstance != null; }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        sInstance = this;
        try { IslandKeepAliveService.start(this); } catch (Throwable ignored) {}
        try {
            MediaBridge.attach(this);
        } catch (Throwable t) {
            Log.w(TAG, "media attach failed", t);
        }
        Log.i(TAG, "notification listener connected");
    }

    @Override
    public void onListenerDisconnected() {
        sInstance = null;
        super.onListenerDisconnected();
    }

    @Override
    public void onDestroy() {
        sInstance = null;
        super.onDestroy();
    }

    /** 等待展示的普通通知：高优先级名单插队，名单外按到达时间先后 */
    /** 快捷回复载荷：ReplyActivity 用（不进 Intent，避免序列化 PendingIntent） */
    public static final class NotificationLite {
        public final Notification.Action action;
        /** RemoteInput[]：部分平台 jar 缺该类符号，统一以 Object[] + 反射操作 */
        public final Object[] remoteInputs;
        public final String remoteKey;
        public final String appLabel;
        public final String title;
        NotificationLite(Notification.Action action, Object[] ri, String key,
                          String appLabel, String title) {
            this.action = action; this.remoteInputs = ri; this.remoteKey = key;
            this.appLabel = appLabel; this.title = title;
        }
    }

    private static volatile NotificationLite replyPayload = null;

    public static NotificationLite takeReply() {
        NotificationLite p = replyPayload;
        replyPayload = null;
        return p;
    }

    public static void launchReply(Context c) {
        try {
            IslandController ctl = IslandController.get();
            int idx = ctl.notifReplyAction;
            if (idx < 0 || ctl.notifActions == null || idx >= ctl.notifActions.length) return;
            Notification.Action act = ctl.notifActions[idx];
            Object[] ri = remoteInputsOf(act);
            if (ri == null || ri.length == 0) return;
            replyPayload = new NotificationLite(act, ri, remoteKeyOf(ri[0]),
                    ctl.notifApp, ctl.notifTitle == null ? "" : ctl.notifTitle.toString());
            Intent i = new Intent(c, ReplyActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            c.startActivity(i);
        } catch (Throwable ignored) {}
    }

    /** 统计当前活跃（且允许上岛）的通知数，供空闲小组件「未读数」 */
    private void updateUnread() {
        try {
            SettingsStore st = new SettingsStore(this);
            int n = 0;
            StatusBarNotification[] act = getActiveNotifications();
            if (act == null) { IslandController.get().unreadNotif = 0; return; }
            for (StatusBarNotification s : act) {
                String pkg = s.getPackageName();
                if (pkg == null || pkg.equals(getPackageName()) || pkg.equals("com.android.systemui")
                        || pkg.equals("android")) continue;
                if (!st.notifEnabled() || st.inDndWindow() || !st.notifAllowed(pkg)) continue;
                Notification nn = s.getNotification();
                if ((nn.flags & Notification.FLAG_ONGOING_EVENT) != 0) continue;
                if ((nn.flags & Notification.FLAG_GROUP_SUMMARY) != 0) continue;
                n++;
            }
            IslandController.get().unreadNotif = n;
        } catch (Throwable ignored) {}
    }

    private static final class PendingNotif {
        long at;
        String pkg, appLabel;
        CharSequence title, text;
        Icon icon;
        Bitmap largeIcon;
        PendingIntent intent;
        Notification.Action[] actions;
        int accent;
        /** 小米超级岛焦点通知解析出的进度 0~100；-1 表示无 */
        int percent = -1;
        /** 带输入框（RemoteInput）的动作索引；-1 表示不可回复 */
        int replyAction = -1;
    }

    /**
     * 小米超级岛把官方卡片参数写进通知 extras 的 miui.focus.param（JSON）。
     * NotificationListener 无需 root 即可读取：这里宽容解析出标题/正文/进度，
     * 完整样例会写进诊断日志，便于后续按真实模板扩展渲染。
     */
    private static void applyFocusParam(PendingNotif p, Notification n) {
        try {
            if (n.extras == null) return;
            String raw = n.extras.getString("miui.focus.param");
            if (raw == null || raw.isEmpty()) return;
            org.json.JSONObject o = new org.json.JSONObject(raw);
            java.util.ArrayDeque<org.json.JSONObject> q = new java.util.ArrayDeque<>();
            q.add(o);
            while (!q.isEmpty()) {
                org.json.JSONObject cur = q.poll();
                java.util.Iterator<String> it = cur.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    Object v = cur.opt(k);
                    if (v instanceof org.json.JSONObject) { q.add((org.json.JSONObject) v); continue; }
                    String lk = k.toLowerCase(java.util.Locale.ROOT);
                    if ("percent".equals(lk) || "progress".equals(lk)) {
                        int pc = cur.optInt(k, -1);
                        if (pc >= 0 && pc <= 100) p.percent = pc;
                    }
                }
            }
            Diag.log("focus", "pkg=" + p.pkg + " param=" + raw, null);
        } catch (Throwable ignored) {}
    }

    /** 找出第一个带输入框（RemoteInput）的动作，用于快捷回复 */
    private static int findReplyAction(Notification n) {
        try {
            if (n.actions == null) return -1;
            for (int i = 0; i < n.actions.length; i++) {
                if (n.actions[i] != null) {
                    Object[] ri = remoteInputsOf(n.actions[i]);
                    if (ri != null && ri.length > 0) return i;
                }
            }
        } catch (Throwable ignored) {}
        return -1;
    }

    // ---- RemoteInput 反射桥：编译期不依赖该类符号 ----
    static Object[] remoteInputsOf(Notification.Action act) {
        try {
            Object r = act.getClass().getMethod("getRemoteInputs").invoke(act);
            Object[] arr = (Object[]) java.lang.reflect.Array.get(r, 0) != null
                    ? (Object[]) r : null;
            return (Object[]) r;
        } catch (Throwable t) {
            return null;
        }
    }

    static String remoteKeyOf(Object remoteInput) {
        try {
            return (String) remoteInput.getClass().getMethod("getKey").invoke(remoteInput);
        } catch (Throwable t) {
            return null;
        }
    }

    private final Handler nh = new Handler(Looper.getMainLooper());
    private final List<PendingNotif> pending = new ArrayList<>();
    private final Runnable drainRun = new Runnable() {
        @Override public void run() { drainPending(); }
    };

    private void scheduleDrain(long delay) {
        nh.removeCallbacks(drainRun);
        nh.postDelayed(drainRun, Math.max(120L, delay));
    }

    /** 当前通知让出胶囊后，按「名单优先级 → 到达时间」取出下一条 */
    private void drainPending() {
        IslandController ctl = IslandController.get();
        long now = System.currentTimeMillis();
        PendingNotif p = null;
        SettingsStore st = null;
        synchronized (pending) {
            for (int i = pending.size() - 1; i >= 0; i--) {
                if (now - pending.get(i).at > 90000L) pending.remove(i);
            }
            if (ctl.state == IslandController.ST_NOTIF && ctl.stateUntil > now) {
                scheduleDrain(ctl.stateUntil - now + 60L);
                return;
            }
            if (pending.isEmpty()) return;
            st = new SettingsStore(this);
            int best = 0, bestRank = Integer.MAX_VALUE;
            for (int i = 0; i < pending.size(); i++) {
                int r = st.notifPriorityRank(pending.get(i).pkg);
                if (r >= 0) {
                    if (r < bestRank) { bestRank = r; best = i; }
                } else if (bestRank == Integer.MAX_VALUE) {
                    if (pending.get(i).at < pending.get(best).at) best = i;
                }
            }
            p = pending.remove(best);
        }
        present(p, st);
    }

    private void present(PendingNotif p, SettingsStore st) {
        IslandController ctl = IslandController.get();
        ctl.notifTitle = p.title;
        ctl.notifText = p.text == null ? "" : p.text;
        ctl.notifIcon = p.icon;
        ctl.notifLargeIcon = p.largeIcon;
        ctl.notifIntent = p.intent;
        ctl.notifApp = p.appLabel;
        ctl.notifAccent = p.accent;
        ctl.notifPercent = p.percent;
        ctl.notifParsedSummary = null;
        ctl.notifSpeed = null;
        try {
            NotifTextRules.Result parsed = NotifTextRules.dispatch(this, p.pkg, p.title, p.text);
            if (parsed != null) {
                int act = parsed.rule.action;
                if (act == NotifTextRules.ACT_SUMMARY) {
                    String s = parsed.summary;
                    if (!parsed.speed.isEmpty()) s = parsed.speed + (s.isEmpty() ? "" : " · " + s);
                    ctl.notifParsedSummary = s;
                } else if (act == NotifTextRules.ACT_PROGRESS && parsed.percent >= 0) {
                    ctl.notifPercent = parsed.percent;
                } else if (act == NotifTextRules.ACT_BT && !parsed.pairs.isEmpty()) {
                    BtDevices.setExternal(parsed.pairs);
                }
            }
        } catch (Throwable ignored) {}
        ctl.notifReplyAction = p.replyAction;
        ctl.notifActions = p.actions;
        ctl.notifPkg = p.pkg;
        ctl.notifAt = System.currentTimeMillis();
        try { st.recordNotifApp(p.pkg, p.appLabel); } catch (Throwable ignored) {}
        try { st.recordNotifHistory(p.pkg, p.appLabel,
                p.title == null ? "" : p.title.toString(),
                p.text == null ? "" : p.text.toString()); } catch (Throwable ignored) {}
        nh.removeCallbacks(drainRun);
        if (st.notifPriorityRank(p.pkg) >= 0) {
            // 重要应用：无胶囊时自动跳出 + 左右抖动一下
            if (st.importantPop()) ctl.importantUntil = System.currentTimeMillis() + 6000L;
            if (st.importantShake()) {
                try { if (ctl.host != null) ctl.host.shakeCapsule(); } catch (Throwable ignored) {}
            }
        }
        IslandActions.showTransient(IslandController.ST_NOTIF, 6000);
        nh.postDelayed(drainRun, 6100L);
        updateUnread();
    }

    private void enqueue(PendingNotif p) {
        // 同一应用的新通知覆盖旧内容，但保留其到达时间（按应用合并，避免进度类通知刷屏）
        synchronized (pending) {
            for (int i = 0; i < pending.size(); i++) {
                if (pending.get(i).pkg.equals(p.pkg)) { pending.remove(i); break; }
            }
            if (pending.size() >= 12) pending.remove(0);
            pending.add(p);
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return;
        String pkg = sbn.getPackageName();
        if (pkg == null || pkg.equals(getPackageName()) || pkg.equals("com.android.systemui")
                || pkg.equals("android")) return;

        // 媒体通知交给 MediaBridge：有会话就刷新会话，没有会话就用通知兜底
        try {
            if (MediaBridge.handleMediaNotification(sbn)) return;
        } catch (Throwable ignored) {}

        // Battery Monitor 常驻通知：不弹胶囊，而是解析其读数供电池胶囊显示
        if ("codes.swistak.batterymonitor".equals(pkg)) {
            applyBatteryMonitor(sbn, new SettingsStore(this));
            return;
        }
        // Tomato 番茄钟常驻通知：不弹胶囊，而是解析倒计时显示到专属胶囊
        if (TOMATO_PKG.equals(pkg)) {
            applyTomato(sbn, new SettingsStore(this));
            return;
        }

        SettingsStore st = new SettingsStore(this);
        if (!st.notifEnabled()) return;

        // 免打扰时段
        if (st.inDndWindow()) return;

        // 应用级通知过滤（默认已屏蔽 Syncthing-Fork / F-Droid / KomiStore / 番茄钟 / Legado / XNotes 等）
        if (!st.notifAllowed(pkg)) return;

        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;

        // 通用降噪：常驻 / 前台服务 / 进度类通知不是「有人找你」的提醒，不弹胶囊。
        // 这条规则对所有应用生效：Syncthing、Battery Monitor、F-Droid 安装、番茄钟常驻计时等都会安静。
        if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) return;
        if (Notification.CATEGORY_SERVICE.equals(n.category)
                || Notification.CATEGORY_PROGRESS.equals(n.category)) return;

        CharSequence title = null, text = null;
        if (n.extras != null) {
            title = n.extras.getCharSequence(Notification.EXTRA_TITLE);
            text = n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (text == null) text = n.extras.getCharSequence(Notification.EXTRA_TEXT);
            if (title == null) title = n.extras.getCharSequence(Notification.EXTRA_TITLE_BIG);
        }
        if (title == null || title.length() == 0) return;

        String appLabel = pkg;
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            appLabel = pm.getApplicationLabel(ai).toString();
        } catch (Throwable ignored) {}

        PendingNotif p = new PendingNotif();
        p.at = System.currentTimeMillis();
        p.pkg = pkg;
        p.appLabel = appLabel;
        p.title = title;
        p.text = text;
        try { p.icon = n.getSmallIcon(); } catch (Throwable ignored) { p.icon = null; }
        p.largeIcon = pickIcon(n, pkg);
        p.intent = n.contentIntent;
        p.accent = n.color != 0 ? (n.color | 0xFF000000) : 0xFF0A84FF;
        applyFocusParam(p, n);
        p.replyAction = findReplyAction(n);
        if (n.actions != null && n.actions.length > 0) {
            int c = Math.min(3, n.actions.length);
            Notification.Action[] acts = new Notification.Action[c];
            System.arraycopy(n.actions, 0, acts, 0, c);
            p.actions = acts;
        } else {
            p.actions = null;
        }

        IslandController ctl = IslandController.get();
        long now = System.currentTimeMillis();
        boolean active = ctl.state == IslandController.ST_NOTIF && ctl.stateUntil > now;
        if (active && !pkg.equals(ctl.notifPkg)) {
            int curR = st.notifPriorityRank(ctl.notifPkg);
            int newR = st.notifPriorityRank(pkg);
            // 名单上的应用一定压过名单外；同在名单上按名次（数字小者优先）
            boolean preempt = newR >= 0 && (curR < 0 || newR < curR);
            if (!preempt) {
                enqueue(p);
                scheduleDrain(ctl.stateUntil - now + 60L);
                return;
            }
        }
        present(p, st);
    }

    // ================= Tomato 番茄钟适配 =================

    private static final String TOMATO_PKG = "org.nsh07.pomodoro";
    private static final java.util.regex.Pattern TOMATO_TIME =
            java.util.regex.Pattern.compile("(\\d{1,2}):([0-5]\\d)(?::([0-5]\\d))?");

    /** 从 Tomato 常驻通知里读取 mm:ss 倒计时与「专注/休息」阶段，展示在计时胶囊 */
    private void applyTomato(StatusBarNotification sbn, SettingsStore st) {
        if (!st.tomatoEnabled()) return;
        Notification n = sbn.getNotification();
        if (n == null) return;
        StringBuilder sb = new StringBuilder();
        if (n.extras != null) {
            String[] keys = {
                    Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG,
                    Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT,
                    Notification.EXTRA_SUB_TEXT, Notification.EXTRA_INFO_TEXT
            };
            for (String k : keys) {
                CharSequence cs = n.extras.getCharSequence(k);
                if (cs != null && cs.length() > 0) sb.append(cs).append(' ');
            }
        }
        String txt = sb.toString();
        java.util.regex.Matcher m = TOMATO_TIME.matcher(txt);
        if (!m.find()) return;
        String remain = m.group(1) + ":" + m.group(2);
        // 阶段只看标题，避免正文/副标题里的「休息」按钮文案把专注误判成休息；
        // 且优先匹配「专注 / focus」，命中不了才看「休息 / break」
        StringBuilder titleSb = new StringBuilder();
        if (n.extras != null) {
            CharSequence t1 = n.extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence t2 = n.extras.getCharSequence(Notification.EXTRA_TITLE_BIG);
            if (t1 != null) titleSb.append(t1).append(' ');
            if (t2 != null) titleSb.append(t2).append(' ');
        }
        String phase = null;
        String head = titleSb.toString().toLowerCase(java.util.Locale.ROOT);
        String low = txt.toLowerCase(java.util.Locale.ROOT);
        if (head.contains("专注") || head.contains("focus")) phase = "专注";
        else if (head.contains("休息") || head.contains("break")) phase = "休息";
        else if (low.contains("专注") || low.contains("focus")) phase = "专注";
        else if (low.contains("休息") || low.contains("break")) phase = "休息";
        try { Diag.log("Tomato", "phase=" + phase + " remain=" + remain + " title=" + titleSb); }
        catch (Throwable ignored) {}

        IslandController ctl = IslandController.get();
        boolean changed = !remain.equals(ctl.tomatoRemain)
                || !String.valueOf(phase).equals(String.valueOf(ctl.tomatoPhase));
        ctl.tomatoRemain = remain;
        ctl.tomatoPhase = phase;
        ctl.tomatoAt = System.currentTimeMillis();
        if (!ctl.tomatoRunning || changed) {
            boolean first = !ctl.tomatoRunning;
            ctl.tomatoRunning = true;
            if (first) ctl.setState(IslandController.ST_TIMER, 0);
            ctl.notifyChanged();
        }
    }

    @Override public void onNotificationRemoved(StatusBarNotification sbn) {
        try { updateUnread(); } catch (Throwable ignored) {}
        if (sbn == null || !TOMATO_PKG.equals(sbn.getPackageName())) return;
        IslandController ctl = IslandController.get();
        ctl.tomatoRunning = false;
        ctl.tomatoRemain = null;
        ctl.tomatoPhase = null;
        if (ctl.state == IslandController.ST_TIMER) IslandActions.restoreBase();
        ctl.notifyChanged();
    }

    // ================= Battery Monitor 适配 =================

    private static final java.util.regex.Pattern BM_PCT = java.util.regex.Pattern.compile("(\\d{1,3})\\s*%");
    private static final java.util.regex.Pattern BM_TEMP = java.util.regex.Pattern.compile("(-?\\d+(?:\\.\\d+)?)\\s*°?C");
    private static final java.util.regex.Pattern BM_VOLT = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*V\\b");
    private static final java.util.regex.Pattern BM_CURR = java.util.regex.Pattern.compile("([+-]?\\d+(?:\\.\\d+)?)\\s*(mA|A)\\b");

    /** 从 Battery Monitor 的常驻通知文本中提取电量/温度/电压/电流，供电池胶囊显示 */
    private void applyBatteryMonitor(StatusBarNotification sbn, SettingsStore st) {
        if (!st.batteryMonitorEnabled()) return;
        Notification n = sbn.getNotification();
        if (n == null) return;
        StringBuilder sb = new StringBuilder();
        if (n.extras != null) {
            String[] keys = {
                    Notification.EXTRA_TITLE, Notification.EXTRA_TITLE_BIG,
                    Notification.EXTRA_TEXT, Notification.EXTRA_BIG_TEXT,
                    Notification.EXTRA_SUB_TEXT, Notification.EXTRA_INFO_TEXT
            };
            for (String k : keys) {
                CharSequence cs = n.extras.getCharSequence(k);
                if (cs != null && cs.length() > 0) sb.append(cs).append(' ');
            }
        }
        if (sb.length() == 0) return;
        String txt = sb.toString();
        List<String> parts = new ArrayList<>();
        java.util.regex.Matcher pm = BM_PCT.matcher(txt);
        if (pm.find()) {
            try {
                int lv = Integer.parseInt(pm.group(1));
                if (lv >= 0 && lv <= 100) {
                    IslandController.get().batteryLevel = lv;
                    parts.add(lv + "%");
                }
            } catch (Throwable ignored) {}
        }
        java.util.regex.Matcher tm = BM_TEMP.matcher(txt);
        if (tm.find()) {
            try { parts.add(Math.round(Double.parseDouble(tm.group(1))) + "°C"); } catch (Throwable ignored) {}
        }
        java.util.regex.Matcher vm = BM_VOLT.matcher(txt);
        if (vm.find()) parts.add(vm.group(1) + "V");
        java.util.regex.Matcher cm = BM_CURR.matcher(txt);
        if (cm.find()) parts.add(cm.group(1) + cm.group(2));
        if (parts.isEmpty()) return;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < parts.size() && i < 3; i++) {
            if (out.length() > 0) out.append(" · ");
            out.append(parts.get(i));
        }
        IslandController ctl = IslandController.get();
        String old = ctl.batteryExtra;
        ctl.batteryExtra = out.toString();
        if (!out.toString().equals(old)) ctl.notifyChanged();
    }

    // ================= 图标 =================

    private static final android.util.LruCache<String, Bitmap> ICON_CACHE =
            new android.util.LruCache<>(24);

    /**
     * 取“具体的图标”：通知大图 → 通知 Icon → 应用图标。
     */
    private Bitmap pickIcon(Notification n, String pkg) {
        if (n.extras != null) {
            try {
                Object o = n.extras.getParcelable(Notification.EXTRA_LARGE_ICON_BIG);
                if (o instanceof Bitmap) return scaleUp((Bitmap) o, 168);
                o = n.extras.getParcelable(Notification.EXTRA_LARGE_ICON);
                if (o instanceof Bitmap) return scaleUp((Bitmap) o, 168);
            } catch (Throwable ignored) {}
        }
        try {
            Icon li = n.getLargeIcon();
            if (li != null) {
                Bitmap b = toBitmap(li.loadDrawable(this), 168);
                if (b != null) return b;
            }
        } catch (Throwable ignored) {}

        Bitmap cached = ICON_CACHE.get(pkg);
        if (cached != null && !cached.isRecycled()) return cached;
        try {
            Bitmap b = toBitmap(getPackageManager().getApplicationIcon(pkg), 168);
            if (b != null) {
                ICON_CACHE.put(pkg, b);
                return b;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private Bitmap toBitmap(android.graphics.drawable.Drawable d, int size) {
        if (d == null) return null;
        try {
            Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(b);
            d.setBounds(0, 0, size, size);
            d.draw(c);
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private Bitmap scaleUp(Bitmap src, int size) {
        if (src == null) return null;
        try {
            if (src.getWidth() >= size && src.getHeight() >= size) return src;
            int s = Math.min(src.getWidth(), src.getHeight());
            int x = (src.getWidth() - s) / 2, y = (src.getHeight() - s) / 2;
            Bitmap sq = Bitmap.createBitmap(src, Math.max(0, x), Math.max(0, y),
                    Math.max(1, s), Math.max(1, s));
            return Bitmap.createScaledBitmap(sq, size, size, true);
        } catch (Throwable t) {
            return src;
        }
    }
}
