package com.szy.topcapsule;

import android.graphics.Bitmap;
import android.graphics.drawable.Icon;
import android.app.PendingIntent;
import android.app.Notification;
import android.os.SystemClock;

/**
 * 全局状态总线：媒体/通知/电池写入，悬浮层(IslandView) 读取渲染。同进程单例。
 */
public class IslandController {

    public static final int ST_NONE = 0;
    public static final int ST_MUSIC = 1;
    public static final int ST_CHARGING = 2;
    public static final int ST_TIMER = 3;
    public static final int ST_NOTIF = 4;
    public static final int ST_VOLUME = 5;
    public static final int ST_HEADSET = 6;
    public static final int ST_FLASHLIGHT = 7;
    public static final int ST_TIMER_DONE = 8;
    public static final int ST_QUICK = 9;
    public static final int ST_BATTERY_ALERT = 10;
    /** 蓝牙设备电量卡（点胶囊旁的黑色小球展开） */
    public static final int ST_BT = 11;
    /** 隐私指示卡（相机/麦克风使用中，点圆点展开） */
    public static final int ST_PRIVACY = 12;
    /** 第二路活动（右侧小圆球）：通知 / 计时 / 电量温度 */
    public volatile int secondaryState = ST_NONE;
    /** 悬浮层当前是否处于展开卡状态（快捷面板/电量卡等）：展开期间后台不得抢切状态 */
    public volatile boolean viewExpanded = false;
    public volatile long secondaryAt = 0L;
    /** 重要应用提醒强制显示胶囊的截止时间 */
    public volatile long importantUntil = 0L;

    public interface Host {
        void onStateChanged();
        void onFrameSize(int w, int h);
        /** 唤起外部应用后把展开卡片收回单行小胶囊 */
        void collapseCard();
        /** 重要应用到达时让胶囊左右轻抖一次 */
        void shakeCapsule();
    }

    private static volatile IslandController sInstance;

    public static IslandController get() {
        if (sInstance == null) {
            synchronized (IslandController.class) {
                if (sInstance == null) sInstance = new IslandController();
            }
        }
        return sInstance;
    }

    public volatile Host host;

    public volatile int state = ST_NONE;
    public volatile long stateUntil = 0L;

    /** 当前前台应用包名：用于按白名单/黑名单决定是否显示胶囊 */
    public volatile String foregroundPkg = null;

    // ---- 音乐 ----
    public volatile String trackTitle = null;
    /** 部分播放器把「歌名 | 当前歌词」写进标题，拆出的歌词单独存放 */
    public volatile String trackEmbeddedLyric = null;
    public volatile String trackArtist = null;
    public volatile String trackAlbum = null;
    public volatile Bitmap albumArt = null;
    public volatile int accentColor = 0xFF8E8E93;
    public volatile boolean playing = false;
    public volatile long songPosition = 0L;     // ms，采样值
    public volatile long positionStamp = 0L;    // 采样时刻(elapsedRealtime)
    public volatile float playbackSpeed = 1f;
    public volatile long songDuration = 0L;     // ms
    public volatile String appLabel = null;
    /** 当前媒体来源包名（用于显示应用图标、分应用外观） */
    public volatile String mediaPkg = null;
    /** 媒体通知上除播放控制外的自定义按钮（如网易云的收藏 / 桌面歌词） */
    public volatile Notification.Action[] mediaActions = null;
    /** 播放器未提供封面时，用主题色自动生成占位封面 */
    public volatile boolean artFromPlayer = false;
    /** 演示模式：无真实会话时推进进度 */
    public volatile boolean demoMode = false;
    public volatile long demoBasePos = 0L;
    public volatile long demoBaseStamp = 0L;

    // ---- 电池 ----
    public volatile int batteryLevel = -1;
    public volatile boolean charging = false;
    public volatile boolean fastCharge = false;
    /** 由 Battery Monitor 通知解析出的电量详情（温度/电压/电流等） */
    public volatile String batteryExtra = null;
    /** 系统 ACTION_BATTERY_CHANGED 读取的电池温度（°C，-999 表示不可用） */
    public volatile int batteryTempC = -999;
    /** 内置电量/温度提醒内容 */
    public volatile CharSequence batteryAlertTitle = null;
    public volatile CharSequence batteryAlertText = null;
    public volatile boolean batteryAlertHot = false;
    /** 刚插上电源的时刻：只有这一刻才自动弹开充电卡，之后保持折叠小胶囊 */
    public volatile long chargePeekAt = 0L;

    // ---- 计时器 ----
    public volatile long timerEndAt = 0L;
    public volatile long timerTotalMs = 0L;
    public volatile boolean timerRunning = false;
    public volatile boolean timerPaused = false;
    public volatile long timerPausedRemainMs = 0L;
    /** Tomato 番茄钟常驻通知解析出的倒计时与阶段（只读展示） */
    public volatile String tomatoRemain = null;
    public volatile String tomatoPhase = null;
    public volatile long tomatoAt = 0L;
    public volatile boolean tomatoRunning = false;

    // ---- 通知 ----
    public volatile CharSequence notifTitle = null;
    public volatile CharSequence notifText = null;
    public volatile Icon notifIcon = null;
    public volatile Bitmap notifLargeIcon = null;
    public volatile String notifApp = null;
    public volatile PendingIntent notifIntent = null;
    public volatile Notification.Action[] notifActions = null;
    /** 焦点通知（miui.focus.param）解析出的进度 0~100；-1 无 */
    public volatile int notifPercent = -1;
    /** 带输入框的动作索引（快捷回复）；-1 不可回复 */
    public volatile int notifReplyAction = -1;
    /** 图形化规则解析出的通知摘要；非空时替换通知卡正文 */
    public volatile String notifParsedSummary = null;
    /** 图形化规则解析出的速率；非空时显示在通知卡摘要行 */
    public volatile String notifSpeed = null;
    /** 下拉状态栏 / 通知栏是否展开（无障碍事件粗略感知） */
    public volatile boolean shadeOpen = false;
    /** 当前活跃（会弹胶囊的）通知数量：空闲小组件「未读数」用 */
    public volatile int unreadNotif = 0;
    public volatile int notifAccent = 0xFF0A84FF;
    /** 当前通知来自哪个包、何时到达（用于优先级与收起态回显） */
    public volatile String notifPkg = null;
    public volatile long notifAt = 0L;

    // ---- 音量/铃声 ----
    public volatile int ringerMode = 2;
    public volatile int volumeLevel = 0;
    public volatile int volumeMax = 15;

    // ---- 手电筒 ----
    public volatile boolean torchOn = false;

    public void setState(int s, long durationMs) {
        state = s;
        stateUntil = durationMs > 0 ? System.currentTimeMillis() + durationMs : 0L;
        notifyChanged();
    }

    public void notifyChanged() {
        Host h = host;
        if (h != null) h.onStateChanged();
    }

    /** 当前播放位置（含播放中的平滑推进） */
    public long estPosition() {
        long p = songPosition;
        if (playing && positionStamp > 0) {
            p += (long) ((SystemClock.elapsedRealtime() - positionStamp) * playbackSpeed);
        }
        if (songDuration > 0 && p > songDuration) p = songDuration;
        if (p < 0) p = 0;
        return p;
    }

    /** 冻结当前位置（暂停/拖动时使用） */
    public void freezePosition() {
        songPosition = estPosition();
        positionStamp = 0L;
    }
}
