package com.szy.topcapsule;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 设置页 UI 组件与外观规范（解耦第 11 步：从 MainActivity 抽出的「设置页样式表」）。
 *
 * 参考 HyperOS / iOS 分组设置：
 *  - 分组标题 13sp、左缩进 28dp（与卡片内标题对齐）
 *  - 卡片圆角 18dp、左右留白 16dp
 *  - 行最小高度 54dp，标题 15.5sp、副标题 12sp
 *  - 主菜单入口行左侧带 28dp 彩色圆角徽章（类 iOS 设置 / HyperOS 图标）
 *
 * 只负责「怎么画」，「画什么」与业务逻辑仍留在 MainActivity，逐步迁移不破坏现有调用。
 */
public final class SettingsUi {

    public interface Host {
        Context ctx();
        int dp(float v);
        boolean dark();
        int cCanvas();
        int cCard();
        int cLabel();
        int cSecondary();
        int cField();
        int cSeparator();
        /** 把设置项登记进搜索引擎索引（页内锚点定位用） */
        void registerSetting(String title, String subtitle, View view);
    }

    private final Host host;

    public SettingsUi(Host host) { this.host = host; }

    // ================= 基础 =================

    public GradientDrawable round(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(host.dp(radiusDp));
        return d;
    }

    /** 可点击控件的圆角底：系统默认涟漪（与胶囊内的「胶囊按钮水波纹」开关互不影响） */
    public Drawable pressableBg(int color, float radiusDp) {
        GradientDrawable g = round(color, radiusDp);
        return new RippleDrawable(
                ColorStateList.valueOf(host.dark() ? 0x40FFFFFF : 0x22000000), g, null);
    }

    public TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(host.ctx());
        tv.setText(Loc.t(host.ctx(), s));
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return tv;
    }

    // ================= 分组 / 卡片 =================

    /** 分组标题：iOS / HyperOS 式小号灰字，与卡片内文字左对齐 */
    public TextView sectionHeader(LinearLayout parent, String title) {
        TextView tv = text(title, 13f, host.cSecondary(), false);
        tv.setPadding(host.dp(28), host.dp(22), host.dp(16), host.dp(8));
        parent.addView(tv);
        host.registerSetting(title, "", tv);
        return tv;
    }

    public LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(host.ctx());
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(host.cCard(), 18));
        c.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(host.dp(16), 0, host.dp(16), 0);
        c.setLayoutParams(lp);
        parent.addView(c);
        return c;
    }

    public void sep(LinearLayout card) {
        sep(card, 16);
    }

    public void sep(LinearLayout card, int insetDp) {
        if (card.getChildCount() == 0) return;
        View v = new View(host.ctx());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(host.dp(insetDp), 0, 0, 0);
        v.setLayoutParams(lp);
        v.setBackgroundColor(host.cSeparator());
        card.addView(v);
    }

    // ================= 行 =================

    /** 普通设置行：标题 + 可选副标题 + 右侧控件 / 值 + 可选点击 */
    public LinearLayout row(LinearLayout card, String title, String subtitle,
                            View trailing, View.OnClickListener click) {
        sep(card);
        LinearLayout r = baseRow();
        r.addView(contentCol(title, subtitle));
        attachTrailing(r, trailing, click);
        card.addView(r);
        host.registerSetting(title, subtitle, r);
        return r;
    }

    /** 带彩色圆角徽章的入口行（主菜单 / 分组入口用） */
    public LinearLayout iconRow(LinearLayout card, int iconColor, String glyph,
                                String title, String subtitle, View trailing, View.OnClickListener click) {
        sep(card, 56);
        LinearLayout r = baseRow();
        TextView badge = text(glyph, 13f, 0xFFFFFFFF, true);
        badge.setGravity(Gravity.CENTER);
        badge.setBackground(round(iconColor, 8));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(host.dp(28), host.dp(28));
        blp.setMargins(0, 0, host.dp(12), 0);
        badge.setLayoutParams(blp);
        r.addView(badge);
        r.addView(contentCol(title, subtitle));
        attachTrailing(r, trailing, click);
        card.addView(r);
        host.registerSetting(title, subtitle, r);
        return r;
    }

    private LinearLayout baseRow() {
        LinearLayout r = new LinearLayout(host.ctx());
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(host.dp(54));
        r.setPadding(host.dp(16), host.dp(11), host.dp(16), host.dp(11));
        return r;
    }

    private LinearLayout contentCol(String title, String subtitle) {
        LinearLayout col = new LinearLayout(host.ctx());
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(text(title, 15.5f, host.cLabel(), false));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = text(subtitle, 12f, host.cSecondary(), false);
            s.setPadding(0, host.dp(2), 0, 0);
            s.setLineSpacing(host.dp(2), 1f);
            col.addView(s);
        }
        return col;
    }

    private void attachTrailing(LinearLayout r, View trailing, View.OnClickListener click) {
        if (trailing != null) {
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tp.setMargins(host.dp(12), 0, 0, 0);
            trailing.setLayoutParams(tp);
            r.addView(trailing);
        }
        if (click != null) {
            r.setOnClickListener(click);
            // 系统 ripple 前景：点击时涟漪从触点扩散（背景由 card 提供，保持圆角裁剪）
            android.util.TypedValue tv = new android.util.TypedValue();
            if (host.ctx().getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                r.setBackgroundResource(tv.resourceId);
            }
        }
    }

    public void note(LinearLayout card, String msg) {
        TextView tv = text(msg, 11.5f, host.cSecondary(), false);
        tv.setPadding(host.dp(16), host.dp(10), host.dp(16), host.dp(14));
        tv.setLineSpacing(host.dp(3), 1f);
        card.addView(tv);
    }

    // ================= 右侧控件 =================

    public View chevron() {
        return text("›", 18f, 0xFFC4C4C8, false);
    }

    public View valueText(String s) {
        return text(s, 13.5f, host.cSecondary(), false);
    }

    public TextView iconBtn(String label, View.OnClickListener click) {
        TextView tv = text(label, 12.5f, host.cLabel(), true);
        tv.setGravity(Gravity.CENTER);
        tv.setPadding(0, 0, 0, 0);
        tv.setBackground(pressableBg(host.dark() ? 0x14FFFFFF : 0x0D000000, 8));
        tv.setOnClickListener(click);
        int sz = host.dp(30);
        tv.setLayoutParams(new LinearLayout.LayoutParams(sz, sz));
        return tv;
    }

    /** 截断文本辅助：用于返回是否为空，保持与 MainActivity 原逻辑一致 */
    public static boolean empty(CharSequence s) {
        return TextUtils.isEmpty(s);
    }
}
