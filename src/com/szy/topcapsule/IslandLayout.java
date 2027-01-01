package com.szy.topcapsule;

import android.content.Context;
import android.util.DisplayMetrics;

/**
 * 布局计算（渐进解耦第 4 步）。
 *
 * 承担与绘制无关的尺寸推导：屏幕形态判断、面板基础宽度、设备宽度系数、
 * 各状态展开卡目标高度。IslandView 只保留薄封装调用，行为零变化。
 */
final class IslandLayout {

    private IslandLayout() {}

    /** 屏幕宽度（dp）：平板/横屏需要等比放宽胶囊，而不是固定手机宽度 */
    static float screenWdp(Context c) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        return dm.widthPixels / Math.max(1f, dm.density);
    }

    static boolean isLandscape(Context c) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        return dm.widthPixels > dm.heightPixels;
    }

    /** 相对 360dp 手机的设备宽度系数，限制在 0.9~1.8，避免平板显得过窄 */
    static float deviceWidthScale(Context c) {
        return Math.max(0.9f, Math.min(1.8f, screenWdp(c) / 360f));
    }

    /** 展开卡片基础宽度：竖屏随屏宽增长但封顶，横屏按较短边比例放宽 */
    static float panelBaseW(Context c) {
        DisplayMetrics dm = c.getResources().getDisplayMetrics();
        float sw = screenWdp(c);
        float sh = dm.heightPixels / Math.max(1f, dm.density);
        // 全部在 dp 空间计算后再转 px
        float base = isLandscape(c)
                ? Math.min(sw * 0.42f, Math.max(420f, sh * 0.72f))
                : Math.min(sw * 0.86f, 400f);
        return Math.max(300f, base);
    }

    /** 收起态单行宽度按设备系数与宽度缩放换算（返回设备系数乘积，dp 值） */
    static float scaledDp(Context c, SettingsStore st, float baseDp) {
        return baseDp * deviceWidthScale(c) * st.widthScale();
    }

    /** 各状态展开卡目标高度（dp，未乘缩放） */
    static float expandedHeightDp(int s, SettingsStore st) {
        switch (s) {
            case IslandController.ST_MUSIC:
                return st.lyricsLines() == 0 ? 232 : 268;
            case IslandController.ST_TIMER: return 200;
            case IslandController.ST_NOTIF: return 168;
            case IslandController.ST_QUICK: return 168;
            case IslandController.ST_BT: return 210;
            case IslandController.ST_CHARGING: return 182;
            case IslandController.ST_VOLUME: return 168;
            case IslandController.ST_HEADSET: return 158;
            case IslandController.ST_FLASHLIGHT: return 158;
            case IslandController.ST_TIMER_DONE: return 158;
            default: return 150;
        }
    }
}
