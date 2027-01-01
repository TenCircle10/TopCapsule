package com.szy.topcapsule;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.BroadcastReceiver;
import android.content.Intent;
import android.os.Build;
import android.os.IBinder;

/**
 * 前台保活服务：仅在用户已开启无障碍服务后由服务拉起，用一条低优先级常驻通知
 * 提高进程优先级，减少被任务清理器直接杀掉的概率。
 *
 * 不申请 root / Shizuku、不自动回写 enabled_accessibility_services、不读写任何系统设置；
 * 服务被系统回收后由 START_STICKY 重启，无障碍开关始终完全由用户控制。
 */
public class IslandKeepAliveService extends Service {

    private static final String CHANNEL = "topcapsule_keepalive";
    private static final int NOTIF_ID = 1107;

    public static void start(Context c) {
        if (c == null) return;
        try {
            Intent i = new Intent(c, IslandKeepAliveService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
        } catch (Throwable ignored) {}
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        startForegroundNotification();
        return START_STICKY;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    private void startForegroundNotification() {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            try {
                NotificationChannel ch = new NotificationChannel(CHANNEL,
                        getString(R.string.keepalive_channel), NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                ch.setSound(null, null);
                ch.enableVibration(false);
                nm.createNotificationChannel(ch);
            } catch (Throwable ignored) {}
        }
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_stat)
                .setContentTitle(getString(R.string.keepalive_title))
                .setContentText(getString(R.string.keepalive_text))
                .setOngoing(true)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setPriority(Notification.PRIORITY_MIN);
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            b.setContentIntent(PendingIntent.getActivity(this, 0, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
        } catch (Throwable ignored) {}
        try { startForeground(NOTIF_ID, b.build()); } catch (Throwable ignored) {}
    }

    /** 开机自启入口：仅拉起前台保活，无障碍开关仍完全由用户手动确认 */
    public static class Boot extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            if (i == null || !Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) return;
            SettingsStore st = new SettingsStore(c);
            if (!st.bootAutostart()) return;
            start(c);
            if (IslandAccessibilityService.isConnected()) return;
            try {
                NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm == null) return;
                if (Build.VERSION.SDK_INT >= 26) {
                    nm.createNotificationChannel(new NotificationChannel(CHANNEL,
                            c.getString(R.string.keepalive_channel), NotificationManager.IMPORTANCE_LOW));
                }
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(c, CHANNEL) : new Notification.Builder(c);
                b.setSmallIcon(R.drawable.ic_stat)
                        .setContentTitle(Loc.t(c, "顶栏胶囊已开机启动"))
                        .setContentText(Loc.t(c, "请开启无障碍服务以继续显示胶囊"))
                        .setAutoCancel(true);
                Intent open = new Intent(c, MainActivity.class);
                open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                b.setContentIntent(PendingIntent.getActivity(c, 0, open,
                        PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
                nm.notify(NOTIF_ID + 1, b.build());
            } catch (Throwable ignored) {}
        }
    }
}
