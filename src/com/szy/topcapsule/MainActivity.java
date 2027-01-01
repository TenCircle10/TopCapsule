package com.szy.topcapsule;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 设置页：分组卡片列表。全部功能都在这一页完成配置，不依赖任何第三方服务。
 */
public class MainActivity extends Activity {

    private static final int CANVAS = 0xFFF2F2F7;
    private static final int CARD = 0xFFFFFFFF;
    private static final int LABEL = 0xFF111114;
    private static final int SECONDARY = 0xFF8A8A8E;
    private static final int SEPARATOR = 0xFFE6E6EA;
    private static final int BLUE = 0xFF007AFF;
    private static final int GREEN = 0xFF34C759;
    private static final int FIELD = 0xFFF4F4F7;

    private static final int[] ACCENTS = {
            0xFF0A84FF, 0xFF30D158, 0xFFFF9F0A, 0xFFFF375F, 0xFFBF5AF2, 0xFF64D2FF
    };
    private static final String[] ACCENT_NAMES = {"蓝", "绿", "橙", "粉", "紫", "青"};

    private final DeviceProfile profile = new DeviceProfile(this);
    private TextView statusLine;
    private TextView mediaLine;
    private TextView a11yChip;
    private TextView nlsChip;
    private RoundedImageView heroCover;
    private IslandPreview preview;
    private TextView[] chips;
    private TextView[] accentChips;
    private SettingsStore st;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        st = new SettingsStore(this);
        try {
            build();
        } catch (Throwable t) {
            IslandApp.save(this, t);
            TextView tv = new TextView(this);
            tv.setText("初始化失败：\n" + android.util.Log.getStackTraceString(t));
            tv.setTextSize(12);
            tv.setPadding(dp(20), dp(40), dp(20), dp(20));
            setContentView(tv);
        }
    }

    // ================= 基础 =================

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return tv;
    }

    private void header(LinearLayout parent, String title) {
        TextView tv = text(title, 12.5f, SECONDARY, false);
        tv.setPadding(dp(30), dp(20), dp(20), dp(7));
        parent.addView(tv);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 14));
        c.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), 0, dp(16), 0);
        c.setLayoutParams(lp);
        parent.addView(c);
        return c;
    }

    private void sep(LinearLayout card) {
        if (card.getChildCount() == 0) return;
        View v = new View(this);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.setMargins(dp(16), 0, 0, 0);
        v.setLayoutParams(lp);
        v.setBackgroundColor(SEPARATOR);
        card.addView(v);
    }

    private LinearLayout addRow(LinearLayout card, String title, String subtitle,
                                View trailing, View.OnClickListener click) {
        sep(card);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(52));
        r.setPadding(dp(16), dp(11), dp(16), dp(11));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(text(title, 15f, LABEL, false));
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView s = text(subtitle, 11.5f, SECONDARY, false);
            s.setPadding(0, dp(2), 0, 0);
            s.setLineSpacing(dp(2), 1f);
            col.addView(s);
        }
        r.addView(col);

        if (trailing != null) {
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tp.setMargins(dp(12), 0, 0, 0);
            trailing.setLayoutParams(tp);
            r.addView(trailing);
        }
        if (click != null) {
            r.setOnClickListener(click);
            TypedValue tv = new TypedValue();
            if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) {
                r.setBackgroundResource(tv.resourceId);
            }
        }
        card.addView(r);
        return r;
    }

    private void note(LinearLayout card, String msg) {
        TextView tv = text(msg, 11f, SECONDARY, false);
        tv.setPadding(dp(16), dp(10), dp(16), dp(14));
        tv.setLineSpacing(dp(3), 1f);
        card.addView(tv);
    }

    private boolean isPercentKey(String key) {
        return "width_scale".equals(key) || "bg_alpha".equals(key)
                || "radius_scale".equals(key) || "font_scale".equals(key);
    }

    private float sliderValue(SettingsStore st, String key) {
        if ("width_scale".equals(key)) return st.widthScale() * 100f;
        if ("bg_alpha".equals(key)) return st.bgAlpha() * 100f;
        if ("radius_scale".equals(key)) return st.radiusScale() * 100f;
        if ("font_scale".equals(key)) return st.fontScale() * 100f;
        if ("offset_y".equals(key)) return st.offsetY();
        return st.offsetX();
    }

    private void addSliderRow(LinearLayout card, String title, final String key,
                              final int min, final int max, final String unit) {
        sep(card);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(16), dp(12), dp(16), dp(4));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = text(title, 15f, LABEL, false);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(t);
        final TextView val = text("", 13.5f, SECONDARY, false);
        head.addView(val);
        wrap.addView(head);

        SeekBar sb = new SeekBar(this);
        sb.setMax(max - min);
        sb.setProgressTintList(ColorStateList.valueOf(BLUE));
        sb.setThumbTintList(ColorStateList.valueOf(BLUE));
        sb.setPadding(dp(2), dp(6), dp(2), dp(2));

        float cur = Math.max(min, Math.min(max, sliderValue(st, key)));
        sb.setProgress(Math.round(cur) - min);
        val.setText(Math.round(cur) + unit);

        sb.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int prog, boolean fromUser) {
                float v = min + prog;
                val.setText(Math.round(v) + unit);
                if (!fromUser) return;
                if (isPercentKey(key)) st.put(key, v / 100f);
                else st.put(key, v);
                if (preview != null) preview.refresh();
                IslandController.get().notifyChanged();
                IslandAccessibilityService.refreshPosition();
            }
            @Override public void onStartTrackingTouch(SeekBar s) {}
            @Override public void onStopTrackingTouch(SeekBar s) {}
        });
        wrap.addView(sb);
        card.addView(wrap);
    }

    private View iosSwitch(final String key, boolean def) {
        final IslandSwitch sw = new IslandSwitch(this);
        sw.setChecked(st.getBoolean(key, def));
        sw.setOnChange(new IslandSwitch.OnChange() {
            @Override public void onChanged(boolean v) {
                st.put(key, v);
                if (preview != null) preview.refresh();
                IslandController.get().notifyChanged();
                IslandAccessibilityService.refreshVisibility();
            }
        });
        return sw;
    }

    private View switchWith(boolean checked, final IslandSwitch.OnChange cb) {
        final IslandSwitch sw = new IslandSwitch(this);
        sw.setChecked(checked);
        sw.setOnChange(cb);
        return sw;
    }

    private View chevron() {
        return text("›", 18f, 0xFFC4C4C8, false);
    }

    private View valueText(String s) {
        return text(s, 13f, SECONDARY, false);
    }

    // ================= 页面 =================

    private void build() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(CANVAS);
        sv.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(0, dp(26), 0, dp(36));
        sv.addView(root, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = text("顶栏胶囊", 32f, LABEL, true);
        title.setPadding(dp(20), dp(12), dp(20), dp(2));
        root.addView(title);
        TextView sub = text("TopCapsule · " + profile.modelName, 12f, SECONDARY, false);
        sub.setPadding(dp(20), dp(3), dp(20), dp(12));
        root.addView(sub);

        // ---------- Hero ----------
        FrameLayout hero = new FrameLayout(this);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(220));
        hlp.setMargins(dp(16), 0, dp(16), 0);
        hero.setLayoutParams(hlp);
        hero.setBackground(round(0xFF15151B, 20));
        hero.setClipToOutline(true);

        RoundedImageView bg = new RoundedImageView(this);
        bg.setRadiusDp(20);
        bg.setAnchorY(0.04f);
        try { bg.setImageResourceFull(R.drawable.base_cover); } catch (Throwable ignored) {}
        hero.addView(bg, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View scrim = new View(this);
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{0xE60B0712, 0xBF0B0712, 0x5C0B0712, 0x140B0712});
        scrim.setBackground(gd);
        hero.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        heroCover = new RoundedImageView(this);
        heroCover.setRadiusDp(14);
        heroCover.setBackground(round(0x33FFFFFF, 14));
        FrameLayout.LayoutParams cvp = new FrameLayout.LayoutParams(dp(58), dp(58));
        cvp.gravity = Gravity.END | Gravity.TOP;
        cvp.setMargins(0, dp(16), dp(16), 0);
        heroCover.setVisibility(View.GONE);
        hero.addView(heroCover, cvp);

        LinearLayout heroInfo = new LinearLayout(this);
        heroInfo.setOrientation(LinearLayout.VERTICAL);
        heroInfo.setPadding(dp(18), dp(14), dp(18), dp(16));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.gravity = Gravity.BOTTOM;
        heroInfo.setLayoutParams(ilp);
        heroInfo.setGravity(Gravity.BOTTOM);

        LinearLayout nameRow = new LinearLayout(this);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        IslandBadge badge = new IslandBadge(this);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(28), dp(28));
        blp.setMargins(0, 0, dp(8), 0);
        badge.setLayoutParams(blp);
        nameRow.addView(badge);

        TextView heroTitle = text("顶栏胶囊", 22f, Color.WHITE, true);
        nameRow.addView(heroTitle);
        heroInfo.addView(nameRow);

        statusLine = text("检测中…", 12.5f, 0xFFE8DFF0, false);
        statusLine.setPadding(0, dp(7), 0, 0);
        heroInfo.addView(statusLine);

        TextView model = text("Android " + profile.sdkLevel + " · " + profile.screenWdp
                + "×" + profile.screenHdp + "dp · " + profile.densityDpi + "dpi",
                10.5f, 0xFFB7A9C2, false);
        model.setPadding(0, dp(4), 0, 0);
        heroInfo.addView(model);

        hero.addView(heroInfo);
        hero.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openAccessibility(); }
        });
        root.addView(hero);

        // ---------- 安全模式提示 ----------
        if (st.safeMode()) {
            header(root, "安全保护");
            LinearLayout safeCard = card(root);
            note(safeCard, "检测到胶囊在 10 分钟内连续崩溃 3 次，已自动暂停悬浮层绘制以防影响系统。"
                    + "你的系统设置与无障碍开关均未被改动。");
            addRow(safeCard, "恢复正常绘制", "重新挂载悬浮层（若仍异常会再次自动暂停）", chevron(),
                    new View.OnClickListener() { @Override public void onClick(View v) {
                        boolean ok = IslandAccessibilityService.recoverFromSafeMode();
                        st.setSafeMode(false);
                        toast(ok ? "已恢复绘制" : "请重新开关一次无障碍服务");
                        recreate();
                    } });
        }

        // ---------- 权限 ----------
        header(root, "权限");
        LinearLayout perm = card(root);
        a11yChip = stateChip(IslandAccessibilityService.isConnected());
        addRow(perm, "无障碍服务", "绘制胶囊、识别前台应用（不读取屏幕内容）",
                a11yChip, new View.OnClickListener() { @Override public void onClick(View v) { openAccessibility(); } });
        nlsChip = stateChip(IslandNotificationListener.isConnected());
        addRow(perm, "通知使用权", "读取音乐会话与通知，音乐胶囊依赖它",
                nlsChip, new View.OnClickListener() { @Override public void onClick(View v) {
                    openIntent(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } });
        boolean dnd = false;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            dnd = nm != null && nm.isNotificationPolicyAccessGranted();
        } catch (Throwable ignored) {}
        addRow(perm, "勿扰模式控制", "快捷面板中的免打扰开关",
                stateChip(dnd), new View.OnClickListener() { @Override public void onClick(View v) {
                    openIntent(new Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS));
                } });

        // ---------- 外观 ----------
        header(root, "外观");
        LinearLayout look = card(root);
        preview = new IslandPreview(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(132));
        plp.setMargins(dp(8), dp(8), dp(8), dp(6));
        preview.setLayoutParams(plp);
        look.addView(preview);

        chips = new TextView[5];
        String[] names = {"深色", "浅色", "毛玻璃", "跟随封面", "液态玻璃"};
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setOrientation(LinearLayout.HORIZONTAL);
        chipRow.setPadding(dp(12), dp(2), dp(12), dp(8));
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView chip = text(names[i], 12f, LABEL, false);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(0, dp(10), 0, dp(10));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            clp.setMargins(dp(4), 0, dp(4), 0);
            chip.setLayoutParams(clp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    st.putTheme(idx);
                    styleChips();
                    if (preview != null) preview.refresh();
                    IslandController.get().notifyChanged();
                    toast("外观：" + names[idx]);
                }
            });
            chips[i] = chip;
            chipRow.addView(chip);
        }
        look.addView(chipRow);
        styleChips();

        // 主色调
        TextView accentLabel = text("主色调", 14f, LABEL, false);
        accentLabel.setPadding(dp(16), dp(8), dp(16), dp(6));
        look.addView(accentLabel);
        LinearLayout accentRow = new LinearLayout(this);
        accentRow.setOrientation(LinearLayout.HORIZONTAL);
        accentRow.setPadding(dp(12), 0, dp(12), dp(12));
        accentChips = new TextView[ACCENTS.length];
        for (int i = 0; i < ACCENTS.length; i++) {
            final int color = ACCENTS[i];
            TextView c = text(ACCENT_NAMES[i], 12f, Color.WHITE, true);
            c.setGravity(Gravity.CENTER);
            c.setPadding(0, dp(9), 0, dp(9));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            c.setLayoutParams(lp);
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    st.putAccent(color);
                    styleAccentChips();
                    if (preview != null) preview.refresh();
                    IslandController.get().notifyChanged();
                }
            });
            accentChips[i] = c;
            accentRow.addView(c);
        }
        look.addView(accentRow);
        styleAccentChips();

        addRow(look, "空闲封面", "空闲胶囊与快捷面板用插画铺底",
                iosSwitch("idle_cover", true), null);
        addRow(look, "空闲显示时钟", "常驻胶囊上显示当前时间",
                iosSwitch("clock", true), null);
        addRow(look, "时钟显示日期", "时间后追加月/日与星期",
                iosSwitch("clock_date", false), null);

        // 位置与尺寸：范围放宽且支持负值
        addSliderRow(look, "垂直位置", "offset_y", -150, 200, " dp");
        addSliderRow(look, "水平位置", "offset_x", -240, 240, " dp");
        addSliderRow(look, "胶囊宽度", "width_scale", 40, 300, "%");
        addSliderRow(look, "背景不透明度", "bg_alpha", 35, 100, "%");
        addSliderRow(look, "圆角大小", "radius_scale", 40, 160, "%");
        addSliderRow(look, "文字大小", "font_scale", 85, 125, "%");

        // ---------- 手势与唤出 ----------
        header(root, "手势与唤出");
        LinearLayout gesture = card(root);
        final String[] clickOpts = {"默认（展开当前卡片/快捷面板）", "总是打开快捷面板", "锁屏", "无动作"};
        final String[] doubleOpts = {"锁屏", "快捷面板", "无动作"};
        final String[] longOpts = {"默认（展开当前卡片/快捷面板）", "快捷面板", "锁屏", "无动作"};
        addRow(gesture, "单击胶囊", "当前：" + clickOpts[Math.min(Math.max(st.gestureClick(), 0), 3)],
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        int n = (st.gestureClick() + 1) % clickOpts.length;
                        st.putGesture("gesture_click", n);
                        recreate();
                    }
                });
        addRow(gesture, "双击胶囊", "当前：" + doubleOpts[Math.min(Math.max(st.gestureDouble(), 0), 2)],
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        int n = (st.gestureDouble() + 1) % doubleOpts.length;
                        st.putGesture("gesture_double", n);
                        recreate();
                    }
                });
        addRow(gesture, "长按胶囊", "当前：" + longOpts[Math.min(Math.max(st.gestureLong(), 0), 3)],
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        int n = (st.gestureLong() + 1) % longOpts.length;
                        st.putGesture("gesture_long", n);
                        recreate();
                    }
                });
        note(gesture, "锁屏需要 Android 9 及以上，并依赖无障碍服务。常驻胶囊上向下滑动仍会展开系统通知栏。");

        // ---------- 应用显示范围 ----------
        header(root, "显示范围 · 应用过滤");
        LinearLayout appCard = card(root);
        final String[] filterNames = {"关闭（所有应用都显示）", "仅白名单应用显示", "黑名单应用不显示"};
        final int fmode = st.appFilterMode();
        addRow(appCard, "过滤模式", "当前：" + filterNames[Math.min(Math.max(fmode, 0), 2)]
                        + (fmode == 1 ? " / 仅显示勾选应用" : fmode == 2 ? " / 隐藏勾选应用" : ""),
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        st.setAppFilterMode((st.appFilterMode() + 1) % 3);
                        IslandAccessibilityService.refreshVisibility();
                        IslandController.get().notifyChanged();
                        recreate();
                    }
                });
        if (fmode != SettingsStore.FILTER_OFF) {
            addRow(appCard, "清空当前列表", "移除这个模式下已勾选的全部应用",
                    chevron(), new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            st.clearFilterSet();
                            IslandAccessibilityService.refreshVisibility();
                            IslandController.get().notifyChanged();
                            recreate();
                        }
                    });
            note(appCard, fmode == SettingsStore.FILTER_WHITELIST
                    ? "白名单模式：只有下面勾选的应用里才显示胶囊，其余应用全部隐藏。"
                    : "黑名单模式：下面勾选的应用里不显示胶囊，其余应用正常显示。");
            List<String[]> apps = loadApps();
            for (final String[] app : apps) {
                final String pkg = app[0];
                boolean checked = st.inFilterSet(pkg);
                View sw = switchWith(checked, new IslandSwitch.OnChange() {
                    @Override public void onChanged(boolean v) {
                        st.setFilterPkg(pkg, v);
                        IslandAccessibilityService.refreshVisibility();
                        IslandController.get().notifyChanged();
                    }
                });
                addRow(appCard, app[1], pkg, sw, null);
            }
            note(appCard, "共 " + apps.size() + " 个可启动应用。修改后立即生效，无需重启无障碍服务。");
        } else {
            note(appCard, "选择「仅白名单应用显示」或「黑名单应用不显示」后，这里会列出可启动的应用供勾选。");
        }

        // ---------- 通知过滤 · 免打扰 ----------
        header(root, "通知过滤 · 免打扰");
        LinearLayout notifCard = card(root);
        addRow(notifCard, "免打扰时段", "时段内普通通知不再弹出胶囊提醒",
                iosSwitch("dnd_enabled", false), null);
        addRow(notifCard, "开始时间", "每天从这个时间起静默",
                valueText(fmtMin(st.dndStartMin())), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickTime(true); }
                });
        addRow(notifCard, "结束时间", "到这个时间恢复正常提醒",
                valueText(fmtMin(st.dndEndMin())), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickTime(false); }
                });
        List<String[]> seen = st.notifAppList();
        if (seen.isEmpty()) {
            note(notifCard, "还没有记录到弹出过通知的应用。收到通知后，这里会列出应用供你单独关闭。");
        } else {
            TextView t = text("通知应用（关闭后不上岛）", 14f, LABEL, false);
            t.setPadding(dp(16), dp(10), dp(16), dp(4));
            notifCard.addView(t);
            for (final String[] app : seen) {
                final String pkg = app[0];
                View sw = switchWith(st.notifAllowed(pkg), new IslandSwitch.OnChange() {
                    @Override public void onChanged(boolean allowed) {
                        st.setNotifAllowed(pkg, allowed);
                    }
                });
                addRow(notifCard, app[1], pkg, sw, null);
            }
        }

        // ---------- 音乐 ----------
        header(root, "音乐");
        LinearLayout musicCard = card(root);
        LinearLayout mediaRow = addRow(musicCard, "当前播放", "点击可刷新媒体会话", null,
                new View.OnClickListener() { @Override public void onClick(View v) {
                    MediaBridge.scan();
                    updateStatus();
                    toast("已刷新媒体会话");
                } });
        mediaLine = text("未检测到播放器", 12f, SECONDARY, false);
        mediaLine.setPadding(0, dp(3), 0, 0);
        ((LinearLayout) mediaRow.getChildAt(0)).addView(mediaLine);

        addRow(musicCard, "音乐胶囊", "封面、歌词、进度与播放控制",
                iosSwitch("music", true), null);
        addRow(musicCard, "歌词", "封面右侧滚动显示，上下句模糊",
                iosSwitch("lyrics", true), null);
        addRow(musicCard, "在线歌词", "LRCLIB 匹配 + 本地缓存，关闭后只用缓存",
                iosSwitch("online_lyrics", true), null);
        addRow(musicCard, "模拟播放（带封面与歌词）", "无需播放器，立即查看完整音乐胶囊",
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoMusic();
                    toast("已推入演示音乐");
                } });
        addRow(musicCard, "停止演示 / 关闭音乐胶囊", "退出演示或隐藏当前音乐",
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) {
                    IslandActions.stopDemo();
                    toast("已关闭音乐胶囊");
                } });

        // ---------- 功能 ----------
        header(root, "功能");
        LinearLayout feat = card(root);
        addRow(feat, "充电动画", "插电自动弹开，没音乐时常驻显示电量", iosSwitch("charging", true), null);
        addRow(feat, "计时器", "快捷面板内置倒计时", iosSwitch("timer", true), null);
        addRow(feat, "通知提醒", "通知以胶囊形式弹出，显示真实应用图标", iosSwitch("notif", true), null);
        addRow(feat, "耳机连接提示", "插入耳机时轻提示", iosSwitch("headset", true), null);
        addRow(feat, "铃声与音量提示", "静音/振动/音量变化", iosSwitch("volume", true), null);
        addRow(feat, "常驻显示", "空闲也留一枚小胶囊，点一下展开快捷面板", iosSwitch("always_on", true), null);
        addRow(feat, "触感反馈", "点击与展开时轻微震动", iosSwitch("haptics", true), null);

        // ---------- 试一试 ----------
        header(root, "试一试");
        LinearLayout demo = card(root);
        addRow(demo, "音乐卡片（封面 + 歌词 + 进度）", "模拟一首歌，可拖动进度条",
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoMusic();
                } });
        addRow(demo, "充电动画", "电量环 + 快充识别", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoCharging();
                } });
        addRow(demo, "推送一条通知", "应用图标 + 标题 + 正文 + 按钮", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoNotif();
                } });
        addRow(demo, "启动 10 秒计时器", "可暂停、加时、取消", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.demoTimer();
                } });
        addRow(demo, "开关手电筒", null, chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    if (!ensureService()) return;
                    IslandActions.setTorch(!IslandController.get().torchOn);
                } });

        header(root, "诊断与反馈");
        LinearLayout diagCard = card(root);
        addRow(diagCard, "导出诊断日志", "设备信息 + 运行日志 + 上次异常；可复制或分享给我排查问题", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { showDiag(); } });
        addRow(diagCard, "清空日志与异常记录", "只清空本机记录，不影响任何设置", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) {
                    Diag.clear();
                    IslandApp.clear(MainActivity.this);
                    Diag.log("diag", "logs cleared by user");
                    toast("已清空日志");
                    recreate();
                } });

        header(root, "使用");
        LinearLayout helpCard = card(root);
        TextView help = text("单击药丸：按「手势与唤出」里的配置执行（默认展开当前卡片/快捷面板）\n"
                + "双击药丸：默认锁屏，可在设置里改为快捷面板或无动作\n"
                + "长按药丸：默认打开快捷面板（手电筒 / 勿扰 / 锁屏 / 计时）\n"
                + "音乐卡：拖动进度条可跳转，点击左右键切歌，点左上角箭头收起",
                13f, SECONDARY, false);
        help.setPadding(dp(16), dp(14), dp(16), dp(14));
        help.setLineSpacing(dp(4), 1f);
        helpCard.addView(help);
        addRow(helpCard, "开源许可", "MIT License · 基于 SmartIsland 改造，保留原作者版权声明", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { showLicense(); } });

        String crash = IslandApp.last(this);
        if (!TextUtils.isEmpty(crash)) {
            header(root, "上次异常");
            LinearLayout crashCard = card(root);
            TextView tv = text(crash.length() > 700 ? crash.substring(0, 700) + "…" : crash,
                    10.5f, 0xFF8A4B00, false);
            tv.setPadding(dp(16), dp(12), dp(16), dp(8));
            tv.setTextIsSelectable(true);
            crashCard.addView(tv);
            addRow(crashCard, "清除记录", null, chevron(), new View.OnClickListener() {
                @Override public void onClick(View v) { IslandApp.clear(MainActivity.this); recreate(); }
            });
        }

        TextView foot = text("基于 MIT 协议的开源项目改造 · 独立签名与自有素材\n"
                + "Android " + profile.sdkLevel + " · " + profile.screenWdp + "×" + profile.screenHdp
                + "dp · " + profile.densityDpi + "dpi\n"
                + "歌词来自 LRCLIB / 网易云公开接口，仅发送歌名与歌手，不做任何数据上报",
                11f, 0xFFA0A0A4, false);
        foot.setPadding(dp(20), dp(22), dp(20), 0);
        foot.setLineSpacing(dp(3), 1f);
        root.addView(foot);

        setContentView(sv);
        updateStatus();
    }

    /** 诊断日志：直接展示报告，并可复制或调起系统分享（文本形式，不读写存储） */
    private void showDiag() {
        Diag.log("ui", "diagnostic report generated");
        final String report = Diag.report(this);
        new AlertDialog.Builder(this)
                .setTitle("诊断日志")
                .setMessage(report)
                .setPositiveButton("分享", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        try {
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType("text/plain");
                            i.putExtra(Intent.EXTRA_SUBJECT, "顶栏胶囊诊断日志");
                            i.putExtra(Intent.EXTRA_TEXT, report);
                            startActivity(Intent.createChooser(i, "分享诊断日志"));
                        } catch (Throwable t) {
                            toast("无法调起分享，请改用复制");
                        }
                    }
                })
                .setNeutralButton("复制", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        toast(Diag.copy(MainActivity.this, report) ? "已复制到剪贴板" : "复制失败");
                    }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    /** 开源许可说明：按 MIT 协议要求随应用附带版权与许可声明 */
    private static final String LICENSE_TEXT =
            "MIT License\n\n"
            + "Copyright (c) 2025 SmartIsland contributors\n"
            + "Copyright (c) 2027 szy (modifications)\n\n"
            + "Permission is hereby granted, free of charge, to any person obtaining a copy "
            + "of this software and associated documentation files (the \"Software\"), to deal "
            + "in the Software without restriction, including without limitation the rights "
            + "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell "
            + "copies of the Software, and to permit persons to whom the Software is "
            + "furnished to do so, subject to the following conditions://n//n"
            + "The above copyright notice and this permission notice shall be included in all "
            + "copies or substantial portions of the Software.\n\n"
            + "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR "
            + "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, "
            + "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE "
            + "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER "
            + "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, "
            + "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE "
            + "SOFTWARE.\n\n"
            + "————\n"
            + "顶栏胶囊（TopCapsule）是基于开源项目 SmartIsland（MIT）的改造版：\n"
            + "已移除 Shizuku 提权、无障碍自动回写守护与机型硬编码，精简权限，\n"
            + "更换包名、应用名、图标、插画与演示文案，不含任何第三方商业字体，\n"
            + "并以独立密钥签名发布。\n"
            + "歌词通过 LRCLIB / 网易云公开接口按歌名与歌手实时检索，本应用不存储、不分发歌词文本。";

    private void showLicense() {
        new AlertDialog.Builder(this)
                .setTitle("开源许可")
                .setMessage(LICENSE_TEXT)
                .setPositiveButton("知道了", null)
                .show();
    }

    private void styleChips() {
        if (chips == null) return;
        int sel = st.theme();
        for (int i = 0; i < chips.length; i++) {
            TextView c = chips[i];
            GradientDrawable d = new GradientDrawable();
            d.setCornerRadius(dp(10));
            if (i == sel) {
                d.setColor(BLUE);
                c.setTextColor(Color.WHITE);
                c.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
            } else {
                d.setColor(FIELD);
                d.setStroke(Math.max(1, dp(0.8f)), SEPARATOR);
                c.setTextColor(0xFF3C3C43);
                c.setTypeface(Typeface.DEFAULT, Typeface.NORMAL);
            }
            c.setBackground(d);
        }
    }

    private void styleAccentChips() {
        if (accentChips == null) return;
        int sel = st.accentColor();
        for (int i = 0; i < accentChips.length; i++) {
            TextView c = accentChips[i];
            GradientDrawable d = new GradientDrawable();
            d.setColor(ACCENTS[i]);
            d.setCornerRadius(dp(10));
            if (ACCENTS[i] == sel) {
                d.setStroke(Math.max(2, dp(1.5f)), 0xFF111114);
            } else {
                d.setStroke(Math.max(1, dp(0.5f)), 0x22FFFFFF);
            }
            c.setBackground(d);
        }
    }

    private TextView stateChip(boolean ok) {
        TextView tv = text(ok ? "已开启" : "去开启", 12.5f, ok ? GREEN : BLUE, false);
        tv.setPadding(dp(6), dp(2), dp(2), dp(2));
        return tv;
    }

    private void setChip(TextView tv, boolean ok, String on, String off) {
        if (tv == null) return;
        tv.setText(ok ? on : off);
        tv.setTextColor(ok ? GREEN : BLUE);
    }

    private boolean ensureService() {
        if (!IslandAccessibilityService.isConnected()) {
            toast("请先在「权限」中开启无障碍服务");
            return false;
        }
        return true;
    }

    // ================= 工具 =================

    private List<String[]> loadApps() {
        Map<String, String> map = new LinkedHashMap<>();
        try {
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> ris = getPackageManager().queryIntentActivities(main, 0);
            for (ResolveInfo ri : ris) {
                if (ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (SettingsStore.SELF_PKG.equals(pkg)) continue;
                CharSequence lbl = ri.loadLabel(getPackageManager());
                map.put(pkg, lbl == null ? pkg : lbl.toString());
            }
        } catch (Throwable ignored) {}
        List<String[]> list = new ArrayList<>();
        for (Map.Entry<String, String> e : map.entrySet()) list.add(new String[]{e.getKey(), e.getValue()});
        Collections.sort(list, new Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) {
                return a[1].compareToIgnoreCase(b[1]);
            }
        });
        return list;
    }

    private String fmtMin(int m) {
        return String.format(Locale.getDefault(), "%02d:%02d", (m / 60) % 24, m % 60);
    }

    private void pickTime(final boolean start) {
        int cur = start ? st.dndStartMin() : st.dndEndMin();
        TimePickerDialog dlg = new TimePickerDialog(this,
                new TimePickerDialog.OnTimeSetListener() {
                    @Override public void onTimeSet(TimePicker view, int hourOfDay, int minute) {
                        int v = hourOfDay * 60 + minute;
                        if (start) st.setDnd(v, st.dndEndMin());
                        else st.setDnd(st.dndStartMin(), v);
                        recreate();
                    }
                }, cur / 60, cur % 60, true);
        dlg.show();
    }

    @Override protected void onResume() {
        super.onResume();
        updateStatus();
    }

    private void updateStatus() {
        if (statusLine == null) return;
        boolean a11y = IslandAccessibilityService.isConnected();
        boolean nls = IslandNotificationListener.isConnected();
        statusLine.setText(a11y
                ? (nls ? "运行中 · 音乐与通知已接入" : "运行中 · 还需开启通知使用权")
                : "未运行 · 请开启无障碍服务");

        setChip(a11yChip, a11y, "已开启", "去开启");
        setChip(nlsChip, nls, "已开启", "去开启");

        if (heroCover != null) {
            Bitmap art = IslandController.get().albumArt;
            if (art != null) {
                heroCover.setImageBitmap(art);
                heroCover.setVisibility(View.VISIBLE);
            } else {
                heroCover.setVisibility(View.GONE);
            }
        }

        if (mediaLine != null) {
            IslandController c = IslandController.get();
            if (c.trackTitle != null) {
                String s = c.trackTitle + (c.trackArtist == null ? "" : " — " + c.trackArtist);
                mediaLine.setText(s);
                mediaLine.setTextColor(0xFF3C3C43);
            } else if (c.demoMode) {
                mediaLine.setText("演示模式播放中");
                mediaLine.setTextColor(0xFF3C3C43);
            } else {
                mediaLine.setText(nls ? "未检测到播放器，可点此重试" : "需开启通知使用权");
                mediaLine.setTextColor(SECONDARY);
            }
        }
    }

    private void openAccessibility() {
        try {
            openIntent(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Throwable t) {
            try { openIntent(new Intent("android.settings.ACCESSIBILITY_SETTINGS")); }
            catch (Throwable t2) { toast("请手动进入 设置 → 无障碍"); }
        }
    }

    private void openIntent(Intent i) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); } catch (Throwable t) { toast("无法打开该设置页"); }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
