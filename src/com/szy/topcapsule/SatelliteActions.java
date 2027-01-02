package com.szy.topcapsule;

/**
 * 卫星球手势动作分派（解耦第 8 步：纯策略，不依赖 View）。
 *
 * 单击 / 双击 / 长按各自可自定义；默认单击＝换位、双击＝无动作、长按＝打开对应展开卡。
 * 「打开对应展开卡」按卫星球内容自动映射：隐私 / 音乐 / 蓝牙电量 / 通知。
 */
public final class SatelliteActions {

    public static final int ACT_SWAP = 0;
    public static final int ACT_OPEN_CARD = 1;
    public static final int ACT_NONE = 2;
    public static final int ACT_QUICK = 3;
    public static final int ACT_LOCK = 4;

    public static final String[] NAMES = {
            "换位", "打开对应展开卡", "无动作", "快捷面板", "锁屏"
    };

    public interface Host {
        void swap();
        void openCard(int state);
        void openQuickPanel();
        void lockScreen();
    }

    private SatelliteActions() {}

    public static int clamp(int a) {
        return a < 0 || a >= NAMES.length ? ACT_SWAP : a;
    }

    public static void run(int act, int satelliteState, Host host) {
        if (host == null) return;
        switch (clamp(act)) {
            case ACT_SWAP: host.swap(); break;
            case ACT_OPEN_CARD: host.openCard(satelliteState); break;
            case ACT_QUICK: host.openQuickPanel(); break;
            case ACT_LOCK: host.lockScreen(); break;
            default: break;
        }
    }
}
