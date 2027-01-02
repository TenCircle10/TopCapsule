package com.szy.topcapsule;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 已连接蓝牙设备与电量。
 *
 * 口径参考 UniBattery 1.0.9（解包确认）：
 *  - 动作：android.bluetooth.device.action.BATTERY_LEVEL_CHANGED / ACL_CONNECTED / ACL_DISCONNECTED
 *          / BOND_STATE_CHANGED / NAME_CHANGED、android.bluetooth.adapter.action.STATE_CHANGED
 *  - 电量：Android 13+ 直接读 BluetoothDevice.getBatteryLevel()；旧系统缓存广播 extra
 *          （android.bluetooth.device.extra.BATTERY_LEVEL）
 *  - 权限：BLUETOOTH_CONNECT（Android 12+ 运行时），未授权时列表为空、小球不显示
 */
public final class BtDevices {

    /** 一台已连接的蓝牙设备：名称 / 电量(-1 未知) / 是否笔形设备 / 是否耳机类 */
    public static final class Dev {
        public final String name;
        public final int level;
        public final boolean pen;
        public final boolean headphone;
        Dev(String name, int level, boolean pen, boolean headphone) {
            this.name = name;
            this.level = level;
            this.pen = pen;
            this.headphone = headphone;
        }
    }

    private static final ArrayList<Dev> DEVICES = new ArrayList<>();
    private static final HashMap<String, Integer> LEVELS = new HashMap<>();
    private static BroadcastReceiver receiver = null;
    private static long lastRefresh = 0L;
    private static android.os.PowerManager power = null;
    /** 来自通知文本规则（如 UniBattery）的设备电量，90 秒后失效 */
    private static volatile List<Dev> external = null;
    private static volatile long externalAt = 0L;

    private BtDevices() {}

    /** 注册广播并拉起首次刷新；重复调用安全 */
    @SuppressLint("MissingPermission")
    public static synchronized void start(Context c) {
        if (receiver != null) return;
        final Context app = c.getApplicationContext();
        try { power = (android.os.PowerManager) app.getSystemService(Context.POWER_SERVICE); } catch (Throwable ignored) {}
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                String act = i.getAction();
                try {
                    if ("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED".equals(act)) {
                        BluetoothDevice d = i.getParcelableExtra("android.bluetooth.device.extra.DEVICE");
                        int lv = i.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1);
                        if (d != null && lv >= 0 && lv <= 100) LEVELS.put(d.getAddress(), lv);
                    }
                } catch (Throwable ignored) {}
                refresh(app);
            }
        };
        IntentFilter f = new IntentFilter();
        f.addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED");
        f.addAction("android.bluetooth.device.action.ACL_CONNECTED");
        f.addAction("android.bluetooth.device.action.ACL_DISCONNECTED");
        f.addAction("android.bluetooth.device.action.BOND_STATE_CHANGED");
        f.addAction("android.bluetooth.device.action.NAME_CHANGED");
        f.addAction("android.bluetooth.adapter.action.STATE_CHANGED");
        try { app.registerReceiver(receiver, f); } catch (Throwable t) { receiver = null; return; }
        refresh(app);
    }

    /** 注入通知文本规则解析出的设备电量（90 秒有效；空列表清除） */
    public static void setExternal(List<NotifTextRules.Pair> pairs) {
        if (pairs == null || pairs.isEmpty()) {
            external = null;
            externalAt = 0L;
            return;
        }
        ArrayList<Dev> out = new ArrayList<>();
        for (NotifTextRules.Pair p : pairs) {
            String n = p.name == null ? "" : p.name;
            out.add(new Dev(n, p.level,
                    n.contains("笔") || n.toLowerCase(java.util.Locale.ROOT).contains("pen")
                            || n.toLowerCase(java.util.Locale.ROOT).contains("stylus"),
                    n.contains("耳机") || n.toLowerCase(java.util.Locale.ROOT).contains("audio")
                            || n.toLowerCase(java.util.Locale.ROOT).contains("buds")));
        }
        external = out;
        externalAt = android.os.SystemClock.elapsedRealtime();
    }

    private static List<Dev> externalFresh() {
        List<Dev> e = external;
        return e != null && android.os.SystemClock.elapsedRealtime() - externalAt < 90_000L
                ? e : null;
    }

    /** 当前已连接设备列表（内部 5 秒节流刷新；通知规则数据优先） */
    public static synchronized List<Dev> devices() {
        List<Dev> e = externalFresh();
        if (e != null) return new ArrayList<>(e);
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRefresh > 5000L) refresh(null);
        return new ArrayList<>(DEVICES);
    }

    public static synchronized boolean hasAny() {
        if (externalFresh() != null) return true;
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRefresh > 5000L) refresh(null);
        return !DEVICES.isEmpty();
    }

    @SuppressWarnings({"deprecation", "unchecked"})
    @SuppressLint("MissingPermission")
    private static void refresh(Context c) {
        // 熄屏时不再主动枚举设备（省电）；广播仍会更新缓存，亮屏后第一次查询重新枚举
        if (power != null && !power.isInteractive()) {
            lastRefresh = android.os.SystemClock.elapsedRealtime();
            return;
        }
        lastRefresh = android.os.SystemClock.elapsedRealtime();
        ArrayList<Dev> out = new ArrayList<>();
        try {
            Context ctx = c;
            BluetoothManager bm = null;
            if (ctx != null) bm = (BluetoothManager) ctx.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter adapter = bm != null ? bm.getAdapter() : BluetoothAdapter.getDefaultAdapter();
            if (adapter != null && adapter.getState() == BluetoothAdapter.STATE_ON) {
                Set<BluetoothDevice> connected = new HashSet<>();
                int[] profiles = {
                        BluetoothProfile.GATT, BluetoothProfile.GATT_SERVER,
                        BluetoothProfile.HEADSET, BluetoothProfile.A2DP,
                        19 /* HID_DEVICE（API 28+，旧系统常量缺失时走 catch） */
                };
                for (int pf : profiles) {
                    try {
                        for (BluetoothDevice d : bm.getConnectedDevices(pf)) connected.add(d);
                    } catch (Throwable ignored) {}
                }
                for (BluetoothDevice d : connected) {
                    String name = "";
                    try { name = d.getName() != null ? d.getName() : ""; } catch (Throwable ignored) {}
                    if (name.isEmpty()) {
                        try {
                            String addr = d.getAddress();
                            name = addr != null && addr.length() > 5 ? addr.substring(addr.length() - 5) : "蓝牙设备";
                        } catch (Throwable ignored) { name = "蓝牙设备"; }
                    }
                    int level = -1;
                    try {
                        // API 33+ 公开方法；部分平台的 android.jar 未导出，统一走反射
                        if (Build.VERSION.SDK_INT >= 33) {
                            Object v = BluetoothDevice.class.getMethod("getBatteryLevel").invoke(d);
                            if (v instanceof Integer) level = (Integer) v;
                        }
                    } catch (Throwable ignored) {}
                    if (level < 0) {
                        try {
                            Integer cached = LEVELS.get(d.getAddress());
                            level = cached != null ? cached : -1;
                        } catch (Throwable ignored) {}
                    }
                    boolean pen = false, headphone = false;
                    try {
                        String lower = name.toLowerCase(java.util.Locale.ROOT);
                        if (lower.contains("pen") || lower.contains("stylus") || lower.contains("pencil")
                                || name.contains("笔") || name.contains("触控")) pen = true;
                        BluetoothClass bc = d.getBluetoothClass();
                        int major = bc != null ? bc.getMajorDeviceClass() : 0;
                        if (major == BluetoothClass.Device.Major.AUDIO_VIDEO) headphone = true;
                        if (!headphone && (lower.contains("headphone") || lower.contains("headset")
                                || lower.contains("buds") || lower.contains("airpod")
                                || lower.contains("ear") || name.contains("耳机"))) headphone = true;
                    } catch (Throwable ignored) {}
                    out.add(new Dev(name, level, pen, headphone));
                }
            }
        } catch (Throwable ignored) {}
        synchronized (BtDevices.class) {
            DEVICES.clear();
            DEVICES.addAll(out);
        }
    }
}
