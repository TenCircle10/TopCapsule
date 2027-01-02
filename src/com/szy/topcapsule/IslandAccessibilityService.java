package com.szy.topcapsule;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.Settings;
import android.util.Log;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.WindowManager.LayoutParams;
import android.view.accessibility.AccessibilityEvent;

/**
 * 无障碍悬浮层（唯一常驻组件）：
 * 用 TYPE_ACCESSIBILITY_OVERLAY 在顶部绘制胶囊；同时监听窗口切换事件，
 * 只取前台应用包名用于「在哪些应用上显示 / 隐藏」的过滤，不读取屏幕内容。
 */
public class IslandAccessibilityService extends AccessibilityService implements IslandView.WindowHost {

    private static final String TAG = "TopCapsuleA11y";
    private static volatile IslandAccessibilityService sInstance;

    private WindowManager wm;
    private IslandView islandView;
    private TouchShield touchView;
    private LayoutParams lp;
    private LayoutParams tlp;
    private int paintW, paintH;
    private final Handler h = new Handler(Looper.getMainLooper());
    private SettingsStore st;

    private float cutCx, cutTop, cutW, cutH;
    private boolean hasCut = false;
    private int statusBarH = 0;
    private boolean registered = false;
    private String imePkg = "";

    public static boolean isConnected() { return sInstance != null; }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        try { BtDevices.start(this); } catch (Throwable ignored) {}
        try { PrivacyMonitor.start(this); } catch (Throwable ignored) {}
        sInstance = this;
        try { IslandKeepAliveService.start(this); } catch (Throwable ignored) {}
        try {
            st = new SettingsStore(this);
            IslandActions.init(this);
            Diag.log("a11y", "onServiceConnected sdk=" + Build.VERSION.SDK_INT);
            // 声明为无障碍工具（Android 12+）：系统「高级保护模式」只保留无障碍工具类应用的服务权限
            if (Build.VERSION.SDK_INT >= 31) {
                try {
                    android.accessibilityservice.AccessibilityServiceInfo si = getServiceInfo();
                    if (si != null) {
                        si.getClass().getField("isAccessibilityTool").setBoolean(si, true);
                        setServiceInfo(si);
                    }
                } catch (Throwable ignored) {}
            }
            // 连续崩溃保护：进入安全模式后只保持连接、不绘制任何悬浮层
            if (st.safeMode()) {
                Log.w(TAG, "safe mode: overlay disabled until user recovers");
                Diag.log("a11y", "safe mode active, overlay not mounted");
                return;
            }
            wm = (WindowManager) getSystemService(WINDOW_SERVICE);
            if (wm == null) { Log.e(TAG, "WindowManager unavailable"); return; }
            try {
                String ime = Settings.Secure.getString(getContentResolver(),
                        Settings.Secure.DEFAULT_INPUT_METHOD);
                if (ime != null && ime.contains("/")) imePkg = ime.substring(0, ime.indexOf('/'));
            } catch (Throwable ignored) {}
            addIsland();
            registerReceivers();
            Log.i(TAG, "connected");
            Diag.log("a11y", "overlay mounted, cutout=" + hasCut + " sbH=" + statusBarH);
        } catch (Throwable t) {
            Log.e(TAG, "onServiceConnected failed", t);
            Diag.log("a11y", "onServiceConnected failed", t);
        }
    }

    /** 用户在设置页点击「恢复绘制」：退出安全模式并重新挂载悬浮层 */
    public static boolean recoverFromSafeMode() {
        IslandAccessibilityService s = sInstance;
        if (s == null || s.st == null) return false;
        try {
            s.st.setSafeMode(false);
            if (s.wm == null) s.wm = (WindowManager) s.getSystemService(WINDOW_SERVICE);
            if (s.wm == null) return false;
            s.addIsland();
            s.registerReceivers();
            Diag.log("a11y", "recoverFromSafeMode -> " + (s.islandView != null));
            return s.islandView != null;
        } catch (Throwable t) {
            Log.e(TAG, "recover failed", t);
            Diag.log("a11y", "recover failed", t);
            return false;
        }
    }

    @Override public void onInterrupt() {}

    @Override public void onDestroy() {
        Diag.log("a11y", "service destroyed");
        removeIsland();
        unregisterReceivers();
        sInstance = null;
        super.onDestroy();
    }

    @Override public boolean onUnbind(Intent intent) {
        removeIsland();
        unregisterReceivers();
        sInstance = null;
        return super.onUnbind(intent);
    }

    // ================= 前台应用跟踪 =================

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event == null) return;
        try {
            CharSequence cs = event.getPackageName();
            if (cs == null) return;
            String pkg = cs.toString();
            IslandController ctl = IslandController.get();
            int type = event.getEventType();
            // 下拉状态栏 / 通知栏感知：SystemUI 的 NotificationShade 窗口出现即视为展开
            if ("com.android.systemui".equals(pkg)) {
                String cls = event.getClassName() == null ? "" : event.getClassName().toString();
                if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                        || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                        || type == AccessibilityEvent.TYPE_VIEW_SCROLLED) {
                    boolean shade = cls.contains("NotificationShade")
                            || cls.contains("StatusBarWindow")
                            || cls.contains("NotificationPanel");
                    if (st != null && st.shadeMode() != 0 && shade != ctl.shadeOpen) {
                        ctl.shadeOpen = shade;
                        ctl.notifyChanged();
                    }
                }
                return;
            }
            if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    && type != AccessibilityEvent.TYPE_VIEW_FOCUSED) return;
            if (pkg.isEmpty() || pkg.equals(getPackageName())
                    || pkg.equals("android") || pkg.equals(imePkg)) return;
            if (ctl.shadeOpen) {
                ctl.shadeOpen = false;
                ctl.notifyChanged();
            }
            if (!pkg.equals(ctl.foregroundPkg)) {
                ctl.foregroundPkg = pkg;
                ctl.notifyChanged();
            }
        } catch (Throwable ignored) {}
    }

    // ================= 悬浮窗 =================

    private void addIsland() {
        if (islandView != null && touchView != null) return;
        removeIsland();
        try {
            int sw = getResources().getDisplayMetrics().widthPixels;
            int sh = getResources().getDisplayMetrics().heightPixels;
            paintW = sw;
            // 绘制层覆盖顶部 780dp：允许把胶囊拖到更大的纵向范围内而不被裁切
            paintH = Math.min(sh, (int) Math.ceil(dp(780)));

            islandView = new IslandView(this, this);
            islandView.setWindowWidth(paintW);

            lp = new LayoutParams();
            lp.type = LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
            lp.flags = LayoutParams.FLAG_NOT_FOCUSABLE
                    | LayoutParams.FLAG_NOT_TOUCHABLE
                    | LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | LayoutParams.FLAG_HARDWARE_ACCELERATED;
            lp.format = android.graphics.PixelFormat.TRANSLUCENT;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.width = paintW; lp.height = paintH; lp.x = 0; lp.y = 0;
            wm.addView(islandView, lp);

            touchView = new TouchShield(this, islandView);
            tlp = new LayoutParams();
            tlp.type = LayoutParams.TYPE_ACCESSIBILITY_OVERLAY;
            tlp.flags = LayoutParams.FLAG_NOT_FOCUSABLE
                    | LayoutParams.FLAG_NOT_TOUCH_MODAL
                    | LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    | LayoutParams.FLAG_HARDWARE_ACCELERATED
                    | LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH;
            tlp.format = android.graphics.PixelFormat.TRANSLUCENT;
            tlp.gravity = Gravity.TOP | Gravity.START;
            tlp.width = 1; tlp.height = 1; tlp.x = -20; tlp.y = -20;
            wm.addView(touchView, tlp);

            measureCutout();
            h.postDelayed(new Runnable() { public void run() { measureCutout(); } }, 400);
        } catch (Throwable t) {
            Log.e(TAG, "addView failed", t);
            Diag.log("a11y", "addView failed", t);
            islandView = null;
            touchView = null;
        }
    }

    /** 透明手势层：把触摸平移到绘制层的坐标系再转交。 */
    static class TouchShield extends android.view.View {
        private final IslandView target;
        private int ox, oy;

        TouchShield(Context c, IslandView t) {
            super(c);
            target = t;
            setBackgroundColor(android.graphics.Color.TRANSPARENT);
        }

        void setOrigin(int x, int y) { ox = x; oy = y; }

        @Override public boolean onTouchEvent(MotionEvent ev) {
            if (target == null) return false;
            MotionEvent m = MotionEvent.obtain(ev);
            m.offsetLocation(ox, oy);
            try {
                return target.onTouchEvent(m);
            } catch (Throwable t) {
                return false;
            } finally {
                m.recycle();
            }
        }
    }

    private void removeIsland() {
        if (islandView != null) {
            if (IslandController.get().host == islandView) IslandController.get().host = null;
            try { wm.removeView(islandView); } catch (Throwable ignored) {}
            islandView = null;
        }
        if (touchView != null) {
            try { wm.removeView(touchView); } catch (Throwable ignored) {}
            touchView = null;
        }
    }

    /**
     * 读取状态栏高度与「顶部居中的挖孔/刘海」坐标。
     * 左上角的小孔不跟随：只接受位于屏幕水平中部附近的挖孔。
     */
    private void measureCutout() {
        if (islandView == null) return;
        try {
            WindowInsets insets = islandView.getRootWindowInsets();
            hasCut = false;
            statusBarH = 0;
            int sw = getResources().getDisplayMetrics().widthPixels;
            if (insets != null) {
                if (Build.VERSION.SDK_INT >= 30) {
                    statusBarH = insets.getInsets(WindowInsets.Type.statusBars()).top;
                } else {
                    statusBarH = insets.getStableInsetTop();
                }
            }
            if (insets != null) {
                DisplayCutout cut = insets.getDisplayCutout();
                if (cut != null && !cut.getBoundingRects().isEmpty()) {
                    Rect best = null;
                    for (Rect r : cut.getBoundingRects()) {
                        if (r.width() <= 0 || r.height() <= 0) continue;
                        boolean centered = Math.abs(r.centerX() - sw / 2f) <= sw * 0.22f;
                        if (!centered) continue;
                        if (best == null || r.top < best.top) best = r;
                    }
                    if (best != null) {
                        hasCut = true;
                        cutW = best.width();
                        cutH = best.height();
                        cutCx = best.centerX();
                        cutTop = best.top;
                    }
                }
            }
        } catch (Throwable ignored) {}
        if (islandView != null) islandView.onScreenChanged();
    }

    public static void refreshPosition() {
        IslandAccessibilityService s = sInstance;
        if (s != null) {
            s.measureCutout();
            s.applyPosition();
        }
    }

    public static void refreshVisibility() {
        IslandAccessibilityService s = sInstance;
        if (s != null && s.islandView != null) s.islandView.onScreenChanged();
    }

    /** 无障碍全局动作：截屏（Android 9+，系统会自行处理截图与通知） */
    public static boolean takeScreenshot() {
        IslandAccessibilityService s = sInstance;
        if (s == null) return false;
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                return s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT);
            }
        } catch (Throwable ignored) {}
        return false;
    }

    /** 无障碍全局动作：锁屏（Android 9+） */
    public static void lockScreen() {
        IslandAccessibilityService s = sInstance;
        if (s == null) return;
        try {
            if (Build.VERSION.SDK_INT >= 28) {
                s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN);
            }
        } catch (Throwable ignored) {}
    }

    private void applyPosition() {
        if (lp == null || islandView == null) return;
        try {
            int sw = getResources().getDisplayMetrics().widthPixels;
            int sh = getResources().getDisplayMetrics().heightPixels;
            paintW = sw;
            paintH = Math.min(sh, (int) Math.ceil(dp(780)));
            lp.width = paintW; lp.height = paintH; lp.x = 0; lp.y = 0;
            islandView.setWindowWidth(paintW);
            wm.updateViewLayout(islandView, lp);
        } catch (Throwable ignored) {}
    }

    // ================= IslandView.WindowHost =================

    @Override public float getCutoutCenterX() { return cutCx; }
    @Override public float getCutoutTop() { return cutTop; }
    @Override public float getCutoutWidth() { return cutW; }
    @Override public float getCutoutHeight() { return cutH; }
    @Override public boolean hasCutout() { return hasCut; }
    @Override public int getStatusBarHeight() { return statusBarH; }

    @Override public void openNotificationShade() {
        try { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS); } catch (Throwable ignored) {}
    }

    @Override public void lockScreenAction() { lockScreen(); }

    @Override public boolean isKeyguardLocked() {
        try {
            android.app.KeyguardManager km = (android.app.KeyguardManager)
                    getSystemService(KEYGUARD_SERVICE);
            return km != null && km.isKeyguardLocked();
        } catch (Throwable t) { return false; }
    }

    @Override public boolean isScreenOn() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            return pm == null || pm.isInteractive();
        } catch (Throwable t) { return true; }
    }

    @Override
    public void onContentFrame(float left, float top, float w, float h) {
        if (tlp == null || touchView == null) return;
        int wi = Math.round(w);
        int hi = Math.round(h);
        // 不可见时把热区挪出屏幕，免得透明热区挡住点击
        int xi = wi > 0 ? Math.round(left) : -20;
        int yi = hi > 0 ? Math.round(top) : -20;
        if (wi <= 0) { wi = 1; hi = 1; }
        if (wi == tlp.width && hi == tlp.height && xi == tlp.x && yi == tlp.y) return;
        try {
            tlp.width = wi;
            tlp.height = hi;
            tlp.x = xi;
            tlp.y = yi;
            touchView.setOrigin(xi, yi);
            wm.updateViewLayout(touchView, tlp);
        } catch (Throwable ignored) {}
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }

    // ================= 系统事件 =================

    private void registerReceivers() {
        if (registered) return;
        registered = true;
        try {
            registerReceiver(batteryR, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            IntentFilter sf = new IntentFilter();
            sf.addAction(Intent.ACTION_SCREEN_ON);
            sf.addAction(Intent.ACTION_SCREEN_OFF);
            registerReceiver(screenR, sf);
            registerReceiver(headsetR, new IntentFilter(Intent.ACTION_HEADSET_PLUG));
            IntentFilter vf = new IntentFilter();
            vf.addAction("android.media.VOLUME_CHANGED_ACTION");
            vf.addAction(AudioManager.RINGER_MODE_CHANGED_ACTION);
            registerReceiver(volumeR, vf);
        } catch (Throwable t) {
            Log.w(TAG, "registerReceivers", t);
        }
        try {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b != null) onBattery(b);
        } catch (Throwable ignored) {}
    }

    private void unregisterReceivers() {
        if (!registered) return;
        registered = false;
        for (BroadcastReceiver r : new BroadcastReceiver[]{batteryR, screenR, headsetR, volumeR}) {
            try { unregisterReceiver(r); } catch (Throwable ignored) {}
        }
    }

    private final BroadcastReceiver batteryR = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { onBattery(i); }
    };

    private final BroadcastReceiver screenR = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try { if (islandView != null) islandView.onScreenChanged(); } catch (Throwable ignored) {}
        }
    };

    private final BroadcastReceiver headsetR = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                if (st.headsetEnabled() && Intent.ACTION_HEADSET_PLUG.equals(i.getAction())
                        && i.getIntExtra("state", 0) == 1) {
                    IslandActions.showTransient(IslandController.ST_HEADSET, 3000);
                }
            } catch (Throwable ignored) {}
        }
    };

    private final BroadcastReceiver volumeR = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                if (i == null || !st.volumeEnabled()) return;
                AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                if (am == null) return;
                int mode = am.getRingerMode();
                boolean changed = mode != IslandController.get().ringerMode;
                IslandController.get().ringerMode = mode;
                if ("android.media.VOLUME_CHANGED_ACTION".equals(i.getAction())) {
                    IslandController.get().volumeLevel = am.getStreamVolume(AudioManager.STREAM_MUSIC);
                    IslandController.get().volumeMax = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC);
                }
                if (changed) IslandActions.showTransient(IslandController.ST_VOLUME, 2200);
            } catch (Throwable ignored) {}
        }
    };

    /** 电量/温度提醒去重标记：每个阈值只在跨越时提醒一次 */
    private boolean alertedLow, alertedCrit, alertedHigh, alertedTemp;

    private void onBattery(Intent i) {
        try {
            IslandController ct = IslandController.get();
            int status = i.getIntExtra("status", -1);
            boolean nowCharging = status == android.os.BatteryManager.BATTERY_STATUS_CHARGING
                    || status == android.os.BatteryManager.BATTERY_STATUS_FULL;
            int level = i.getIntExtra("level", -1);
            int scale = i.getIntExtra("scale", 100);
            ct.batteryLevel = scale > 0 ? level * 100 / scale : level;
            int volt = i.getIntExtra("voltage", 0);
            int temp10 = i.getIntExtra("temperature", -1);
            int tempC = temp10 > 0 ? Math.round(temp10 / 10f) : -999;
            ct.batteryTempC = tempC;
            ct.fastCharge = nowCharging && volt >= 9000;
            checkBatteryAlerts(ct, ct.batteryLevel, nowCharging, tempC);
            if (st != null && !st.chargingEnabled()) return;
            if (nowCharging && !ct.charging) {
                IslandActions.beginCharging();
            } else if (!nowCharging && ct.charging) {
                IslandActions.endCharging();
            } else {
                ct.charging = nowCharging;
            }
        } catch (Throwable ignored) {}
    }

    /**
     * 内置电量与高温提醒：下降/上升跨越阈值各一次，高温需回落到 38°C 以下才解除。
     * 与 Battery Monitor 状态栏通知解耦（其通知仅用于读取温度/电压/电流详情）。
     */
    private void checkBatteryAlerts(IslandController ct, int level, boolean charging, int tempC) {
        if (st == null || level < 0 || level > 100 || st.inDndWindow()) return;
        if (st.batteryAlertEnabled()) {
            if (!charging) {
                if (level > st.lowBatteryPct()) { alertedLow = false; alertedCrit = false; }
                int crit = st.critBatteryPct();
                if (level <= crit && !alertedCrit) {
                    alertedCrit = true;
                    alertedLow = true;
                    IslandActions.showBatteryAlert(Loc.t(this, "电量即将耗尽"), level + "%", false);
                } else if (level <= st.lowBatteryPct() && !alertedLow) {
                    alertedLow = true;
                    IslandActions.showBatteryAlert(Loc.t(this, "电量偏低"), level + "%", false);
                }
            } else {
                if (level < st.highBatteryPct()) alertedHigh = false;
                if (level >= st.highBatteryPct() && !alertedHigh) {
                    alertedHigh = true;
                    IslandActions.showBatteryAlert(Loc.t(this, "电量已充足"), level + "%", false);
                }
            }
        }
        if (st.tempAlertEnabled() && tempC > 0) {
            int limit = charging ? st.tempChargingC() : st.tempIdleC();
            if (tempC < st.tempClearC()) alertedTemp = false;
            if (tempC >= limit && !alertedTemp) {
                alertedTemp = true;
                IslandActions.showBatteryAlert(Loc.t(this, "设备温度偏高"), tempC + "°C", true);
            }
        }
    }
}
