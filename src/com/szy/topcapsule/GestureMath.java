package com.szy.topcapsule;

/**
 * 手势判定口径：只负责把位移/速度换算成语义判定，不持有状态、不碰绘制与动效。
 * 「判定不准」类问题只需改这里；跟手增益在 MotionSpec，弹簧积分在 MotionEngine。
 */
final class GestureMath {

    /** 主轴锁定：1 横滑，2 上滑，0 未锁定；上滑容许左右偏移，先触发者胜出 */
    static int lockAxis(float mdx, float mdy, int current, boolean upEnabled) {
        if (current != 0) return current;
        float t = 14f;
        if (Math.abs(mdx) <= t && Math.abs(mdy) <= t) return 0;
        if (upEnabled && mdy < -t && Math.abs(mdy) >= Math.abs(mdx) * 0.7f) return 2;
        if (Math.abs(mdx) > Math.abs(mdy) * 1.15f) return 1;
        return 0;
    }

    /** 是否超过单击滑动阈值（12dp） */
    static boolean movedBeyondTap(float mdx, float mdy, float threshold) {
        return Math.abs(mdx) > threshold || Math.abs(mdy) > threshold;
    }

    /** 横向占优判定 */
    static boolean horizontalDominant(float mdx, float mdy) {
        return Math.abs(mdy) < Math.abs(mdx) / 2f;
    }

    /** 从按下点相对胶囊中心判断「向内/向外」 */
    static boolean isInward(float startX, float centerX, float mdx) {
        return startX < centerX ? mdx > 0 : mdx < 0;
    }

    /** 边缘起手 22% / 中间侧 36% 提交收拢，或快速向内甩动 */
    static boolean shouldCommitSwipe(float progress, float inwardV, boolean fromEdge) {
        return progress > (fromEdge ? 0.22f : 0.36f) || inwardV > 420f;
    }

    /** 340ms 内、30dp/30dp 范围内视为双击 */
    static boolean isDoubleTap(long now, long last, float dx, float dy, float threshold) {
        return last > 0 && now - last < 340L
                && Math.abs(dx) < threshold && Math.abs(dy) < threshold;
    }

    private GestureMath() {}
}
