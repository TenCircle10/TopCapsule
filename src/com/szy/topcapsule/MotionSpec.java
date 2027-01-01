package com.szy.topcapsule;

/**
 * 动效参数规格：只描述「每种场景该用什么样的刚度和阻尼」，不持有任何运行状态。
 * 动效风格（舒缓 / 标准 / 利落）在这里统一缩放，具体积分由 MotionEngine 负责。
 */
final class MotionSpec {

    static final class Profile {
        final float wK, wC, hK, hC, rK, rC, eK, eC, cK, cC, xK, xC, aK, aC;
        Profile(float wK, float wC, float hK, float hC, float rK, float rC,
                float eK, float eC, float cK, float cC, float xK, float xC,
                float aK, float aC) {
            this.wK = wK; this.wC = wC; this.hK = hK; this.hC = hC;
            this.rK = rK; this.rC = rC; this.eK = eK; this.eC = eC;
            this.cK = cK; this.cC = cC; this.xK = xK; this.xC = xC;
            this.aK = aK; this.aC = aC;
        }
    }

    private static float k(int style) {
        return style == 0 ? 0.72f : (style == 2 ? 1.38f : 1f);
    }
    private static float c(int style) {
        return style == 0 ? 0.93f : (style == 2 ? 1.10f : 1f);
    }

    /** 展开：外壳舒缓舒展并带约 3% 克制回弹，内容慢半拍淡入 */
    static Profile open(int style) {
        float mk = k(style), mc = c(style);
        return new Profile(
                195 * mk, 20.5f * mc, 190 * mk, 20 * mc,
                200 * mk, 21 * mc,   205 * mk, 22 * mc,
                190 * mk, 22 * mc,   210 * mk, 22 * mc,
                260, 28);
    }

    /** 收起：放缓、优雅收敛，轻轻收腰后从容归位 */
    static Profile close(int style) {
        float mk = k(style), mc = c(style);
        return new Profile(
                185 * mk, 19 * mc, 195 * mk, 20 * mc,
                195 * mk, 20 * mc, 200 * mk, 21 * mc,
                195 * mk, 22 * mc, 195 * mk, 20 * mc,
                0, 0);
    }

    /** 隐藏：向状态栏方向收拢并顺势上浮渐隐 */
    static Profile hide(int style) {
        float mk = k(style), mc = c(style);
        return new Profile(
                230 * mk, 22 * mc, 240 * mk, 23 * mc,
                240 * mk, 23 * mc, 240 * mk, 23 * mc,
                220 * mk, 22 * mc, 240 * mk, 23 * mc,
                0, 0);
    }

    /** 回弹：隐藏态唤出时的克制弹性 */
    static Profile bounce(int style) {
        float mk = k(style), mc = c(style);
        return new Profile(
                300 * mk, 21 * mc, 320 * mk, 23 * mc,
                300 * mk, 18 * mc, 205 * mk, 22 * mc,
                260 * mk, 24 * mc, 280 * mk, 20 * mc,
                260, 24);
    }

    /** 横滑跟手增益：两端严格 1:1，靠中间两侧先快追手再渐进阻尼缓收 */
    static float followGain(boolean fromEdge, float progress) {
        if (fromEdge) return 1f;
        if (progress < 0.14f) return 1.55f;
        return 0.85f - 0.40f * clamp01((progress - 0.14f) / 0.7f);
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private MotionSpec() {}
}
