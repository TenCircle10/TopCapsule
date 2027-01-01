package com.szy.topcapsule;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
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
}
