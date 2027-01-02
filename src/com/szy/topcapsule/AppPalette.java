package com.szy.topcapsule;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;

/**
 * 设置页明暗调色板（解耦第 6 步：纯逻辑，与胶囊主题完全独立）。
 *
 * 参考 HyperOS 深色规范：避免白色分割线、正文对比度 >= 4.5:1、OLED 档纯黑底。
 * 与胶囊主题（SettingsStore.theme）解耦：胶囊默认暗色调，设置页可单独浅/深/纯黑/跟随系统。
 */
public final class AppPalette {

    public final int canvas, card, label, secondary, separator, field, mediaText;
    public final boolean dark;

    private AppPalette(int canvas, int card, int label, int secondary,
                       int separator, int field, int mediaText, boolean dark) {
        this.canvas = canvas;
        this.card = card;
        this.label = label;
        this.secondary = secondary;
        this.separator = separator;
        this.field = field;
        this.mediaText = mediaText;
        this.dark = dark;
    }

    /** 依据设置页独立模式与系统夜间标志解析色板 */
    public static AppPalette resolve(SettingsStore st, boolean systemNight) {
        int mode = st.appThemeMode();
        boolean oled = mode == SettingsStore.APP_THEME_OLED;
        boolean dark = mode == SettingsStore.APP_THEME_DARK || oled
                || (mode == SettingsStore.APP_THEME_SYSTEM && systemNight);
        if (dark) {
            return new AppPalette(
                    oled ? 0xFF000000 : 0xFF101115,
                    oled ? 0xFF0B0B0D : 0xFF1A1B21,
                    0xFFF2F3F7,
                    0xFF9A9AA2,
                    oled ? 0xFF1C1D22 : 0xFF262830,
                    oled ? 0xFF141519 : 0xFF23252C,
                    0xFFE8E9EE,
                    true);
        }
        return new AppPalette(
                0xFFF2F2F7, 0xFFFFFFFF, 0xFF111114,
                0xFF6E6E75, 0xFFE6E6EA, 0xFFF4F4F7,
                0xFF3C3C43, false);
    }

    public static AppPalette resolve(SettingsStore st, Context c) {
        boolean night = (c.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        return resolve(st, night);
    }

    /** 同步窗口背景与系统栏底色，消除重建瞬间白闪 */
    public void applyToWindow(Window w) {
        if (w == null) return;
        try {
            w.setBackgroundDrawable(new ColorDrawable(canvas));
            w.setStatusBarColor(canvas);
            w.setNavigationBarColor(canvas);
        } catch (Throwable ignored) {}
    }

    public static String modeName(int mode) {
        if (mode == SettingsStore.APP_THEME_LIGHT) return "浅色";
        if (mode == SettingsStore.APP_THEME_DARK) return "深色";
        if (mode == SettingsStore.APP_THEME_OLED) return "OLED 纯黑";
        return "跟随系统";
    }
}
