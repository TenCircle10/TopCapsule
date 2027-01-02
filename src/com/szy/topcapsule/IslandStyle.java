package com.szy.topcapsule;

/**
 * 胶囊与卫星球共用的主题材质规范（解耦第 9 步：类似 CSS 类的「样式表」）。
 *
 * 只描述「某主题用什么底色 / 渐变 / 玻璃材质 / 描边」，不做任何绘制；
 * IslandView 的胶囊底（ensureBg）与卫星球底（drawOrbSurface）都从这里取色，
 * 保证卫星球严格跟随胶囊主题（深色 / 浅色 / 毛玻璃 / 跟随封面 / 液态玻璃 / 纯黑），
 * 不再出现写死的黑色圆底。
 */
public final class IslandStyle {

    private IslandStyle() {}

    /** 纯色主题（不铺渐变） */
    public static boolean isSolid(int theme) {
        return theme == SettingsStore.THEME_LIGHT || theme == SettingsStore.THEME_OLED;
    }

    /** 纯色主题底色 / 渐变主题顶部色 */
    public static int fillTop(int theme, int accent) {
        switch (theme) {
            case SettingsStore.THEME_LIGHT:  return 0xFFFBFBFE;
            case SettingsStore.THEME_GLASS:  return 0xD92A3442;
            case SettingsStore.THEME_LIQUID: return 0x9E465C7A;
            case SettingsStore.THEME_OLED:   return 0xFF000000;
            case SettingsStore.THEME_ART:    return mix(accent, 0xFF1C1C22, 0.52f);
            default:                          return 0xFF17171C;
        }
    }

    /** 渐变主题底部色（纯色主题与 fillTop 相同） */
    public static int fillBottom(int theme, int accent) {
        switch (theme) {
            case SettingsStore.THEME_LIGHT:  return 0xFFFBFBFE;
            case SettingsStore.THEME_GLASS:  return 0xB8141A24;
            case SettingsStore.THEME_LIQUID: return 0x6E16202F;
            case SettingsStore.THEME_OLED:   return 0xFF000000;
            case SettingsStore.THEME_ART:    return mix(accent, 0xFF060608, 0.86f);
            default:                          return 0xFF060608;
        }
    }

    /** 叠加的玻璃材质类型；0 表示无额外玻璃层 */
    public static int glassOf(int theme) {
        if (theme == SettingsStore.THEME_GLASS) return SettingsStore.THEME_GLASS;
        if (theme == SettingsStore.THEME_LIQUID) return SettingsStore.THEME_LIQUID;
        return 0;
    }

    public static int mix(int a, int b, float t) {
        if (t < 0f) t = 0f;
        if (t > 1f) t = 1f;
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }
}
