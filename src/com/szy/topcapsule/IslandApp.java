package com.szy.topcapsule;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * 崩溃自捕获：最近一次未捕获异常只保存在应用私有 SharedPreferences 中，
 * 下次打开设置页可查看，不写入外部存储、不上传。
 */
public class IslandApp extends Application {

    private static final String PREF = "crash_log";

    @Override
    public void onCreate() {
        super.onCreate();
        try { pruneCrashGuard(this); } catch (Throwable ignored) {}
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                save(IslandApp.this, e);
                Diag.log("crash", "uncaught in " + t.getName(), e);
                noteCrash(IslandApp.this);
                if (def != null) def.uncaughtException(t, e);
            }
        });
        try { IslandActions.init(this); } catch (Throwable ignored) {}
        try { Lyrics.attach(this); } catch (Throwable ignored) {}
    }

    /** 启动时清理过期的崩溃时间戳 */
    private static void pruneCrashGuard(Context c) {
        SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        int recent = 0;
        for (String part : sp.getString("crash_times", "").split(",")) {
            if (part.isEmpty()) continue;
            try {
                long t = Long.parseLong(part);
                if (now - t < 10 * 60_000L) { sb.append(t).append(','); recent++; }
            } catch (NumberFormatException ignored) {}
        }
        sp.edit().putString("crash_times", sb.toString()).apply();
        if (recent >= 3) new SettingsStore(c).setSafeMode(true);
    }

    /** 记录本次崩溃；10 分钟内连续 3 次即进入安全模式（下次服务连接时不再绘制悬浮层） */
    private static void noteCrash(Context c) {
        try {
            SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            long now = System.currentTimeMillis();
            StringBuilder sb = new StringBuilder();
            int recent = 0;
            for (String part : sp.getString("crash_times", "").split(",")) {
                if (part.isEmpty()) continue;
                try {
                    long t = Long.parseLong(part);
                    if (now - t < 10 * 60_000L) { sb.append(t).append(','); recent++; }
                } catch (NumberFormatException ignored) {}
            }
            sb.append(now).append(',');
            recent++;
            sp.edit().putString("crash_times", sb.toString()).apply();
            if (recent >= 3) new SettingsStore(c).setSafeMode(true);
        } catch (Throwable ignored) {}
    }

    static void save(Context c, Throwable e) {
        try {
            StringWriter sw = new StringWriter();
            sw.write(Loc.t(c, "时间: ") + new java.util.Date().toString() + "\n");
            sw.write(Loc.t(c, "机型: ") + android.os.Build.MODEL + " / Android " + android.os.Build.VERSION.RELEASE + "\n\n");
            e.printStackTrace(new PrintWriter(sw));
            SharedPreferences sp = c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
            sp.edit().putString("last", sw.toString()).apply();
        } catch (Throwable ignored) {}
    }

    public static String last(Context c) {
        try {
            return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("last", null);
        } catch (Throwable t) { return null; }
    }

    public static void clear(Context c) {
        try { c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply(); } catch (Throwable ignored) {}
    }
}
