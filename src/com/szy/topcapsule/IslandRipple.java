package com.szy.topcapsule;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/**
 * 胶囊按钮点击水波纹（解耦第 10 步：从 IslandView 抽出的纯绘制逻辑）。
 *
 * 两层叠加：
 *  1. 按钮内局部涟漪：以触点为圆心、在按钮圆角矩形内扩散；
 *  2. 整卡扩散：以按钮中心为圆心，扩散到整张展开卡的圆角范围（由调用方先裁剪到卡片路径），
 *     类似 Android foreground ripple 的「从按钮扩散到整张卡片」观感。
 *
 * 本类不持有任何 View / 状态字段，时间由调用方传入，便于单独调整时长与强度。
 */
public final class IslandRipple {

    /** 按钮内涟漪时长（ms） */
    public static final long BTN_MS = 380L;
    /** 整卡扩散时长（ms）：比按钮内略长，形成连续扩散 */
    public static final long CARD_MS = 460L;
    /** 整卡扩散的峰值不透明度 */
    private static final float CARD_PEAK = 0.16f;

    private int idx = -1;
    private float cx = 0f, cy = 0f;
    private long startMs = 0L;

    private final Path path = new Path();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /** 在按钮中心启动一次水波纹；idx 为按钮索引，需与绘制时传入的按钮索引一致 */
    public void start(int idx, float cx, float cy, long now) {
        this.idx = idx;
        this.cx = cx;
        this.cy = cy;
        this.startMs = now;
    }

    public void cancel() { idx = -1; }

    public boolean isActive() { return idx >= 0; }

    /** 当前水波纹对应的按钮索引（-1 表示无） */
    public int index() { return idx; }

    /** 整卡扩散是否已结束（用于驱动帧循环与自动重置） */
    public boolean isExpired(long now) { return idx < 0 || now - startMs >= CARD_MS; }

    /**
     * 按钮内局部涟漪：在按钮圆角矩形内裁剪，以触点为圆心扩散并淡出。
     * 颜色按按钮底色亮度自动取深 / 浅，保证在亮底与暗底上都能看见。
     */
    public void drawButton(Canvas c, RectF r, float radius, float alpha,
                           int fill, boolean lightTheme, long now) {
        if (idx < 0) return;
        long el = now - startMs;
        if (el < 0 || el >= BTN_MS) return;
        float t = el / (float) BTN_MS;
        float ease = 1f - (float) Math.pow(1f - t, 3);
        float pad = r.height() * 0.06f;
        float maxR = (float) Math.hypot(Math.max(cx - r.left, r.right - cx),
                Math.max(cy - r.top, r.bottom - cy)) + pad;
        int baseCol = fill != 0 ? fill : (lightTheme ? 0xFF000000 : 0xFFFFFFFF);
        int lum = (((baseCol >> 16) & 0xFF) * 299 + (((baseCol >> 8) & 0xFF) * 587)
                + ((baseCol & 0xFF) * 114)) / 1000;
        int ink = lum > 140 ? 0x33000000 : 0x44FFFFFF;
        int save = c.save();
        path.reset();
        path.addRoundRect(r, radius, radius, Path.Direction.CW);
        c.clipPath(path);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(ink);
        paint.setAlpha((int) (((ink >>> 24) & 0xFF) * (1f - t) * clamp01(alpha)));
        c.drawCircle(cx, cy, Math.max(1f, maxR * ease), paint);
        c.restoreToCount(save);
    }

    /**
     * 整卡扩散：以按钮中心为圆心扩散到覆盖整卡的范围，前段快速涨起、后段淡出。
     * 调用方应已把画布裁剪到卡片圆角路径上（IslandView 在 clipPath(path) 内绘制展开卡）。
     */
    public void drawCard(Canvas c, RectF card, float alpha, boolean lightTheme, long now) {
        if (idx < 0) return;
        long el = now - startMs;
        if (el < 0 || el >= CARD_MS) return;
        float t = el / (float) CARD_MS;
        float ease = 1f - (float) Math.pow(1f - t, 2.4f);
        float maxR = (float) Math.hypot(Math.max(cx - card.left, card.right - cx),
                Math.max(cy - card.top, card.bottom - cy)) + card.height() * 0.08f;
        float fade = t < 0.35f ? 1f : (1f - (t - 0.35f) / 0.65f);
        paint.setShader(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(lightTheme ? 0xFF000000 : 0xFFFFFFFF);
        paint.setAlpha((int) (255 * CARD_PEAK * fade * clamp01(alpha)));
        c.drawCircle(cx, cy, Math.max(1f, maxR * ease), paint);
    }

    private static float clamp01(float v) { return v < 0f ? 0f : (v > 1f ? 1f : v); }
}
