package com.szy.topcapsule;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.View;

/**
 * MIUIX 风格滑块：圆角轨道 + 强调色填充，拖动时拇指放大并在上方弹出数值气泡。
 * 纯自绘（不依赖 SeekBar），支持 0.5 步进的绝对值（sp）模式。
 */
public class MiuiSlider extends View {

    public interface OnChange { void onChanged(float v); }

    private float min = 0f, max = 100f, value = 0f;
    private float step = 0f;             // 0 = 连续（百分比模式）；>0 = 吸附步进（sp 模式 0.5）
    private String unit = "";
    private OnChange cb = null;
    private boolean dragging = false;

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path path = new Path();
    private int accent = 0xFF0A84FF;
    private int trackColor = 0x22000000;
    private int bubbleText = 0xFFFFFFFF;
    private int bubbleBg = 0xFF0A84FF;

    public MiuiSlider(Context c) { super(c); }
    public MiuiSlider(Context c, AttributeSet a) { super(c, a); }
    public MiuiSlider(Context c, AttributeSet a, int s) { super(c, a, s); }

    public void setRange(float min, float max) {
        this.min = min;
        this.max = max;
        value = clamp(value);
        invalidate();
    }
    public void setStep(float step) { this.step = step; }
    public void setUnit(String unit) { this.unit = unit == null ? "" : unit; invalidate(); }
    public void setOnChange(OnChange cb) { this.cb = cb; }
    public void setValue(float v) { value = clamp(v); invalidate(); }
    public void setColors(int accent, int track, int bubbleBg, int bubbleText) {
        this.accent = accent;
        this.trackColor = track;
        this.bubbleBg = bubbleBg;
        this.bubbleText = bubbleText;
        invalidate();
    }

    private float clamp(float v) { return Math.max(min, Math.min(max, v)); }

    private float snapped(float v) {
        if (step <= 0f) return v;
        float k = (v - min) / step;
        return min + Math.round(k) * step;
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    private String fmt(float v) {
        boolean half = step > 0f && Math.abs(Math.round(v * 2f) - v * 2f) > 0.01f;
        String n = half ? String.valueOf(v) : String.valueOf(Math.round(v));
        return n + unit;
    }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float padX = dp(10);
        float trackY = dragging ? h * 0.66f : h * 0.5f;
        float trackH = dragging ? dp(7) : dp(5);
        float r = trackH / 2f;
        float thumbX = padX + (w - 2 * padX) * (max > min ? (value - min) / (max - min) : 0f);

        rect.set(padX, trackY - r, w - padX, trackY + r);
        p.setStyle(Paint.Style.FILL);
        p.setColor(trackColor);
        c.drawRoundRect(rect, r, r, p);
        rect.set(padX, trackY - r, thumbX, trackY + r);
        p.setColor(accent);
        c.drawRoundRect(rect, r, r, p);

        float thumbR = dragging ? dp(10) : dp(8);
        p.setColor(0xFFFFFFFF);
        c.drawCircle(thumbX, trackY, thumbR, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1));
        p.setColor(0x33000000);
        c.drawCircle(thumbX, trackY, thumbR, p);
        p.setStyle(Paint.Style.FILL);

        if (dragging) {
            String text = fmt(value);
            tp.setTextSize(dp(13));
            tp.setTextAlign(Paint.Align.CENTER);
            float tw = tp.measureText(text);
            float bw = Math.max(dp(36), tw + dp(14));
            float by = trackY - thumbR - dp(14);
            rect.set(thumbX - bw / 2f, by - dp(17), thumbX + bw / 2f, by);
            p.setColor(bubbleBg);
            c.drawRoundRect(rect, dp(9), dp(9), p);
            path.reset();
            path.moveTo(thumbX - dp(4), by);
            path.lineTo(thumbX + dp(4), by);
            path.lineTo(thumbX, by + dp(4));
            path.close();
            c.drawPath(path, p);
            tp.setColor(bubbleText);
            c.drawText(text, thumbX, by - dp(5.5f), tp);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX();
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                dragging = true;
                getParent().requestDisallowInterceptTouchEvent(true);
                value = clamp(snapped(min + (max - min)
                        * (x - dp(10)) / Math.max(1f, getWidth() - 2 * dp(10))));
                invalidate();
                if (cb != null) cb.onChanged(value);
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                value = clamp(snapped(value));
                invalidate();
                if (cb != null) cb.onChanged(value);
                performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
                return true;
        }
        return super.onTouchEvent(ev);
    }
}
