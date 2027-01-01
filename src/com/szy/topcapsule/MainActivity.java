package com.szy.topcapsule;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.app.TimePickerDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Build;
import android.os.Bundle;
import android.os.PowerManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.ListView;
import android.widget.ArrayAdapter;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.TimePicker;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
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

    private static int CANVAS = 0xFFF2F2F7;
    private static int CARD = 0xFFFFFFFF;
    private static int LABEL = 0xFF111114;
    private static int SECONDARY = 0xFF8A8A8E;
    private static int SEPARATOR = 0xFFE6E6EA;
    private static final int BLUE = 0xFF007AFF;
    private static final int GREEN = 0xFF34C759;
    private static int FIELD = 0xFFF4F4F7;
    private static int MEDIATXT = 0xFF3C3C43;

    private static final int[] ACCENTS = {
            0xFF0A84FF, 0xFF30D158, 0xFFFF9F0A, 0xFFFF375F, 0xFFBF5AF2, 0xFF64D2FF
    };
    private static final String[] ACCENT_NAMES = {"蓝", "绿", "橙", "粉", "紫", "青"};
    private static final String[] THEME_NAMES = {"深色", "浅色", "毛玻璃", "跟随封面", "液态玻璃", "纯黑"};
    private static final String[] PANEL_BG_NAMES = {"跟随主题", "纯色", "透明（无背景）"};
    private static final int[] PANEL_BG_COLORS = {
            0xFF000000, 0xFF17171C, 0xFF2A3442, 0xFF221A33,
            0xFFFBFBFE, 0xFFF5F0E6, 0xFFEDEDF0, 0xFF0A84FF
    };
    private static final String[] PANEL_BG_COLOR_NAMES = {
            "纯黑", "深空灰", "石板蓝", "午夜紫", "纯白", "米白", "浅灰", "主题蓝"
    };
    private static final String KEY_GUIDE_SKIP_SIG = "guide_skip_sig";
    private FrameLayout guideOverlay;
    private TextView[] guideChips;
    private boolean guideAutoAdvance = false;
    private int guideLastSig = -1;
    private static final int REQ_EXPORT = 2001, REQ_IMPORT = 2002;
    private static final int REQ_NOTIF_PERM = 3001, REQ_BATTERY_OPT = 3002, REQ_BT_PERM = 3003;

    private final DeviceProfile profile = new DeviceProfile(this);
    private TextView statusLine;
    private TextView mediaLine;
    private TextView a11yChip;
    private TextView nlsChip;
    private RoundedImageView heroCover;
    private IslandPreview preview;
    private TextView[] chips;
    private TextView[] accentChips;
    private TextView writeChip;
    private TextView btChip;
    private TextView fgsChip;
    private TextView batteryChip;
    private SettingsStore st;
    private String pendingExportJson;
    private ScrollView scrollView;
    /** 当前子页面（main 为主页，其余为分类设置页） */
    private static String page = "main";
    private static String savedPage = "main";
    private static int savedScrollY = 0;
    private final LinkedHashMap<String, Integer> sectionStarts = new LinkedHashMap<>();
    private TextView permSummary;

    @Override public void recreate() {
        if (scrollView != null) savedScrollY = scrollView.getScrollY();
        savedPage = page;
        super.recreate();
    }

    @Override public void onBackPressed() {
        if (!"main".equals(page)) navigate("main");
        else super.onBackPressed();
    }

    private void navigate(String key) {
        page = key;
        savedScrollY = 0;
        savedPage = key;
        recreate();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        st = new SettingsStore(this);
        applyPalette();
        try {
            build();
            checkGuide();
            // 页面跳转（recreate）后内容淡入，消除硬切闪变
            View nav = findViewById(android.R.id.content);
            if (nav != null) {
                nav.setAlpha(0f);
                nav.animate().alpha(1f).setDuration(150).start();
            }
        } catch (Throwable t) {
            IslandApp.save(this, t);
            TextView tv = new TextView(this);
            tv.setText(Loc.t(this, "初始化失败：") + "\n" + android.util.Log.getStackTraceString(t));
            tv.setTextSize(12);
            tv.setPadding(dp(20), dp(40), dp(20), dp(20));
            setContentView(tv);
        }
    }

    // ================= 基础 =================

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    /** 设置页调色板：跟随胶囊生效主题（夜间/系统深色/OLED），可关闭跟随 */
    private void applyPalette() {
        int t = st.applyAutoDark(st.theme());
        boolean follow = st.getBoolean("app_follow_theme", true);
        if (follow && t != SettingsStore.THEME_LIGHT) {
            boolean oled = t == SettingsStore.THEME_OLED;
            CANVAS = oled ? 0xFF000000 : 0xFF0E0F13;
            CARD = oled ? 0xFF0A0A0C : 0xFF17181D;
            LABEL = 0xFFF2F3F7;
            SECONDARY = 0xFF9A9AA2;
            SEPARATOR = oled ? 0xFF1A1B20 : 0xFF2A2B31;
            FIELD = oled ? 0xFF111216 : 0xFF1F2026;
            MEDIATXT = 0xFFE8E9EE;
        } else {
            CANVAS = 0xFFF2F2F7;
            CARD = 0xFFFFFFFF;
            LABEL = 0xFF111114;
            SECONDARY = 0xFF8A8A8E;
            SEPARATOR = 0xFFE6E6EA;
            FIELD = 0xFFF4F4F7;
            MEDIATXT = 0xFF3C3C43;
        }
    }

    private GradientDrawable round(int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radiusDp));
        return d;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(Loc.t(this, s));
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return tv;
    }

    private TextView header(LinearLayout parent, String title) {
        TextView tv = text(title, 12.5f, SECONDARY, false);
        tv.setPadding(dp(30), dp(20), dp(20), dp(7));
        parent.addView(tv);
        return tv;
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
        return "lyrics_font_scale".equals(key) || "width_scale".equals(key)
                || "expanded_width_scale".equals(key) || "bg_alpha".equals(key)
                || "radius_scale".equals(key) || "font_scale".equals(key)
                || "height_scale".equals(key)
                || "lg_intensity".equals(key) || "lg_speed".equals(key);
    }

    private float sliderValue(SettingsStore st, String key) {
        if ("width_scale".equals(key)) return st.widthScale() * 100f;
        if ("expanded_width_scale".equals(key)) return st.expandedWidthScale() * 100f;
        if ("bg_alpha".equals(key)) return st.bgAlpha() * 100f;
        if ("radius_scale".equals(key)) return st.radiusScale() * 100f;
        if ("font_scale".equals(key)) return st.fontScale() * 100f;
        if ("height_scale".equals(key)) return st.heightScale() * 100f;
        if ("lyrics_font_scale".equals(key)) return st.lyricsFontScale() * 100f;
        if ("lg_intensity".equals(key)) return st.lgIntensity() * 100f;
        if ("lg_speed".equals(key)) return st.lgSpeed() * 100f;
        if ("offset_y".equals(key)) return st.offsetY();
        return st.offsetX();
    }

    /** 细粒度字号滑块：0.5sp 步进，绝对值显示（如 14.5sp），存 sp 浮点 */
    private void addSpSliderRow(LinearLayout card, String title, final String key,
                                final float defSp, final float min, final float max) {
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

        MiuiSlider sb = new MiuiSlider(this);
        sb.setRange(min, max);
        sb.setStep(0.5f);
        sb.setColors(BLUE, isDark() ? 0x33FFFFFF : 0x1F000000, BLUE, 0xFFFFFFFF);

        float cur = st.getFloat(key, defSp);
        if (cur <= 0f) cur = defSp;
        cur = Math.max(min, Math.min(max, cur));
        sb.setValue(cur);
        val.setText(fmtSp(cur));

        sb.setOnChange(new MiuiSlider.OnChange() {
            @Override public void onChanged(float v) {
                val.setText(fmtSp(v));
                st.put(key, v);
                IslandController.get().notifyChanged();
            }
        });
        wrap.addView(sb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        card.addView(wrap);
    }

    private String fmtSp(float v) {
        return (Math.round(v * 2f) % 2 == 0
                ? String.valueOf(Math.round(v))
                : String.valueOf(v)) + "sp";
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

        MiuiSlider sb = new MiuiSlider(this);
        sb.setRange(min, max);
        sb.setUnit(unit);
        sb.setColors(BLUE, isDark() ? 0x33FFFFFF : 0x1F000000, BLUE, 0xFFFFFFFF);

        float cur = Math.max(min, Math.min(max, sliderValue(st, key)));
        sb.setValue(cur);
        val.setText(Math.round(cur) + unit);

        sb.setOnChange(new MiuiSlider.OnChange() {
            @Override public void onChanged(float v) {
                val.setText(Math.round(v) + unit);
                if (isPercentKey(key)) st.put(key, v / 100f);
                else st.put(key, v);
                if (preview != null) preview.refresh();
                IslandController.get().notifyChanged();
                IslandAccessibilityService.refreshPosition();
            }
        });
        wrap.addView(sb, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(44)));
        card.addView(wrap);
    }

    private boolean isDark() {
        return st.getBoolean("app_follow_theme", true)
                && st.applyAutoDark(st.theme()) != SettingsStore.THEME_LIGHT;
    }

    private View iosSwitch(final String key, boolean def) {
        final IslandSwitch sw = new IslandSwitch(this);
        sw.setChecked(st.getBoolean(key, def));
        sw.setOnChange(new IslandSwitch.OnChange() {
            @Override public void onChanged(boolean v) {
                sw.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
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
        sectionStarts.clear();
        ScrollView sv = new ScrollView(this);
        scrollView = sv;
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
        begin("perm", root);
        header(root, "权限");
        LinearLayout perm = card(root);
        boolean guideAll = IslandAccessibilityService.isConnected()
                && IslandNotificationListener.isConnected() && canPostNotifications();
        addRow(perm, "一键权限引导", "按顺序带您开启三项必需权限",
                stateChip(guideAll), new View.OnClickListener() {
                    @Override public void onClick(View v) { showGuide(); }
                });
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
        boolean canWrite = false;
        try { canWrite = Settings.System.canWrite(this); } catch (Throwable ignored) {}
        writeChip = stateChip(canWrite);
        boolean btPerm = Build.VERSION.SDK_INT < 31
                || checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
        btChip = stateChip(btPerm);
        addRow(perm, "蓝牙设备电量", "胶囊旁小球展示已连接耳机 / 手写笔的电量",
                btChip, new View.OnClickListener() { @Override public void onClick(View v) {
                    if (Build.VERSION.SDK_INT < 31) {
                        toast("当前系统无需授权即可读取");
                        return;
                    }
                    requestPermissions(new String[]{"android.permission.BLUETOOTH_CONNECT"}, REQ_BT_PERM);
                }});
        addRow(perm, "隐私指示灯", "麦克风 / 相机被使用时在胶囊旁显示圆点，点击查看应用",
                iosSwitch("privacy_dots", true), null);
        addRow(perm, "修改系统设置", "快捷面板亮度调节需要它（不会改动其他系统设置）",
                writeChip, new View.OnClickListener() { @Override public void onClick(View v) {
                    try {
                        openIntent(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (Throwable t) { openIntent(new Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS)); }
                } });

        // ---------- 外观 ----------
        boolean canPost = Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        fgsChip = stateChip(canPost);
        addRow(perm, "后台保活通知", "低优先级常驻通知 + START_STICKY，减少被任务清理",
                fgsChip, new View.OnClickListener() { @Override public void onClick(View v) {
                    if (Build.VERSION.SDK_INT >= 33) {
                        requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF_PERM);
                    } else {
                        IslandKeepAliveService.start(MainActivity.this);
                        toast("已开启后台保活通知");
                        updateStatus();
                    }
                }});
        PowerManager pm0 = (PowerManager) getSystemService(POWER_SERVICE);
        boolean ignoreBat = pm0 != null && pm0.isIgnoringBatteryOptimizations(getPackageName());
        batteryChip = stateChip(ignoreBat);
        addRow(perm, "开机自启", "开机后拉起前台保活；仍需手动开启无障碍服务",
                switchWith(st.bootAutostart(), new IslandSwitch.OnChange() {
                    @Override public void onChanged(boolean v) {
                        try {
                            getPackageManager().setComponentEnabledSetting(
                                    new ComponentName(MainActivity.this, IslandKeepAliveService.Boot.class),
                                    v ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                                            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                                    PackageManager.DONT_KILL_APP);
                            st.setBootAutostart(v);
                            toast(v ? "已开启开机自启" : "已关闭开机自启");
                        } catch (Throwable t) { toast("操作失败"); }
                    }
                }), null);
        addRow(perm, "电池优化白名单", "避免锁屏或省电策略冻结胶囊服务",
                batteryChip, new View.OnClickListener() { @Override public void onClick(View v) {
                    try {
                        Intent i = ignoreBatteryOptimizations()
                                ? new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                : new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS);
                        if (ignoreBatteryOptimizations()) {
                            i.setData(Uri.parse("package:" + getPackageName()));
                        }
                        startActivityForResult(i, REQ_BATTERY_OPT);
                    } catch (Throwable t) { toast("无法打开该设置页"); }
                }});

        begin("look", root);
        header(root, "外观");
        LinearLayout look = card(root);
        preview = new IslandPreview(this);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(132));
        plp.setMargins(dp(8), dp(8), dp(8), dp(6));
        preview.setLayoutParams(plp);
        look.addView(preview);

        chips = new TextView[THEME_NAMES.length];
        String[] names = THEME_NAMES;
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
                    toast(Loc.fmt(MainActivity.this, "外观：%s", Loc.t(MainActivity.this, names[idx])));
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
        addRow(look, "日期格式", "时间后追加月/日与星期",
                valueText(dateFormatNames()[st.dateFormat()]), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickDateFormat(); }
                });
        addRow(look, "时钟显示秒", "时间中显示秒数（每秒刷新）",
                iosSwitch("clock_seconds", false), null);
        addRow(look, "12 小时制", "关闭时使用 24 小时制",
                iosSwitch("clock_12h", false), null);
        addSpSliderRow(look, "空闲时钟字号", "idle_clock_sp", 12.5f, 8f, 18f);
        // 空闲小组件轮播
        addRow(look, "空闲小组件：未读数", "轮播显示当前会弹胶囊的通知数量",
                iosSwitch("idle_show_unread", false), null);
        addRow(look, "空闲小组件：下一闹钟", "轮播显示下一个闹钟时间",
                iosSwitch("idle_show_alarm", false), null);
        addRow(look, "空闲小组件：电池", "轮播显示当前电量",
                iosSwitch("idle_show_battery", false), null);
        addRow(look, "空闲小组件：网速", "轮播显示本机上下行速率（每秒采样）",
                iosSwitch("idle_show_net", false), null);
        addRow(look, "空闲显隐时段", "只在设定时段显示空闲胶囊（支持跨零点）",
                iosSwitch("idle_window", false), null);
        addRow(look, "时段开始", "从这个时间起显示",
                valueText(fmtMin(st.idleStartMin())), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickTime("idle", true); }
                });
        addRow(look, "时段结束", "到这个时间隐藏空闲胶囊",
                valueText(fmtMin(st.idleEndMin())), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickTime("idle", false); }
                });
        addRow(look, "展开背景", "仅影响展开后的卡片，收起态仍用主题胶囊底",
                valueText(panelBgName()), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickPanelBg(); }
                });
        if (st.panelBg() == SettingsStore.PANEL_BG_SOLID) {
            addRow(look, "纯色背景颜色", "选择展开卡片的纯色底色",
                    valueText(panelBgColorName()), new View.OnClickListener() {
                        @Override public void onClick(View v) { pickPanelBgColor(); }
                    });
        }
        // ---------- 黑夜模式 ----------
        addRow(look, "跟随系统深浅色", "系统切深色时自动用深色主题（手动 OLED 优先）",
                iosSwitch("theme_follow_system", false), null);
        addRow(look, "设置页跟随主题", "设置页本身也跟随深色 / OLED 调色板",
                iosSwitch("app_follow_theme", true), null);
        addRow(look, "夜间定时深色", "设定时段内自动切换深色主题",
                iosSwitch("night_mode", false), null);
        addRow(look, "夜间开始", "每天从这个时间起切深色",
                valueText(fmtMin(st.nightStartMin())), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickTime("night", true); }
                });
        addRow(look, "夜间结束", "到这个时间恢复所选主题",
                valueText(fmtMin(st.nightEndMin())), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickTime("night", false); }
                });
        addRow(look, "允许拖动胶囊", "关闭后胶囊位置固定，只能在设置中调整",
                iosSwitch("drag_move", true), null);

        // 位置与尺寸：范围放宽且支持负值（也可直接在屏幕上拖动空闲胶囊）
        addSliderRow(look, "胶囊高度", "height_scale", 60, 160, "%");
        addSliderRow(look, "垂直位置", "offset_y", -250, 400, " dp");
        addSliderRow(look, "水平位置", "offset_x", -400, 400, " dp");
        addSliderRow(look, "收起宽度（单行）", "width_scale", 40, 300, "%");
        addRow(look, "展开宽度 = 收起宽度", "开启后展开卡片与单行胶囊同宽",
                switchWith(st.expandedWidthSame(), new IslandSwitch.OnChange() {
                    @Override public void onChanged(boolean v) {
                        st.put("expanded_width_same", v);
                        IslandController.get().notifyChanged();
                        recreate();
                    }
                }), null);
        if (!st.expandedWidthSame()) {
            addSliderRow(look, "展开宽度", "expanded_width_scale", 40, 200, "%");
        }
        addSliderRow(look, "背景不透明度", "bg_alpha", 35, 100, "%");
        addSliderRow(look, "圆角大小", "radius_scale", 40, 160, "%");
        addSliderRow(look, "文字大小", "font_scale", 85, 125, "%");
        addSliderRow(look, "液态玻璃流光强度", "lg_intensity", 0, 150, "%");
        addSliderRow(look, "液态玻璃流光速度", "lg_speed", 20, 300, "%");
        note(look, "胶囊高度会等比缩放收起态的文字、图标与宽度；开启拖动时上下拖动可调整位置，横向滑动用于隐藏/唤出（卷轴式对称展开，重心固定）。液态玻璃两项仅对该主题生效。");

        // ---------- 分应用外观 ----------
        header(root, "分应用外观");
        LinearLayout lookApp = card(root);
        addRow(lookApp, "分应用外观",
                st.appLookCount() > 0 ? Loc.fmt(this, "已为 %d 个应用设置独立外观", st.appLookCount())
                        : Loc.t(this, "未设置任何应用"),
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) { pickAppForLook(); } });
        note(lookApp, "为单个应用覆盖主题与强调色；未设置时跟随全局");

        // ---------- 语言 ----------
        header(root, "语言");
        LinearLayout langCard = card(root);
        addRow(langCard, "应用语言", "应用内界面语言；英文仅影响应用内文字，系统界面语言由系统设置决定",
                valueText(languageName(st.language())), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickLanguage(); }
                });

        // ---------- 手势与唤出 ----------
        begin("gesture", root);
        header(root, "手势与唤出");
        LinearLayout gesture = card(root);
        final String[] clickOpts = {"默认（展开当前卡片/快捷面板）", "总是打开快捷面板", "锁屏", "无动作"};
        final String[] doubleOpts = {"锁屏", "快捷面板", "无动作"};
        final String[] longOpts = {"默认（展开当前卡片/快捷面板）", "快捷面板", "锁屏", "无动作"};
        addRow(gesture, "单击胶囊", Loc.fmt(this, "当前：%s", Loc.t(this, clickOpts[Math.min(Math.max(st.gestureClick(), 0), 3)])),
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        pickSingle("单击胶囊", clickOpts, Math.min(Math.max(st.gestureClick(), 0), 3),
                                new int[]{0, 1, 2, 3}, "gesture_click");
                    }
                });
        addRow(gesture, "双击胶囊", Loc.fmt(this, "当前：%s", Loc.t(this, doubleOpts[Math.min(Math.max(st.gestureDouble(), 0), 2)])),
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        pickSingle("双击胶囊", doubleOpts, Math.min(Math.max(st.gestureDouble(), 0), 2),
                                new int[]{0, 1, 2}, "gesture_double");
                    }
                });
        addRow(gesture, "长按胶囊", Loc.fmt(this, "当前：%s", Loc.t(this, longOpts[Math.min(Math.max(st.gestureLong(), 0), 3)])),
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        pickSingle("长按胶囊", longOpts, Math.min(Math.max(st.gestureLong(), 0), 3),
                                new int[]{0, 1, 2, 3}, "gesture_long");
                    }
                });
        final String[] upOpts = {"收起隐藏胶囊", "打开快捷面板", "打开当前应用", "锁屏", "无动作"};
        final String[] motionOpts = {"舒缓", "标准", "利落"};
        addRow(gesture, "动效风格", Loc.fmt(this, "当前：%s", Loc.t(this, motionOpts[st.motionStyle()])),
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        final String[] labels = new String[motionOpts.length];
                        for (int i = 0; i < labels.length; i++) labels[i] = Loc.t(MainActivity.this, motionOpts[i]);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(Loc.t(MainActivity.this, "动效风格"))
                                .setSingleChoiceItems(labels, st.motionStyle(),
                                        new DialogInterface.OnClickListener() {
                                            @Override public void onClick(DialogInterface d, int which) {
                                                st.setMotionStyle(which);
                                                d.dismiss();
                                                IslandController.get().notifyChanged();
                                                recreate();
                                            }
                                        })
                                .setNegativeButton(Loc.t(MainActivity.this, "取消"), null)
                                .show();
                    }
                });
        final String[] expUpOpts = {"收起为横向胶囊", "收起隐藏胶囊", "打开快捷面板",
                "打开当前应用", "锁屏", "无动作"};
        addRow(gesture, "展开态上滑", Loc.fmt(this, "当前：%s",
                Loc.t(this, expUpOpts[st.gestureExpandedSwipeUp()])),
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        final String[] labels = new String[expUpOpts.length];
                        for (int i = 0; i < labels.length; i++) labels[i] = Loc.t(MainActivity.this, expUpOpts[i]);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(Loc.t(MainActivity.this, "展开态上滑"))
                                .setSingleChoiceItems(labels, st.gestureExpandedSwipeUp(),
                                        new DialogInterface.OnClickListener() {
                                            @Override public void onClick(DialogInterface d, int which) {
                                                st.putGesture("gesture_expanded_swipe_up", which);
                                                d.dismiss();
                                                recreate();
                                            }
                                        })
                                .setNegativeButton(Loc.t(MainActivity.this, "取消"), null)
                                .show();
                    }
                });
        addRow(gesture, "上滑胶囊", Loc.fmt(this, "当前：%s", Loc.t(this, upOpts[st.gestureSwipeUp()])),
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        final String[] labels = new String[upOpts.length];
                        for (int i = 0; i < labels.length; i++) labels[i] = Loc.t(MainActivity.this, upOpts[i]);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(Loc.t(MainActivity.this, "上滑胶囊"))
                                .setSingleChoiceItems(labels, st.gestureSwipeUp(),
                                        new DialogInterface.OnClickListener() {
                                            @Override public void onClick(DialogInterface d, int which) {
                                                st.putGesture("gesture_swipe_up", which);
                                                d.dismiss();
                                                recreate();
                                            }
                                        })
                                .setNegativeButton(Loc.t(MainActivity.this, "取消"), null)
                                .show();
                    }
                });
        addRow(gesture, "快捷面板按钮", Loc.fmt(this, "当前：%s", quickButtonsLabel()),
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) { pickQuickButtons(); } });
        note(gesture, "长按 1.1 秒静止不动，震动确认后即可拖动调整胶囊位置；横向滑动：从任意一端向中间滑＝对称收起隐藏，隐藏后在热区任意位置横划一道＝唤出小胶囊；单击展开卡片，折叠态与展开态上滑可分别自定义动作（展开态默认上滑收起为横向胶囊）；展开态点专辑封面直达播放器。重心始终固定；关闭「允许拖动胶囊」后位置也不会移动。锁屏需要 Android 9 及以上；从状态栏其他位置下滑展开通知栏。");

        // ---------- 应用显示范围 ----------
        begin("filter", root);
        header(root, "显示范围 · 应用过滤");
        LinearLayout appCard = card(root);
        final String[] filterNames = {"关闭（所有应用都显示）", "仅白名单应用显示", "黑名单应用不显示"};
        final int fmode = st.appFilterMode();
        String fname = Loc.t(this, filterNames[Math.min(Math.max(fmode, 0), 2)]);
        String fsuffix = fmode == 1 ? Loc.t(this, " / 仅显示勾选应用") : fmode == 2 ? Loc.t(this, " / 隐藏勾选应用") : "";
        addRow(appCard, "过滤模式", Loc.fmt(this, "当前：%s", fname + fsuffix),
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        final String[] labels = new String[filterNames.length];
                        for (int i = 0; i < labels.length; i++) labels[i] = Loc.t(MainActivity.this, filterNames[i]);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(Loc.t(MainActivity.this, "过滤模式"))
                                .setSingleChoiceItems(labels, Math.min(Math.max(st.appFilterMode(), 0), 2),
                                        new DialogInterface.OnClickListener() {
                                            @Override public void onClick(DialogInterface d, int which) {
                                                st.setAppFilterMode(which);
                                                d.dismiss();
                                                IslandAccessibilityService.refreshVisibility();
                                                IslandController.get().notifyChanged();
                                                recreate();
                                            }
                                        })
                                .setNegativeButton(Loc.t(MainActivity.this, "取消"), null)
                                .show();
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
            final List<String[]> apps = loadApps();
            final EditText search = new EditText(this);
            search.setHint(Loc.t(this, "搜索应用名称或包名…"));
            search.setTextSize(13.5f);
            search.setSingleLine(true);
            search.setPadding(dp(16), dp(10), dp(16), dp(10));
            appCard.addView(search);
            final LinearLayout appRows = new LinearLayout(this);
            appRows.setOrientation(LinearLayout.VERTICAL);
            appCard.addView(appRows);
            android.text.TextWatcher watcher = new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) {}
                @Override public void afterTextChanged(android.text.Editable a) {}
                @Override public void onTextChanged(CharSequence q, int b, int c, int d) {
                    appRows.removeAllViews();
                    String needle = q == null ? "" : q.toString().toLowerCase(java.util.Locale.ROOT);
                    for (final String[] app : apps) {
                        String pkg = app[0];
                        if (!needle.isEmpty() && !pkg.toLowerCase(java.util.Locale.ROOT).contains(needle)
                                && !app[1].toLowerCase(java.util.Locale.ROOT).contains(needle)) continue;
                        boolean checked = st.inFilterSet(pkg);
                        View sw = switchWith(checked, new IslandSwitch.OnChange() {
                            @Override public void onChanged(boolean v) {
                                st.setFilterPkg(pkg, v);
                                IslandAccessibilityService.refreshVisibility();
                                IslandController.get().notifyChanged();
                            }
                        });
                        addRow(appRows, app[1], pkg, sw, null);
                    }
                }
            };
            search.addTextChangedListener(watcher);
            watcher.onTextChanged("", 0, 0, 0);
            note(appCard, Loc.fmt(this, "共 %d 个可启动应用。可按名称或包名搜索，修改后立即生效，无需重启无障碍服务。", apps.size()));
        } else {
            note(appCard, "选择「仅白名单应用显示」或「黑名单应用不显示」后，这里会列出可启动的应用供勾选。默认已把 XNotes 手写笔记加入不显示名单，避免其顶部工具栏与胶囊重叠。");
        }

        // ---------- 通知过滤 · 免打扰 ----------
        begin("notif", root);
        header(root, "通知过滤 · 免打扰");
        LinearLayout notifCard = card(root);
        addRow(notifCard, "重要应用自动跳出", "名单内应用来通知时，即使空闲无胶囊也自动显示",
                iosSwitch("important_pop", true), null);
        addRow(notifCard, "重要应用抖动提醒", "名单内应用来通知时，胶囊左右轻抖一下",
                iosSwitch("important_shake", true), null);
        addRow(notifCard, "通知优先级", "名单内按名次优先显示，名单外按到达时间先后",
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickNotifPriority(); }
                });
        addSpSliderRow(notifCard, "通知标题字号", "notif_title_sp", 15f, 8f, 24f);
        addSpSliderRow(notifCard, "通知正文字号", "notif_text_sp", 12.5f, 7f, 18f);
        addRow(notifCard, "免打扰时段", "时段内普通通知不再弹出胶囊提醒",
                iosSwitch("dnd_enabled", false), null);
        addRow(notifCard, "开始时间", "每天从这个时间起静默",
                valueText(fmtMin(st.dndStartMin())), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickTime("dnd", true); }
                });
        addRow(notifCard, "结束时间", "到这个时间恢复正常提醒",
                valueText(fmtMin(st.dndEndMin())), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickTime("dnd", false); }
                });
        // 通知上岛开关：全量应用可搜索，弹过通知的排前面；关闭后该应用通知不上岛
        final List<String[]> seenApps = st.notifAppList();
        final List<String[]> notifApps = new ArrayList<>();
        java.util.Set<String> notifSeen = new java.util.HashSet<>();
        for (String[] a : seenApps) { notifApps.add(a); notifSeen.add(a[0]); }
        for (String[] a : loadApps()) {
            if (!notifSeen.contains(a[0])) notifApps.add(a);
        }
        TextView nt = text("通知上岛开关（关闭后不上岛）", 14f, LABEL, false);
        nt.setPadding(dp(16), dp(10), dp(16), dp(4));
        notifCard.addView(nt);
        final EditText nSearch = new EditText(this);
        nSearch.setHint(Loc.t(this, "搜索应用名称或包名…"));
        nSearch.setTextSize(13.5f);
        nSearch.setSingleLine(true);
        nSearch.setPadding(dp(16), dp(10), dp(16), dp(10));
        notifCard.addView(nSearch);
        final LinearLayout notifRows = new LinearLayout(this);
        notifRows.setOrientation(LinearLayout.VERTICAL);
        notifCard.addView(notifRows);
        final List<String[]> appsForNotif = notifApps;
        android.text.TextWatcher notifWatcher = new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) {}
            @Override public void afterTextChanged(android.text.Editable a) {}
            @Override public void onTextChanged(CharSequence q, int b, int c, int d) {
                notifRows.removeAllViews();
                String needle = q == null ? "" : q.toString().toLowerCase(java.util.Locale.ROOT);
                for (final String[] app : appsForNotif) {
                    String pkg = app[0];
                    if (!needle.isEmpty() && !pkg.toLowerCase(java.util.Locale.ROOT).contains(needle)
                            && !app[1].toLowerCase(java.util.Locale.ROOT).contains(needle)) continue;
                    View sw = switchWith(st.notifAllowed(pkg), new IslandSwitch.OnChange() {
                        @Override public void onChanged(boolean allowed) {
                            st.setNotifAllowed(pkg, allowed);
                        }
                    });
                    addRow(notifRows, app[1], pkg, sw, null);
                }
                if (notifRows.getChildCount() == 0) {
                    TextView none = text("没有匹配的应用", 12f, SECONDARY, false);
                    none.setPadding(dp(16), dp(8), dp(16), dp(8));
                    notifRows.addView(none);
                }
            }
        };
        nSearch.addTextChangedListener(notifWatcher);
        notifWatcher.onTextChanged("", 0, 0, 0);

        note(notifCard, "通用降噪：常驻/前台服务/进度类通知不弹胶囊（Syncthing-Fork、Battery Monitor、F-Droid、番茄钟等）。默认已屏蔽 Syncthing-Fork、Kazumi、F-Droid、KomiStore、Tomato、Legado MD3、XNotes 的通知，可在上方单独恢复。");

        // ---------- 音乐 ----------
        begin("music", root);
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
        addRow(musicCard, "在线歌词", "LRCLIB / 网易云并发匹配 + 本地缓存，关闭后只用缓存",
                iosSwitch("online_lyrics", true), null);
        addRow(musicCard, "展开显示译文", "收起时只显示原歌词，展开后附加译文（需歌词源提供）",
                iosSwitch("lyrics_translation", true), null);
        final String[] lyricLineOpts = {"单行", "多行（上下句虚化）"};
        addRow(musicCard, "歌词行数", lyricLineOpts[st.lyricsLines()], chevron(),
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        final String[] labels = new String[lyricLineOpts.length];
                        for (int i = 0; i < labels.length; i++) labels[i] = Loc.t(MainActivity.this, lyricLineOpts[i]);
                        new AlertDialog.Builder(MainActivity.this)
                                .setTitle(Loc.t(MainActivity.this, "歌词行数"))
                                .setSingleChoiceItems(labels, st.lyricsLines(),
                                        new DialogInterface.OnClickListener() {
                                            @Override public void onClick(DialogInterface d, int which) {
                                                st.setLyricsLines(which);
                                                d.dismiss();
                                                IslandController.get().notifyChanged();
                                                recreate();
                                            }
                                        })
                                .setNegativeButton(Loc.t(MainActivity.this, "取消"), null)
                                .show();
                    }
                });
        // 字号：全部为 sp 绝对值，0.5sp 步进，逐一可调
        header(musicCard, "字号（sp 绝对值）");
        addSpSliderRow(musicCard, "歌名", "song_title_sp", 15f, 8f, 24f);
        addSpSliderRow(musicCard, "歌手", "song_artist_sp", 10.5f, 7f, 18f);
        addSpSliderRow(musicCard, "歌词", "lyric_line_sp", 14f, 8f, 24f);
        addSpSliderRow(musicCard, "译文", "lyric_trans_sp", 12f, 7f, 18f);
        addSpSliderRow(musicCard, "窄条歌名", "mini_title_sp", 13f, 8f, 20f);
        addSpSliderRow(musicCard, "窄条歌词", "mini_lyric_sp", 13f, 8f, 20f);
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
        begin("feature", root);
        header(root, "功能");
        LinearLayout feat = card(root);
        addRow(feat, "充电动画", "插电自动弹开，没音乐时常驻显示电量", iosSwitch("charging", true), null);
        addRow(feat, "Battery Monitor 数据",
                IslandController.get().batteryExtra == null
                        ? Loc.t(this, "读取常驻通知中的温度/电压/电流")
                        : Loc.fmt(this, "当前：%s", IslandController.get().batteryExtra),
                iosSwitch("bm_battery", true), null);
        // ---------- 电量与温度提醒 ----------
        header(root, "电量与温度提醒");
        LinearLayout batCard = card(root);
        addRow(batCard, "内置电量提醒", "下降/上升跨越阈值各提醒一次，不重复刷屏",
                iosSwitch("battery_alert", true), null);
        addSliderRow(batCard, "低电量阈值", "low_battery_pct", 5, 40, "%");
        addSliderRow(batCard, "紧急低电量", "crit_battery_pct", 1, 20, "%");
        addSliderRow(batCard, "高电量阈值", "high_battery_pct", 70, 100, "%");
        addRow(batCard, "电量提醒预设", "20 / 10 / 90（默认）· 30 / 15 / 85 · 15 / 5 / 95",
                chevron(), new View.OnClickListener() {
                    @Override public void onClick(View v) { pickBatteryPreset(); }
                });
        addSliderRow(batCard, "高 / 中电量分界", "battery_high_mid_pct", 40, 90, "%");
        addSliderRow(batCard, "中 / 低电量分界", "battery_mid_low_pct", 5, 50, "%");
        addRow(batCard, "高温提醒",
                Loc.fmt(this, "充电 ≥%d°C / 未充电 ≥%d°C，回落 %d°C 解除",
                        st.tempChargingC(), st.tempIdleC(), st.tempClearC()),
                iosSwitch("temp_alert", true), null);
        addSliderRow(batCard, "高温阈值 · 充电", "temp_charging_c", 35, 55, "°C");
        addSliderRow(batCard, "高温阈值 · 未充电", "temp_idle_c", 35, 60, "°C");
        addSliderRow(batCard, "高温解除温度", "temp_clear_c", 30, 45, "°C");
        note(batCard, "电量与温度来自系统电池广播，无需额外权限，也不依赖 Battery Monitor；Battery Monitor 的常驻通知只用于读取温度/电压/电流详情。勿扰时段内不弹提醒。");

        addRow(feat, "番茄钟胶囊", "从 Tomato 常驻通知读取倒计时（只读，不代点控制）",
                iosSwitch("tomato_capsule", true), null);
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

        begin("backup", root);
        header(root, "备份与恢复");
        LinearLayout backupCard = card(root);
        addRow(backupCard, "备份设置", "把当前全部设置导出为 JSON 文件（通过系统文件选择器保存）",
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) { exportSettings(); } });
        addRow(backupCard, "恢复设置", "从 JSON 备份文件恢复（会覆盖当前全部设置）",
                chevron(), new View.OnClickListener() { @Override public void onClick(View v) { importSettings(); } });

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

        String footText = Loc.t(this, "基于 MIT 协议的开源项目改造 · 独立签名与自有素材") + "\n"
                + "Android " + profile.sdkLevel + " · " + profile.screenWdp + "×" + profile.screenHdp
                + "dp · " + profile.densityDpi + "dpi\n"
                + Loc.t(this, "歌词来自 LRCLIB / 网易云公开接口，仅发送歌名与歌手，不做任何数据上报");
        TextView foot = text(footText, 11f, 0xFFA0A0A4, false);
        foot.setPadding(dp(20), dp(22), dp(20), 0);
        foot.setLineSpacing(dp(3), 1f);
        root.addView(foot);

        finishBuild(root);
        setContentView(sv);
        final int restoreY = savedPage.equals(page) ? savedScrollY : 0;
        savedScrollY = 0;
        if (restoreY > 0) {
            sv.post(new Runnable() {
                @Override public void run() {
                    if (scrollView == sv) scrollView.scrollTo(0, restoreY);
                }
            });
        }
        updateStatus();
    }

    private void begin(String key, LinearLayout root) {
        sectionStarts.put(key, root.getChildCount());
    }

    /** 主页面只留分类入口，具体设置项进入对应子页面 */
    private void finishBuild(LinearLayout root) {
        List<String> keys = new ArrayList<>(sectionStarts.keySet());
        if (keys.isEmpty()) return;
        if ("main".equals(page)) {
            int from = sectionStarts.get("perm");
            while (root.getChildCount() > from) root.removeViewAt(root.getChildCount() - 1);
            buildMainMenu(root);
            return;
        }
        Integer start = sectionStarts.get(page);
        if (start == null) { page = "main"; finishBuild(root); return; }
        int idx = keys.indexOf(page);
        int end = idx + 1 < keys.size() ? sectionStarts.get(keys.get(idx + 1)) : root.getChildCount();
        while (root.getChildCount() > end) root.removeViewAt(root.getChildCount() - 1);
        while (root.getChildCount() > 0 && root.getChildCount() > (end - start)) root.removeViewAt(0);
        root.addView(backBar(), 0);
    }

    private View backBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(14), dp(8), dp(14), dp(8));
        TextView back = text("‹ 返回", 15f, BLUE, true);
        back.setPadding(dp(4), dp(6), dp(12), dp(6));
        bar.addView(back);
        TextView t = text(pageTitle(page), 17f, LABEL, true);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(t);
        bar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { navigate("main"); }
        });
        return bar;
    }

    private String pageTitle(String key) {
        if ("perm".equals(key)) return "权限与后台";
        if ("look".equals(key)) return "外观与语言";
        if ("gesture".equals(key)) return "手势与唤出";
        if ("filter".equals(key)) return "显示范围";
        if ("notif".equals(key)) return "通知与免打扰";
        if ("music".equals(key)) return "音乐与歌词";
        if ("feature".equals(key)) return "功能与演示";
        if ("backup".equals(key)) return "备份与诊断";
        return "顶栏胶囊";
    }

    private void buildMainMenu(LinearLayout root) {
        header(root, "设置分类");
        LinearLayout menu = card(root);
        permSummary = text("", 11.5f, SECONDARY, false);
        addRow(menu, pageTitle("perm"), "无障碍、通知使用权、保活与电池优化", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { navigate("perm"); } });
        ((LinearLayout) ((LinearLayout) menu.getChildAt(menu.getChildCount() - 1)).getChildAt(0))
                .addView(permSummary);
        addRow(menu, pageTitle("look"), "主题、背景、高度、分应用外观与语言", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { navigate("look"); } });
        addRow(menu, pageTitle("gesture"), "单击、双击、长按与横向滑动", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { navigate("gesture"); } });
        addRow(menu, pageTitle("filter"), "白名单 / 黑名单不显示应用", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { navigate("filter"); } });
        addRow(menu, pageTitle("notif"), "通知优先级、屏蔽与免打扰时段", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { navigate("notif"); } });
        addRow(menu, pageTitle("music"), "媒体会话、逐字歌词与演示", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { navigate("music"); } });
        addRow(menu, pageTitle("feature"), "充电动画、Battery Monitor 与计时器", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { navigate("feature"); } });
        addRow(menu, pageTitle("backup"), "设置备份恢复、诊断日志与开源许可", chevron(),
                new View.OnClickListener() { @Override public void onClick(View v) { navigate("backup"); } });
        TextView foot = text(Loc.t(this, "基于 MIT 协议的开源项目改造 · 独立签名与自有素材"),
                11f, 0xFFA0A0A4, false);
        foot.setPadding(dp(20), dp(22), dp(20), 0);
        root.addView(foot);
    }

    /** 诊断日志：直接展示报告，并可复制或调起系统分享（文本形式，不读写存储） */
    private void showDiag() {
        Diag.log("ui", "diagnostic report generated");
        final String report = Diag.report(this);
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "诊断日志"))
                .setMessage(report)
                .setPositiveButton(Loc.t(this, "分享"), new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        try {
                            Intent i = new Intent(Intent.ACTION_SEND);
                            i.setType("text/plain");
                            i.putExtra(Intent.EXTRA_SUBJECT, Loc.t(MainActivity.this, "顶栏胶囊诊断日志"));
                            i.putExtra(Intent.EXTRA_TEXT, report);
                            startActivity(Intent.createChooser(i, Loc.t(MainActivity.this, "分享诊断日志")));
                        } catch (Throwable t) {
                            toast("无法调起分享，请改用复制");
                        }
                    }
                })
                .setNeutralButton(Loc.t(this, "复制"), new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        toast(Diag.copy(MainActivity.this, report) ? "已复制到剪贴板" : "复制失败");
                    }
                })
                .setNegativeButton(Loc.t(this, "关闭"), null)
                .show();
    }

    /** 开源许可说明：按 MIT 协议要求随应用附带版权与许可声明 */
    private String licenseText() {
        String mit =
                "MIT License\n\n"
                + "Copyright (c) 2025 SmartIsland contributors\n"
                + "Copyright (c) 2027 szy (modifications)\n\n"
                + "Permission is hereby granted, free of charge, to any person obtaining a copy "
                + "of this software and associated documentation files (the \"Software\"), to deal "
                + "in the Software without restriction, including without limitation the rights "
                + "to use, copy, modify, merge, publish, distribute, sublicense, and/or sell "
                + "copies of the Software, and to permit persons to whom the Software is "
                + "furnished to do so, subject to the following conditions:/n/n"
                + "The above copyright notice and this permission notice shall be included in all "
                + "copies or substantial portions of the Software.\n\n"
                + "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR "
                + "IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, "
                + "FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE "
                + "AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER "
                + "LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, "
                + "OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE "
                + "SOFTWARE.\n\n";
        String after;
        if (Loc.isEn(this)) {
            after = "————\n"
                    + "TopCapsule is a modified version of the MIT-licensed SmartIsland project:/n"
                    + "Shizuku self-elevation, the accessibility auto-restore guard and device hard-coding were removed, permissions were trimmed,\n"
                    + "the package name, app name, icon, illustrations and demo copy were replaced, no third-party commercial fonts are included,\n"
                    + "and it is signed with an independent key.\n"
                    + "Lyrics are looked up on demand by title and artist via public LRCLIB / NetEase endpoints; this app does not store or distribute lyric text.";
        } else {
            after = "————\n"
                    + "顶栏胶囊（TopCapsule）是基于开源项目 SmartIsland（MIT）的改造版：\n"
                    + "已移除 Shizuku 提权、无障碍自动回写守护与机型硬编码，精简权限，\n"
                    + "更换包名、应用名、图标、插画与演示文案，不含任何第三方商业字体，\n"
                    + "并以独立密钥签名发布。\n"
                    + "歌词通过 LRCLIB / 网易云公开接口按歌名与歌手实时检索，本应用不存储、不分发歌词文本。";
        }
        return mit + after;
    }

    private void showLicense() {
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "开源许可"))
                .setMessage(licenseText())
                .setPositiveButton(Loc.t(this, "知道了"), null)
                .show();
    }

    // ================= 日期格式 / 语言 =================

    private String[] dateFormatNames() {
        if (Loc.isEn(this)) {
            return new String[]{"M/d Weekday (1/15 Fri)", "Month d, Weekday (Jan 15, Fri)",
                    "yyyy-MM-dd (2027-01-15)", "M/d (1/15)"};
        }
        return new String[]{"月/日 周X（1/15 周五）", "月日 周X（1月15日 周五）",
                "年-月-日（2027-01-15）", "月/日（1/15，无星期）"};
    }

    private void pickDateFormat() {
        final String[] names = dateFormatNames();
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "日期格式"))
                .setSingleChoiceItems(names, st.dateFormat(), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        st.setDateFormat(which);
                        d.dismiss();
                        IslandController.get().notifyChanged();
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    private String languageName(int lang) {
        if (lang == SettingsStore.LANG_ZH) return "简体中文";
        if (lang == SettingsStore.LANG_EN) return "English";
        return Loc.t(this, "跟随系统");
    }

    private void pickLanguage() {
        final String[] names = {Loc.t(this, "跟随系统"), "简体中文", "English"};
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "应用语言"))
                .setSingleChoiceItems(names, Math.min(2, Math.max(0, st.language())),
                        new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        st.setLanguage(which);
                        d.dismiss();
                        IslandController.get().notifyChanged();
                        toast("已切换语言");
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    // ================= 快捷面板按钮 =================

    private String quickActionName(String key) {
        if (SettingsStore.QB_DND.equals(key)) return Loc.t(this, "勿扰");
        if (SettingsStore.QB_LOCK.equals(key)) return Loc.t(this, "锁屏");
        if (SettingsStore.QB_SHOT.equals(key)) return Loc.t(this, "截屏");
        if (SettingsStore.QB_BRIGHT_UP.equals(key)) return Loc.t(this, "亮度 +");
        if (SettingsStore.QB_BRIGHT_DOWN.equals(key)) return Loc.t(this, "亮度 −");
        return Loc.t(this, "手电筒");
    }

    private String quickButtonsLabel() {
        StringBuilder sb = new StringBuilder();
        for (String k : st.quickButtons()) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append(quickActionName(k));
        }
        return sb.toString();
    }

    private void pickQuickButtons() {
        final String[] keys = SettingsStore.QUICK_KEYS;
        final boolean[] checked = new boolean[keys.length];
        List<String> cur = st.quickButtons();
        String[] labels = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            labels[i] = quickActionName(keys[i]);
            checked[i] = cur.contains(keys[i]);
        }
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "快捷面板按钮"))
                .setMultiChoiceItems(labels, checked, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean isChecked) {
                        checked[which] = isChecked;
                    }
                })
                .setPositiveButton(Loc.t(this, "确定"), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        List<String> sel = new ArrayList<>();
                        for (int i = 0; i < keys.length; i++) if (checked[i]) sel.add(keys[i]);
                        if (sel.isEmpty()) { toast("至少保留 1 个按钮"); return; }
                        if (sel.size() > 3) { toast("最多选择 3 个按钮"); return; }
                        st.setQuickButtons(sel);
                        IslandController.get().notifyChanged();
                        toast("已更新快捷面板按钮");
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    /** 单选对话框式设置项：点击弹出选项列表直接选择，不再循环切换 */
    private void pickSingle(String title, String[] options, int current,
                            final int[] values, final String key) {
        final String[] labels = new String[options.length];
        for (int i = 0; i < options.length; i++) labels[i] = Loc.t(this, options[i]);
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, title))
                .setSingleChoiceItems(labels, current, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        st.putGesture(key, values[which]);
                        d.dismiss();
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    private void pickBatteryPreset() {
        final String[] names = {"20 / 10 / 90（默认）", "30 / 15 / 85（保守）", "15 / 5 / 95（宽松）"};
        final int[][] vals = {{20, 10, 90}, {30, 15, 85}, {15, 5, 95}};
        int cur = 0;
        for (int i = 0; i < vals.length; i++) {
            if (vals[i][0] == st.lowBatteryPct() && vals[i][1] == st.critBatteryPct()
                    && vals[i][2] == st.highBatteryPct()) cur = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "电量提醒预设"))
                .setSingleChoiceItems(names, cur, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        st.setBatteryPreset(vals[which][0], vals[which][1], vals[which][2]);
                        d.dismiss();
                        toast("已更新电量提醒预设");
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    // ================= 展开背景 =================

    private String panelBgName() {
        int v = st.panelBg();
        return v >= 0 && v < PANEL_BG_NAMES.length ? Loc.t(this, PANEL_BG_NAMES[v])
                : Loc.t(this, PANEL_BG_NAMES[0]);
    }

    private void pickPanelBg() {
        final String[] names = new String[PANEL_BG_NAMES.length];
        for (int i = 0; i < names.length; i++) names[i] = Loc.t(this, PANEL_BG_NAMES[i]);
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "展开背景"))
                .setSingleChoiceItems(names, st.panelBg(), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        st.setPanelBg(which);
                        d.dismiss();
                        IslandController.get().notifyChanged();
                        toast("已更新展开背景");
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    private String panelBgColorName() {
        int c = st.panelBgColor();
        for (int i = 0; i < PANEL_BG_COLORS.length; i++) {
            if (PANEL_BG_COLORS[i] == c) return Loc.t(this, PANEL_BG_COLOR_NAMES[i]);
        }
        return Loc.t(this, "深空灰");
    }

    private void pickPanelBgColor() {
        final String[] names = new String[PANEL_BG_COLOR_NAMES.length];
        for (int i = 0; i < names.length; i++) names[i] = Loc.t(this, PANEL_BG_COLOR_NAMES[i]);
        int cur = 1;
        for (int i = 0; i < PANEL_BG_COLORS.length; i++) {
            if (PANEL_BG_COLORS[i] == st.panelBgColor()) cur = i;
        }
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "纯色背景颜色"))
                .setSingleChoiceItems(names, cur, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        st.setPanelBgColor(PANEL_BG_COLORS[which]);
                        d.dismiss();
                        IslandController.get().notifyChanged();
                        toast("已更新纯色背景");
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    // ================= 通知优先级 =================

    private String pkgLabel(String pkg) {
        for (String[] a : st.notifAppList()) if (a[0].equals(pkg)) return a[1];
        try {
            return getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(pkg, 0)).toString();
        } catch (Throwable t) { return pkg; }
    }

    private void pickNotifPriority() {
        final List<String> list = st.notifPriority();
        String[] items = new String[list.size() + 1];
        for (int i = 0; i < list.size(); i++) {
            items[i] = (i + 1) + ". " + pkgLabel(list.get(i));
        }
        items[list.size()] = "+ " + Loc.t(this, "添加应用…");
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "通知优先级"))
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == list.size()) addNotifPriorityApp();
                        else editNotifPriority(list, which);
                    }
                })
                .setNegativeButton(Loc.t(this, "关闭"), null)
                .show();
    }

    private void editNotifPriority(final List<String> list, final int idx) {
        final String[] acts = {Loc.t(this, "上移"), Loc.t(this, "下移"), Loc.t(this, "移出名单")};
        new AlertDialog.Builder(this)
                .setTitle(pkgLabel(list.get(idx)))
                .setItems(acts, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) {
                            if (idx == 0) { toast("已在最前"); return; }
                            String tmp = list.get(idx - 1);
                            list.set(idx - 1, list.get(idx));
                            list.set(idx, tmp);
                        } else if (which == 1) {
                            if (idx == list.size() - 1) { toast("已在最后"); return; }
                            String tmp = list.get(idx + 1);
                            list.set(idx + 1, list.get(idx));
                            list.set(idx, tmp);
                        } else {
                            list.remove(idx);
                        }
                        st.setNotifPriority(list);
                        toast("已更新通知优先级");
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    /** 通用可搜索应用选择对话框：按应用名称或包名即时过滤 */
    private interface AppChosen { void onChosen(String pkg, String label); }
    private static final class AppListAdapter extends ArrayAdapter<String> {
        final List<String[]> all = new ArrayList<>();
        final List<String[]> shown = new ArrayList<>();
        AppListAdapter(android.content.Context c, List<String[]> apps) {
            super(c, android.R.layout.simple_list_item_1, new ArrayList<String>());
            all.addAll(apps);
            shown.addAll(apps);
            refresh("");
        }
        void refresh(String q) {
            String needle = q == null ? "" : q.toLowerCase(java.util.Locale.ROOT);
            shown.clear();
            for (String[] a : all) {
                if (needle.isEmpty()
                        || a[0].toLowerCase(java.util.Locale.ROOT).contains(needle)
                        || a[1].toLowerCase(java.util.Locale.ROOT).contains(needle)) shown.add(a);
            }
            clear();
            for (String[] a : shown) add(a[1]);
            notifyDataSetChanged();
        }
    }
    private void showSearchableAppDialog(String title, final List<String[]> apps, final AppChosen cb) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(4));
        final EditText search = new EditText(this);
        search.setHint(Loc.t(this, "搜索应用名称或包名…"));
        search.setTextSize(14f);
        search.setSingleLine(true);
        box.addView(search);
        final AppListAdapter adapter = new AppListAdapter(this, apps);
        final ListView list = new ListView(this);
        list.setAdapter(adapter);
        box.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(320)));
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, title))
                .setView(box)
                .setNegativeButton(Loc.t(this, "取消"), null)
                .create();
        search.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence a, int b, int c, int d) {}
            @Override public void afterTextChanged(android.text.Editable a) {}
            @Override public void onTextChanged(CharSequence q, int b, int c, int d) {
                adapter.refresh(q == null ? "" : q.toString());
            }
        });
        list.setOnItemClickListener(new android.widget.AdapterView.OnItemClickListener() {
            @Override public void onItemClick(android.widget.AdapterView<?> parent, View v,
                                              int pos, long id) {
                String[] chosen = adapter.shown.get(pos);
                dialog.dismiss();
                cb.onChosen(chosen[0], chosen[1]);
            }
        });
        dialog.show();
    }

    private void addNotifPriorityApp() {
        final List<String[]> apps = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String[] a : loadApps()) {
            if (seen.add(a[0])) apps.add(a);
        }
        for (String[] a : st.notifAppList()) {
            if (seen.add(a[0])) apps.add(a);
        }
        showSearchableAppDialog("添加应用…", apps, new AppChosen() {
            @Override public void onChosen(String pkg, String label) {
                List<String> list = st.notifPriority();
                if (list.contains(pkg)) { toast("已在名单中"); return; }
                list.add(pkg);
                st.setNotifPriority(list);
                toast("已更新通知优先级");
                recreate();
            }
        });
    }

    // ================= 分应用外观 =================

    private String accentName(int color) {
        for (int i = 0; i < ACCENTS.length; i++) {
            if (ACCENTS[i] == color) return Loc.t(this, ACCENT_NAMES[i]);
        }
        return Loc.t(this, "跟随全局");
    }

    private void pickAppForLook() {
        final List<String[]> apps = loadApps();
        final List<String[]> labeled = new ArrayList<>();
        for (String[] a : apps) {
            boolean custom = st.appThemeOverride(a[0]) >= 0 || st.appAccentOverride(a[0]) != 0;
            labeled.add(new String[]{a[0], a[1] + (custom ? "  ·  " + Loc.t(this, "已自定义") : "")});
        }
        showSearchableAppDialog("选择应用", labeled, new AppChosen() {
            @Override public void onChosen(String pkg, String label) {
                showAppLookDialog(pkg, pkgLabel(pkg));
            }
        });
    }

    private void showAppLookDialog(final String pkg, final String label) {
        int tOv = st.appThemeOverride(pkg);
        int aOv = st.appAccentOverride(pkg);
        final String[] items = {
                Loc.fmt(this, "外观主题：%s", tOv < 0 ? Loc.t(this, "跟随全局")
                        : Loc.t(this, THEME_NAMES[Math.min(THEME_NAMES.length - 1, Math.max(0, tOv))])),
                Loc.fmt(this, "强调色：%s", aOv == 0 ? Loc.t(this, "跟随全局") : accentName(aOv)),
                Loc.t(this, "清除此应用的设置")
        };
        new AlertDialog.Builder(this)
                .setTitle(label)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) pickAppTheme(pkg);
                        else if (which == 1) pickAppAccent(pkg);
                        else {
                            st.removeAppLook(pkg);
                            IslandController.get().notifyChanged();
                            toast("已清除该应用的自定义外观");
                            recreate();
                        }
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    private void pickAppTheme(final String pkg) {
        final String[] names = new String[THEME_NAMES.length + 1];
        names[0] = Loc.t(this, "跟随全局");
        for (int i = 0; i < THEME_NAMES.length; i++) names[i + 1] = Loc.t(this, THEME_NAMES[i]);
        int cur = st.appThemeOverride(pkg);
        int checked = cur < 0 ? 0 : Math.min(THEME_NAMES.length, cur + 1);
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "分应用外观"))
                .setSingleChoiceItems(names, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        st.setAppTheme(pkg, which == 0 ? -1 : which - 1);
                        d.dismiss();
                        IslandController.get().notifyChanged();
                        toast("已设为独立外观");
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    private void pickAppAccent(final String pkg) {
        final String[] names = new String[ACCENTS.length + 1];
        names[0] = Loc.t(this, "跟随全局");
        for (int i = 0; i < ACCENTS.length; i++) names[i + 1] = Loc.t(this, ACCENT_NAMES[i]);
        int curColor = st.appAccentOverride(pkg);
        int checked = 0;
        for (int i = 0; i < ACCENTS.length; i++) if (ACCENTS[i] == curColor) checked = i + 1;
        new AlertDialog.Builder(this)
                .setTitle(Loc.t(this, "分应用外观"))
                .setSingleChoiceItems(names, checked, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        st.setAppAccent(pkg, which == 0 ? 0 : ACCENTS[which - 1]);
                        d.dismiss();
                        IslandController.get().notifyChanged();
                        toast("已设为独立外观");
                        recreate();
                    }
                })
                .setNegativeButton(Loc.t(this, "取消"), null)
                .show();
    }

    // ================= 设置备份 / 恢复 =================

    private void exportSettings() {
        String json = st.backupJson();
        if (json == null) { toast("备份失败"); return; }
        pendingExportJson = json;
        try {
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "TopCapsule-backup-"
                    + new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new java.util.Date()) + ".json");
            startActivityForResult(i, REQ_EXPORT);
        } catch (Throwable t) {
            pendingExportJson = null;
            toast("备份失败");
        }
    }

    private void importSettings() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            startActivityForResult(i, REQ_IMPORT);
        } catch (Throwable t) {
            toast("操作失败");
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_NOTIF_PERM && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            IslandKeepAliveService.start(this);
            toast("已开启后台保活通知");
        }
        if (requestCode == REQ_BT_PERM) {
            toast(grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED
                    ? "已授权蓝牙电量" : "未授权则不显示蓝牙电量小球");
        }
        updateStatus();
        checkGuide();
    }

    private boolean ignoreBatteryOptimizations() {
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        return pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName());
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_BATTERY_OPT) { updateStatus(); return; }
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            if (requestCode == REQ_EXPORT) pendingExportJson = null;
            return;
        }
        final android.net.Uri uri = data.getData();
        if (requestCode == REQ_EXPORT) {
            String json = pendingExportJson;
            pendingExportJson = null;
            if (json == null) return;
            try {
                OutputStream os = getContentResolver().openOutputStream(uri);
                if (os == null) throw new java.io.IOException("no stream");
                os.write(json.getBytes("UTF-8"));
                os.flush();
                os.close();
                toast("已备份到所选文件");
            } catch (Throwable t) {
                toast("备份失败");
            }
        } else if (requestCode == REQ_IMPORT) {
            final String content;
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) throw new java.io.IOException("no stream");
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n, total = 0;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 512 * 1024) throw new java.io.IOException("too large");
                    bos.write(buf, 0, n);
                }
                in.close();
                content = new String(bos.toByteArray(), "UTF-8");
            } catch (Throwable t) {
                toast("恢复失败：不是有效的顶栏胶囊备份文件");
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle(Loc.t(this, "确认恢复设置？"))
                    .setMessage(Loc.t(this, "这会用备份文件覆盖当前全部设置（包括外观、过滤名单、手势、通知设置等），且无法撤销。"))
                    .setPositiveButton(Loc.t(this, "恢复"), new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) {
                            if (st.restoreJson(content)) {
                                IslandController.get().notifyChanged();
                                IslandAccessibilityService.refreshVisibility();
                                IslandAccessibilityService.refreshPosition();
                                toast("恢复成功，已应用备份中的设置");
                                recreate();
                            } else {
                                toast("恢复失败：不是有效的顶栏胶囊备份文件");
                            }
                        }
                    })
                    .setNegativeButton(Loc.t(this, "取消"), null)
                    .show();
        }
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

    /** 时间选择：scope = "dnd" 免打扰时段 / "night" 夜间深色时段 */
    private void pickTime(final String scope, final boolean start) {
        boolean dnd = "dnd".equals(scope);
        boolean night = "night".equals(scope);
        int cur = dnd ? (start ? st.dndStartMin() : st.dndEndMin())
                : night ? (start ? st.nightStartMin() : st.nightEndMin())
                : (start ? st.idleStartMin() : st.idleEndMin());
        TimePickerDialog dlg = new TimePickerDialog(this,
                new TimePickerDialog.OnTimeSetListener() {
                    @Override public void onTimeSet(TimePicker view, int hourOfDay, int minute) {
                        int v = hourOfDay * 60 + minute;
                        if (dnd) {
                            if (start) st.setDnd(v, st.dndEndMin());
                            else st.setDnd(st.dndStartMin(), v);
                        } else if ("night".equals(scope)) {
                            if (start) st.setNightWindow(v, st.nightEndMin());
                            else st.setNightWindow(st.nightStartMin(), v);
                        } else {
                            if (start) st.setIdleWindow(v, st.idleEndMin());
                            else st.setIdleWindow(st.idleStartMin(), v);
                        }
                        recreate();
                    }
                }, cur / 60, cur % 60, true);
        dlg.show();
    }

    @Override protected void onResume() {
        super.onResume();
        updateStatus();
        checkGuide();
    }

    private boolean canPostNotifications() {
        return Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
    }

    /** 权限状态位：无障碍 / 通知使用权 / 后台通知权限 */
    private int guideSig() {
        int sig = 0;
        if (IslandAccessibilityService.isConnected()) sig |= 1;
        if (IslandNotificationListener.isConnected()) sig |= 2;
        if (canPostNotifications()) sig |= 4;
        return sig;
    }

    private boolean guideNeeded() {
        return guideSig() != 7 && st.getInt(KEY_GUIDE_SKIP_SIG, -1) != guideSig();
    }

    private void checkGuide() {
        if (guideOverlay != null) {
            int before = guideSig();
            refreshGuide();
            if (guideOverlay != null && guideAutoAdvance && before != guideLastSig) {
                guideAutoAdvance = false;
                guideNext();
            }
        } else if (guideNeeded()) {
            showGuide();
        }
    }

    private void dismissGuide(boolean rememberSkip) {
        st.put(KEY_GUIDE_SKIP_SIG, rememberSkip ? guideSig() : -1);
        guideAutoAdvance = false;
        if (guideOverlay != null && guideOverlay.getParent() instanceof ViewGroup) {
            ((ViewGroup) guideOverlay.getParent()).removeView(guideOverlay);
        }
        guideOverlay = null;
        guideChips = null;
    }

    /** 首次打开或覆盖安装后权限被重置时的一键引导：逐项跳转系统设置，不尝试绕过系统限制 */
    private void showGuide() {
        if (guideOverlay != null) dismissGuide(false);
        FrameLayout ov = new FrameLayout(this);
        ov.setBackgroundColor(0xD90F1015);
        ov.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { /* 遮罩不穿透 */ }
        });
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(round(CARD, 20));
        box.setClipToOutline(true);
        box.setPadding(dp(20), dp(22), dp(20), dp(18));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                dp(320), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        ov.addView(box, lp);

        box.addView(text("一键开启必需权限", 20f, LABEL, true));
        TextView sub = text("Android 不允许应用自行开启这些开关，点一次按钮会按顺序带你逐项完成。",
                12f, SECONDARY, false);
        sub.setPadding(0, dp(6), 0, dp(12));
        sub.setLineSpacing(dp(2), 1f);
        box.addView(sub);

        guideChips = new TextView[3];
        String[] names = {"无障碍服务", "通知使用权", "后台通知权限"};
        String[] descs = {"绘制胶囊、识别前台应用", "读取音乐会话与通知", "保持后台运行通知"};
        for (int i = 0; i < 3; i++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, dp(9), 0, dp(9));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            col.addView(text(names[i], 15f, LABEL, false));
            TextView d = text(descs[i], 11f, SECONDARY, false);
            d.setPadding(0, dp(2), 0, 0);
            col.addView(d);
            row.addView(col);
            guideChips[i] = stateChip(false);
            row.addView(guideChips[i]);
            box.addView(row);
            if (i < 2) sep(box);
        }

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, dp(14), 0, 0);
        TextView skip = text("暂不开启", 14f, SECONDARY, false);
        skip.setPadding(dp(10), dp(10), dp(10), dp(10));
        skip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dismissGuide(true); }
        });
        actions.addView(skip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView go = text("一键连续开启", 15f, Color.WHITE, true);
        go.setBackground(round(BLUE, 10));
        go.setPadding(dp(16), dp(10), dp(16), dp(10));
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { guideNext(); }
        });
        actions.addView(go);
        box.addView(actions);

        guideOverlay = ov;
        addContentView(ov, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        refreshGuide();
    }

    private void refreshGuide() {
        if (guideOverlay == null || guideChips == null) return;
        boolean a11y = IslandAccessibilityService.isConnected();
        boolean nls = IslandNotificationListener.isConnected();
        boolean post = canPostNotifications();
        setChip(guideChips[0], a11y, Loc.t(this, "已开启"), Loc.t(this, "去开启"));
        setChip(guideChips[1], nls, Loc.t(this, "已开启"), Loc.t(this, "去开启"));
        setChip(guideChips[2], post, Loc.t(this, "已授权"), Loc.t(this, "去授权"));
        if (a11y && nls && post) dismissGuide(false);
    }

    private void guideNext() {
        guideLastSig = guideSig();
        if (!IslandAccessibilityService.isConnected()) {
            guideAutoAdvance = true;
            openAccessibility();
            return;
        }
        if (!IslandNotificationListener.isConnected()) {
            guideAutoAdvance = true;
            openIntent(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            return;
        }
        if (!canPostNotifications()) {
            guideAutoAdvance = false;
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, REQ_NOTIF_PERM);
            return;
        }
        dismissGuide(false);
        toast("全部权限已开启");
    }

    private void updateStatus() {
        boolean a11y = IslandAccessibilityService.isConnected();
        boolean nls = IslandNotificationListener.isConnected();
        if (statusLine != null) {
            statusLine.setText(Loc.t(this, a11y
                    ? (nls ? "运行中 · 音乐与通知已接入" : "运行中 · 还需开启通知使用权")
                    : "未运行 · 请开启无障碍服务"));
        }
        if (permSummary != null) {
            permSummary.setText(Loc.t(this, a11y
                    ? (nls ? "运行中 · 音乐与通知已接入" : "运行中 · 还需开启通知使用权")
                    : "未运行 · 请开启无障碍服务"));
        }
        if (a11yChip != null) setChip(a11yChip, a11y, Loc.t(this, "已开启"), Loc.t(this, "去开启"));
        if (nlsChip != null) setChip(nlsChip, nls, Loc.t(this, "已开启"), Loc.t(this, "去开启"));
        if (writeChip != null) {
            boolean canWrite = false;
            try { canWrite = Settings.System.canWrite(this); } catch (Throwable ignored) {}
            setChip(writeChip, canWrite, Loc.t(this, "已授权"), Loc.t(this, "去授权"));
        }
        boolean canPost = Build.VERSION.SDK_INT < 33
                || checkSelfPermission("android.permission.POST_NOTIFICATIONS") == PackageManager.PERMISSION_GRANTED;
        if (fgsChip != null) setChip(fgsChip, canPost, Loc.t(this, "已授权"), Loc.t(this, "去授权"));
        if (btChip != null) {
            boolean bt = Build.VERSION.SDK_INT < 31
                    || checkSelfPermission("android.permission.BLUETOOTH_CONNECT") == PackageManager.PERMISSION_GRANTED;
            setChip(btChip, bt, Loc.t(this, "已授权"), Loc.t(this, "去授权"));
        }
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (batteryChip != null) {
            setChip(batteryChip, pm != null && pm.isIgnoringBatteryOptimizations(getPackageName()),
                    Loc.t(this, "已加入"), Loc.t(this, "去加入"));
        }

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
                mediaLine.setTextColor(MEDIATXT);
            } else if (c.demoMode) {
                mediaLine.setText(Loc.t(this, "演示模式播放中"));
                mediaLine.setTextColor(MEDIATXT);
            } else {
                mediaLine.setText(Loc.t(this, nls ? "未检测到播放器，可点此重试" : "需开启通知使用权"));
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
        Toast.makeText(this, Loc.t(this, s), Toast.LENGTH_SHORT).show();
    }
}
