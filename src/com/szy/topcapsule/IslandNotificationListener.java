package com.szy.topcapsule;

import android.app.Notification;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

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

        SettingsStore st = new SettingsStore(this);
        if (!st.notifEnabled()) return;

        // 免打扰时段
        if (st.inDndWindow()) return;

        // 应用级通知过滤
        if (!st.notifAllowed(pkg)) return;

        Notification n = sbn.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;

        IslandController ctl = IslandController.get();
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

        // 记录曾经弹过通知的应用，方便在设置页里按应用关闭
        try { st.recordNotifApp(pkg, appLabel); } catch (Throwable ignored) {}

        if (n.actions != null && n.actions.length > 0) {
            int c = Math.min(3, n.actions.length);
            Notification.Action[] acts = new Notification.Action[c];
            System.arraycopy(n.actions, 0, acts, 0, c);
            ctl.notifActions = acts;
        } else {
            ctl.notifActions = null;
        }
        ctl.notifTitle = title;
        ctl.notifText = text == null ? "" : text;
        try { ctl.notifIcon = n.getSmallIcon(); } catch (Throwable ignored) { ctl.notifIcon = null; }
        ctl.notifLargeIcon = pickIcon(n, pkg);
        ctl.notifIntent = n.contentIntent;
        ctl.notifApp = appLabel;
        ctl.notifAccent = n.color != 0 ? (n.color | 0xFF000000) : 0xFF0A84FF;

        IslandActions.showTransient(IslandController.ST_NOTIF, 5200);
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
