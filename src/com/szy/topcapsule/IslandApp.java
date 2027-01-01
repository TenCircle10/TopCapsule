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
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new Thread.UncaughtExceptionHandler() {
            @Override public void uncaughtException(Thread t, Throwable e) {
                save(IslandApp.this, e);
                if (def != null) def.uncaughtException(t, e);
            }
        });
        try { IslandActions.init(this); } catch (Throwable ignored) {}
        try { Lyrics.attach(this); } catch (Throwable ignored) {}
    }

    static void save(Context c, Throwable e) {
        try {
            StringWriter sw = new StringWriter();
            sw.write("时间: " + new java.util.Date().toString() + "\n");
            sw.write("机型: " + android.os.Build.MODEL + " / Android " + android.os.Build.VERSION.RELEASE + "\n\n");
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
