package com.szy.topcapsule;

import android.app.Notification;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.SystemClock;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.Log;
import android.view.Choreographer;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * 顶栏胶囊渲染视图：全 Canvas 绘制，弹簧物理驱动形变。
 *
 * 设计要点
 *  - 所有文本走 fontMetrics 居中基线，不再用 "+4dp" 之类的手工偏移，杜绝字偏移；
 *  - 收起态内容按“图标+文字”整组水平居中，而不是从胶囊左边缘起排；
 *  - 五种外观：深色 / 浅色 / 毛玻璃 / 跟随封面 / 液态玻璃；
 *  - 音乐卡片含封面、标题、歌手、可拖动进度条、标准三键控制。
 */
public class IslandView extends View implements IslandController.Host, SatelliteActions.Host {

    private static final String TAG = "TopCapsuleView";

    public interface WindowHost {
        float getCutoutCenterX();
        float getCutoutTop();
        float getCutoutWidth();
        float getCutoutHeight();
        boolean hasCutout();
        /** 内容热区（相对绘制窗口的坐标，绘制窗口原点恒为 0,0）。w<=0 表示当前不可交互 */
        void onContentFrame(float left, float top, float width, float height);
        /** 常驻胶囊上的下滑手势要还给系统：展开通知栏 */
        void openNotificationShade();
        boolean isScreenOn();
        boolean isKeyguardLocked();
        /** 无挖孔时贴住的状态栏高度（px） */
        int getStatusBarHeight();
        /** 无障碍全局动作：锁屏 */
        void lockScreenAction();
    }

    private static final int ICON_PLAY = 1, ICON_PAUSE = 2, ICON_PREV = 3, ICON_NEXT = 4,
            ICON_TORCH = 5, ICON_MOON = 6, ICON_LOCK = 12,
            ICON_SHOT = 13, ICON_SUN_PLUS = 14, ICON_SUN_MINUS = 15,
            ICON_HEART = 16, ICON_LYRICS = 17, ICON_TEMP = 18, ICON_ADB = 19;

    private final SettingsStore st;
    private final MotionEngine eng;
    private final IslandController ctl = IslandController.get();
    private final WindowHost whost;

    // ---- 弹簧 ----
    /** 水平中心弹簧：空闲小胶囊可贴近屏幕边缘，展开时平滑回到卡片不出界的位置 */
    private boolean xInit = false;

    private float pillTop;
    private float pillCx;
    /**
     * 绘制画布宽度。绘制窗口是「整屏宽 + 原点 0,0 + 尺寸永不变化」，
     * 所以这个值只在屏幕旋转/服务重建时改变，动画期间恒定不动。
     */
    private int winW = 0;
    private float curW, curH, curR;

    // ---- 绘制 ----
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final TextPaint tx = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path path2 = new Path();
    private final RectF rect = new RectF();
    private final RectF tmp = new RectF();

    // ---- 主题 ----
    private int theme = SettingsStore.THEME_DARK;
    private int colText = 0xFFF7F7F9;
    private int colSub = 0xFF9E9EA6;
    private int colTrack = 0x33FFFFFF;
    private int colBtn = 0x24FFFFFF;
    private int colBtnPressed = 0x3AFFFFFF;
    private int colHair = 0x16FFFFFF;
    private int colDanger = 0xFFFF6B61;
    /** 当前是否用封面铺底（决定按钮/副标题要不要加对比） */
    private boolean coverBgOn;
    private int accentUi = 0xFF0A84FF;

    private Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Paint hairPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int bgKey = 0;
    private float bgKeyH = -1f;

    private LinearGradient artGrad;
    private int artGradColor = 0;
    private int artGradW = 0, artGradH = 0;

    // ---- 字体 / 模糊 / 兜底封面 ----
    private Typeface tfNormal = Typeface.DEFAULT;
    private Typeface tfBold = Typeface.DEFAULT_BOLD;
    private final LruCache<String, Bitmap> lineCache = new LruCache<>(20);
    private Bitmap bgBlur;
    private int bgBlurKey = 0;
    /** 绘制窗口宽度。只在窗口创建/旋转时由 Service 设定，动画期间不再变化 */
    public void setWindowWidth(int w) { if (w > 0) winW = w; }

    private Bitmap baseArt;
    private boolean baseArtTried;
    /** 媒体来源应用图标（如网易云 / 音理音理 / 哔哩哔哩） */
    private String appIconPkg;
    private Bitmap appIconBmp;
    private int appIconErrPkg;
    private final RectF dstRect = new RectF();

    // ---- 手势 ----
    private boolean expanded = false;
    private boolean seekDrag;
    /** 本组手势已经用来拉通知栏，别再当点击处理 */
    /** 空闲时直接拖动胶囊调整位置 */
    /** 长按震动确认「已按住」后才允许拖动，避免普通点击被误判为位置调整 */
    private final Runnable armDragRun = new Runnable() {
        @Override public void run() {
            gs.dragArmed = true;
            ui.removeCallbacks(longPressRun);
            if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        }
    };
    private float dragBaseOffX, dragBaseOffY;
    /** 横向滑动手势：向内收起 / 隐藏胶囊，向外唤出 / 展开卡片 */
    /** 手指是否超过单击滑动阈值；超过后绝不再当单击处理 */
    private boolean swipeInward = false;
    /** 横滑跟手进度 0~1（有符号增量累计，反向滑直接回退，绝不会越过起点又缩成竖条） */
    /** 上一次 MOVE 的 X，用于计算有符号增量位移 */
    /** 跟手收拢到窄于阈值时的上浮渐隐进度 0~1 */
    /** 是否从胶囊两端起手：两端严格 1:1，中间侧先快追手再缓收 */
    /** 双胶囊：左槽恒为卫星球内容、右槽恒为主胶囊内容；dualSwapped 只交换两槽大小（左胶囊 / 右卫星球） */
    private boolean dualSwapped = false;
    private float dualLeftCx = 0f, dualRightCx = 0f, dualFullW = 0f;
    private float dualLeftW = 0f, dualRightW = 0f;
    private float dualDotD = dp(34f);
    /** 收起/展开动画进行中：直接由宽度 eng.wS 弹簧驱动卷轴开合，避免双弹簧叠加导致展不到目标宽度 */
    /** 手势状态：见 IslandGestures（解耦第 3 步） */
    private final IslandGestures gs = new IslandGestures();
    private boolean hideAnimating = false;
    private boolean collapseAnimating = false;
    /** 手势主轴锁定：1 横滑  2 上滑；上滑容许左右偏移，先触发的主轴胜出 */
    /** 上滑手势（独立设置项，与长按拖动/下拉展开/横滑互不冲突） */
    /** 收起态宽度目标：卡片向内收拢到此宽度后直接切回小胶囊，不再向外弹一下 */
    private float lastCollapsedW = 0f;
    /** 隐藏时「边往上走边渐隐」的进度 0~1，像退回状态栏 */
    private float riseOut = 0f;
    /** 重要应用抖动提醒：起始时刻与当前横向偏移 */
    private long shakeStart = -1L;
    private float shakeDx = 0f;
    /** 胶囊被横向向内滑动暂时收起隐藏时，只保留一个透明触摸热区等待向外滑动唤出 */
    private boolean swipeHidden = false;
    /** 单击已立即响应，紧接着的第二击用于双击动作 */
    private boolean tapSecondPending = false;
    private boolean lastTapCollapsed = false;
    private float seekFrac;
    private long lastTapTime = 0;
    private float lastTapX, lastTapY;
    private final Runnable singleTapRun = new Runnable() {
        @Override public void run() { lastTapTime = 0; doClickAction(); }
    };
    /** 控件按压回弹与整体挤压回弹（参考 ColorOS 柔性反馈 / HyperOS 触感协同） */
    private final RectF seekBar = new RectF();
    private final RectF hpArc = new RectF();
    private android.graphics.drawable.Drawable icHeadphones, icPencil, icBluetooth;
    private long netStamp = 0L, netLastRx = -1L, netLastTx = -1L;
    /** 收起态波形振幅系数：播放→暂停时缓慢滑平，不瞬切 */
    private float waveAmp = 0.18f;
    /** 播放/暂停图标交叉淡入淡出系数：0=播放三角，1=暂停双竖条 */
    private float playMorph = 0f;
    private float playVel = 0f;
    /** 松手后仍沿用 pressS 平滑回弹的按钮索引，避免缩放瞬跳闪烁 */
    private int releasingIdx = -1;
    /** 按钮绘制专用临时矩形（绝不改写 Btn.b，否则按压时每帧叠加缩放会抽搐并污染命中区） */
    private final RectF btnDraw = new RectF();
    private final Path btnRipplePath = new Path();
    /** 胶囊按钮点击水波纹：当前按钮索引、触点坐标、起始时刻 */
    private int rippleIdx = -1;
    private float rippleX = 0f, rippleY = 0f;
    private long rippleStartMs = 0L;
    private static final long RIPPLE_MS = 380L;
    private long netRxBps = 0L, netTxBps = 0L;
    private int lastMinute = -1;
    private float privDotCx = 0f, privDotCy = 0f, privDotD = 0f;
    private boolean privDotVisible = false;
    /** 卫星球当前内容：1 隐私绿点 / 2 音乐封面 / 3 蓝牙电量 / 4 传输中 / 5 第二路活动 / 6 空闲 / 7 圆点 */
    private static final int SAT_NONE = 0, SAT_PRIVACY = 1, SAT_MUSIC = 2,
            SAT_BT = 3, SAT_SYNC = 4, SAT_SECONDARY = 5, SAT_IDLE = 6, SAT_DOT = 7;
    private int satKind = SAT_NONE;
    /** 上一帧是否存在副槽内容：用于快速消失/重现时复位换位状态 */
    private boolean dualContentOn = false;
    /** 卫星球消失淡出期间沿用的最后内容，避免淡出时突然变成圆点 */
    private int satStateCache = IslandController.ST_NONE;
    private String audioRouteName = null;
    private long audioRouteAt = 0L;
    private final RectF seekHit = new RectF();

    private long satLastTapTime = 0L;
    private float satLastTapX = 0f, satLastTapY = 0f;
    private int satTapState = IslandController.ST_NONE;
    private final Runnable satLongPressRun = new Runnable() {
        @Override public void run() {
            gs.longPressFired = true;
            runSatAction(st.satLong());
        }
    };
    private final Runnable satSingleTapRun = new Runnable() {
        @Override public void run() { satLastTapTime = 0; runSatAction(st.satClick()); }
    };
    private void runSatAction(int act) {
        SatelliteActions.run(act, satTapState, this);
    }

    @Override public void swap() { toggleDualSwap(); }
    @Override public void openCard(int state) { openSatelliteCard(state); }
    @Override public void openQuickPanel() { openQuick(); }
    @Override public void lockScreen() { IslandActions.lockScreen(); }

    /** 按卫星球内容打开对应展开卡 */
    private void openSatelliteCard(int state) {
        if (state == IslandController.ST_NONE) { openQuick(); return; }
        if (state == IslandController.ST_PRIVACY) openPrivacy();
        else if (state == IslandController.ST_BT) openBt();
        else {
            ctl.setState(state, 0);
            expand();
        }
    }

    private final Runnable longPressRun = new Runnable() {
        @Override public void run() {
            gs.longPressFired = true;
            if (!expanded) doLongAction();
        }
    };
    private final Runnable autoCollapseRun = new Runnable() {
        @Override public void run() { if (expanded) collapse(); }
    };

    private static class Btn {
        final RectF b = new RectF();
        final String label;
        final int icon;
        final Runnable act;
        final boolean accent;
        final boolean danger;
        /** 0=默认 1=主色 2=危险 3=白底黑字 4=无底 */
        int style = 0;
        Btn(String l, int i, Runnable a, boolean ac, boolean dg) {
            label = l; icon = i; act = a; accent = ac; danger = dg;
            style = ac ? 1 : (dg ? 2 : 0);
        }
    }
    private final List<Btn> btns = new ArrayList<>();

    private long frameClock = 0;
    private long clockBaseMs = 0L;
    private long startNs = 0, lastNs = 0;
    private boolean running = false;
    private long lastLayoutSig = 0;
    private int lastState = IslandController.ST_NONE;
    /** 用主线程 Handler 而不是 View.post：不会因为视图还没挂到窗口上就被压进 RunQueue */
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());

    public IslandView(Context c, WindowHost wh) {
        super(c);
        st = new SettingsStore(c);
        whost = wh;
        ctl.host = this;
        eng = new MotionEngine(st);
        setLayerType(LAYER_TYPE_HARDWARE, null);
        loadFont();
    }

    /** 跟手收拢到窄于此宽度时不再留竖条，改为上浮渐隐 */
    private float swipeFadeStart() {
        return Math.max(dp(46), (expanded ? lastCollapsedW : idleW()) * 0.45f);
    }

    private void loadFont() {
        tfNormal = Typeface.DEFAULT;
        tfBold = Typeface.DEFAULT_BOLD;
    }

    private float dp(double v) { return (float) (v * getResources().getDisplayMetrics().density); }

    /** 字号按用户缩放设置换算 */
    private float spx(float sp) { return dp(sp * st.fontScale()); }

    /** 当前界面语言对应的文案 */
    private String tr(String s) { return Loc.t(getContext(), s); }

    // ================= 动画循环 =================

    private void startLoop() {
        if (running) return;
        running = true;
        startNs = 0;
        lastNs = 0;
        // 不重置 frameClock：暂停/恢复时波形相位连续，避免「停止到播放会顿」
        Choreographer.getInstance().postFrameCallback(frameCb);
    }

    private void stopLoop() {
        if (!running) return;
        running = false;
        try { Choreographer.getInstance().removeFrameCallback(frameCb); } catch (Throwable ignored) {}
    }

    private final Choreographer.FrameCallback frameCb = new Choreographer.FrameCallback() {
        @Override public void doFrame(long ns) {
            if (!running) return;
            if (startNs == 0) {
                startNs = ns; lastNs = ns;
                clockBaseMs = frameClock;
            }
            double dt = (ns - lastNs) / 1e9;
            lastNs = ns;
            if (dt <= 0 || dt > 0.05) dt = 0.016;
            frameClock = clockBaseMs + (ns - startNs) / 1000000L;
            tick(dt);
            if (running) Choreographer.getInstance().postFrameCallback(this);
        }
    };

    private void tick(double dt) {
        eng.dualAbsorbS.setTarget(expanded && ctl.secondaryState != IslandController.ST_NONE ? 1f : 0f);
        // 卫星球出现 → 从胶囊左端「分化」出来（satBirthS 0→1）；消失 → 缩回胶囊（1→0）
        int kindNow = satelliteKind();
        boolean dualOn = kindNow != SAT_NONE;
        if (dualOn) {
            // 内容重新出现（含消失淡出未完成又重现）：复位换位，保证「分化」始终从左侧长出
            if (!dualContentOn) { dualSwapped = false; eng.dualSwapS.jumpTo(0f); }
            satKind = kindNow; satStateCache = satelliteState();
            eng.satBirthS.setTarget(1f);
        } else {
            ui.removeCallbacks(satSingleTapRun);
            ui.removeCallbacks(satLongPressRun);
            // 卫星球消失：若正处换位态，先平滑换回（左胶囊缩回卫星球、右球长回主胶囊），再缩回胶囊
            if (dualSwapped) { dualSwapped = false; eng.dualSwapS.retarget(0f, -0.35); }
            eng.satBirthS.setTarget(eng.dualSwapS.position <= 0.02f ? 0f : 1f);
        }
        dualContentOn = dualOn;
        boolean moving = eng.step(dt);
        if (rippleIdx >= 0) {
            if (!expanded || android.os.SystemClock.uptimeMillis() - rippleStartMs >= RIPPLE_MS) {
                rippleIdx = -1;
            } else moving = true;
        }
        float waveTarget = (ctl.playing || seekDrag) ? 1f : 0f;
        float waveK = 1f - (float) Math.exp(-dt / 0.22);
        waveAmp += (waveTarget - waveAmp) * waveK;
        if (Math.abs(waveTarget - waveAmp) > 0.004f) moving = true;
        else waveAmp = waveTarget;
        // 播放↔暂停：欠阻尼弹簧驱动，图标交叉淡入淡出并轻微过冲回弹（参考小米）
        float playTarget = ctl.playing ? 1f : 0f;
        float force = (playTarget - playMorph) * 260f - playVel * 22f;
        playVel += force * (float) dt;
        playMorph += playVel * (float) dt;
        if (Math.abs(playTarget - playMorph) > 0.004f || Math.abs(playVel) > 0.01f) moving = true;
        else { playMorph = playTarget; playVel = 0f; }
        if (releasingIdx >= 0 && Math.abs(eng.pressS.position - 1f) < 0.004f) releasingIdx = -1;
        // 隐私小绿点呼吸闪烁需要持续帧驱动
        if (st.privacyDots() && st.privacyPulse()
                && (PrivacyMonitor.micActive() || PrivacyMonitor.cameraActive())) moving = true;
        long shakeEl = shakeStart > 0 ? android.os.SystemClock.uptimeMillis() - shakeStart : -1L;
        if (shakeEl >= 0 && shakeEl < 420L) {
            double t = shakeEl / 420.0;
            shakeDx = (float) (Math.sin(t * Math.PI * 4) * dp(7) * (1f - t));
            moving = true;
        } else {
            shakeDx = 0f;
            shakeStart = -1L;
        }
        // 卷轴收拢到几乎为 0 时才切换逻辑状态，杜绝「中间一条细线」
        if (hideAnimating && eng.wS.position <= dp(8)) {
            // 关键：隐藏时不要 retargetAll（它会把宽度目标设回 idleW，导致「缩成一条→又扩到最大→淡出」）
            hideAnimating = false;
            swipeHidden = true;
            expanded = false;
            ctl.viewExpanded = false;   // 同步给后台：展开期间媒体刷新不抢切状态
            ui.removeCallbacks(autoCollapseRun);
            eng.wS.jumpTo(0f);
            // 画面已完全不可见，直接归零，避免隐藏后 eng.aS 空转及再次唤出时 alpha 错层
            eng.aS.jumpTo(0f);
            eng.cS.jumpTo(0f);
            startLoop();
        }
        if (collapseAnimating && eng.wS.position <= Math.max(dp(10), lastCollapsedW)) {
            collapseAnimating = false;
            collapse(false);
            startLoop();
        }

        int s = ctl.state;
        if (s != IslandController.ST_NONE && !expanded && ctl.stateUntil > 0
                && System.currentTimeMillis() > ctl.stateUntil && s != IslandController.ST_MUSIC
                && s != IslandController.ST_TIMER) {
            IslandActions.restoreBase();
            s = ctl.state;
            retargetAll();
        }

        curW = (float) eng.wS.position;
        curH = (float) eng.hS.position;
        curR = (float) eng.rS.position;
        // 收起到一定宽度后开始「边往上走边渐隐」，像退回上方状态栏
        // hideBase 仅用于日志诊断前的宽度基准，渐隐统一走 swipeFadeStart()
        float vanishW = dp(24);
        float fs = swipeFadeStart();
        float followW = (float) eng.wS.position * (gs.swipeActive ? Math.max(0.02f, 1f - gs.swipeProgress) : 1f);
        // 跟手与松手收拢共用同一条「上浮渐隐」曲线，切换瞬间 alpha / 上移量完全连续
        float shrinkW = hideAnimating ? (float) eng.wS.position : followW;
        float lift = (!expanded && (gs.swipeActive || hideAnimating))
                ? clamp01((fs - shrinkW) / Math.max(dp(1), fs - vanishW)) : 0f;
        gs.swipeFade = gs.swipeActive ? lift : 0f;
        riseOut = hideAnimating ? lift : 0f;
        pillTop = computePillTop() - dp(18) * lift;

        // 隐藏态向外滑唤出时，视图整体 alpha 也要跟手，否则 drawFrame 画出来也会被 View alpha 抹掉
        float viewAlpha = clamp01((float) eng.aS.position);
        if (hideAnimating || collapseAnimating) {
            viewAlpha = Math.min(viewAlpha, clamp01((float) eng.wS.position / dp(16)));
        }
        viewAlpha *= (1f - lift);
        setAlpha(viewAlpha);
        pillCx = (float) eng.xS.position;
        syncTouchArea();
        invalidate();

        // 液态玻璃：只要屏幕上有可见像素就持续驱动高光流动；息屏/隐藏/强度为 0 后自动停
        if (st.themeForApp(ctl.foregroundPkg) == SettingsStore.THEME_LIQUID
                && st.lgIntensity() > 0.001f
                && clamp01((float) eng.aS.position) > 0.02f
                && whost.isScreenOn()) moving = true;
        boolean live = (s == IslandController.ST_MUSIC && (ctl.playing || waveAmp > 0f)) || seekDrag;
        if (!moving && !live) {
            stopLoop();
            scheduleStaticRefresh(s);
        }
    }

    // ---- 窗口尺寸：仅在需要时更新，避免每帧 updateViewLayout ----
    private final Runnable staticRefresh = new Runnable() {
        @Override public void run() {
            if (!idleClockShowing()) return;
            sampleNet();
            java.util.Calendar cal = java.util.Calendar.getInstance();
            int minute = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE);
            if (minute != lastMinute) {
                lastMinute = minute;
                // 整点/分变化小跳一下（HyperOS 时钟的整点小跳）
                eng.bumpS.jumpTo(0.94f);
                eng.bumpS.retarget(1f, dp(60));
                startLoop();
            }
            invalidate();
            int s = ctl.state;
            if (s == IslandController.ST_TIMER && !ctl.timerPaused) ui.postDelayed(this, 500);
            if (s == IslandController.ST_TIMER_DONE) ui.postDelayed(this, 500);
            if (s == IslandController.ST_NONE && st.clockEnabled()) {
                ui.postDelayed(this, nextClockDelay());
            }
        }
    };

    /** 空闲时钟下一次刷新延迟：显示秒时对齐到下一秒，否则对齐到下一分钟 */
    private long nextClockDelay() {
        long now = System.currentTimeMillis();
        boolean fast = st.clockSeconds() || st.idleShowNet()
                || ((ctl.unreadNotif > 0 && st.idleShowUnread()) || st.idleShowAlarm()
                        || st.idleShowBattery());
        if (fast) return 1000L - (now % 1000L) + 30L;
        return 60000L - (now % 60000L) + 80L;
    }

    /** 面板/胶囊仍在显示、且状态没有切换时才继续刷新 */
    private boolean idleClockShowing() {
        return whost.isScreenOn() && !expanded
                && clamp01((float) eng.aS.position) > 0.01f && appAllowed();
    }

    private void scheduleStaticRefresh(int s) {
        if (s == IslandController.ST_TIMER || s == IslandController.ST_TIMER_DONE
                || (s == IslandController.ST_NONE && st.clockEnabled())
                || (s == IslandController.ST_MUSIC && !ctl.playing)) {
            ui.removeCallbacks(staticRefresh);
            long delay = 450;
            if (s == IslandController.ST_NONE && st.clockEnabled()) {
                delay = nextClockDelay();
            }
            ui.postDelayed(staticRefresh, delay);
        }
    }

    /** 垂直位置：有居中挖孔贴住挖孔，否则贴住状态栏下沿；offsetY 可为负 */
    private float computePillTop() {
        if (whost.hasCutout()) return whost.getCutoutTop() + dp(st.offsetY());
        float sb = whost.getStatusBarHeight() > 0 ? whost.getStatusBarHeight() : dp(24);
        return sb + dp(2) + dp(st.offsetY());
    }

    /**
     * 胶囊中心（绘制窗口坐标）：按目标内容宽度夹取，保证内容不出屏幕。
     * 空闲胶囊较窄，因此横向可移动范围明显更大；展开成卡片时由 eng.xS 弹簧平滑归位。
     */
    private float centerXFor(float contentW) {
        float base = winW > 0 ? winW : (getWidth() > 0 ? getWidth() : 1);
        float half = Math.max(1f, contentW) / 2f + dp(2);
        float anchor = base / 2f;
        if (whost.hasCutout()) {
            float cc = whost.getCutoutCenterX();
            if (cc > 0f && cc < base) anchor = cc;
        }
        float cx = anchor + dp(st.offsetX());
        if (base - half < half) return anchor;
        return Math.max(half, Math.min(base - half, cx));
    }

    /**
     * 只同步「触摸热区」，不再动窗口尺寸。
     *
     * 之前窗口跟着动画一层层缩小，而 WindowManager 应用新尺寸是异步的：
     * 那几帧 View 已经按新宽度重新居中、窗口却还在旧位置，
     * 内容在屏幕上整体左偏 (旧宽-新宽)/2，等窗口追上再弹回来 —— 这就是「收回往左弹」。
     *
     * 现在绘制窗口整屏宽、原点恒为 (0,0)、尺寸永不变化，胶囊永远画在 winW/2，
     * 中心在数学上就没有可移动的余地；尺寸变化只发生在完全透明的触摸层上，看不见。
     */
    private void syncTouchArea() {
        float alpha = clamp01((float) eng.aS.position);
        // 双胶囊：热区严格贴合当前两槽的实际边界（不再用整条胶囊宽度外扩）
        if (!expanded && dualFullW > 0f && (hasSatellite() || eng.satBirthS.position > 0.01f) && alpha > 0.06f) {
            float le = Math.min(dualLeftCx - dualLeftW / 2f, dualRightCx - dualRightW / 2f) - dp(12);
            float re = Math.max(dualLeftCx + dualLeftW / 2f, dualRightCx + dualRightW / 2f) + dp(12);
            float th = Math.max(curH + dp(32), dp(60));
            if (le >= re || !visibleTarget()) {
                whost.onContentFrame(0f, 0f, 0f, 0f);
                return;
            }
            whost.onContentFrame(le, pillTop - (th - curH) / 2f, re - le, th);
            return;
        }
        // 被横向滑动收起隐藏后：画面上完全不可见，但保留一个透明热区供「向外滑」唤出
        if (swipeHidden && !expanded) {
            if (!whost.isScreenOn() || !appAllowed()) {
                whost.onContentFrame(0f, 0f, 0f, 0f);
                return;
            }
            float base = winW > 0 ? winW : (getWidth() > 0 ? getWidth() : 1);
            float hs = st.heightScale();
            float zw = dp(180 * deviceWidthScale());
            float zh = dp(60);
            float cx = Math.max(zw / 2f, Math.min(base - zw / 2f, centerXFor(zw)));
            whost.onContentFrame(cx - zw / 2f, pillTop - dp(3), zw, zh);
            return;
        }
        boolean hit = alpha > 0.06f && visibleTarget();
        if (!hit) {
            whost.onContentFrame(0f, 0f, 0f, 0f);
            return;
        }
        // 触摸热区独立于视觉宽度：对标 HyperOS 160dp 触控宽度与 ≥48dp 可抓高度
        float tw = Math.max(curW + dp(40), dp(180));
        float th = Math.max(curH + dp(32), dp(60));
        whost.onContentFrame(pillCx - tw / 2f, pillTop - (th - curH) / 2f, tw, th);
    }

    private void retargetAll() {
        // 收拢/隐藏动画进行中不允许外部状态刷新改写弹簧目标：
        // 否则媒体每次回调都会把宽度目标拉回展开宽度，卡在「小条」后被弹回大条
        if (collapseAnimating || hideAnimating) return;
        int s = expanded && ctl.state == IslandController.ST_NONE ? IslandController.ST_QUICK : ctl.state;
        computeTargets(s);
    }

    private float idleW() {
        float sw = getResources().getDisplayMetrics().widthPixels;
        float hs = st.heightScale();
        float ds = deviceWidthScale();
        float base = whost.hasCutout()
                ? Math.max(whost.getCutoutWidth() + dp(20), dp(140) * ds)
                : dp(132) * ds;
        if (ctl.state == IslandController.ST_NONE && st.clockEnabled()) {
            // 根因修复：此前按「当前轮播文案」算宽度，轮播切到短文案时胶囊肉眼可见地缩窄。
            // 改为取所有启用小组件的最长文案宽度，整轮宽度恒定。
            base = Math.max(base, fitWidth(idleWidestLabel(), st.idleClockSp(), 20, 86, 260) * ds);
        }
        float w = Math.max(base * st.widthScale() * hs, dp(72) * hs);
        return Math.min(w, Math.max(dp(72), sw - dp(12)));
    }

    private float idleH() {
        float hs = st.heightScale();
        float base = whost.hasCutout() ? whost.getCutoutHeight() + dp(10) : dp(34);
        return Math.max(dp(30) * hs, Math.min(dp(40) * hs, base * hs));
    }

    /** 空闲轮播可能出现的最长文案（用于稳定胶囊宽度，不随轮播收缩） */
    private String idleWidestLabel() {
        String best = clockBaseLabel();
        String[] candidates = new String[]{
                "88 条未读",
                "闹钟 12:88",
                "电量 100%",
                "↑888.8M ↓888.8M"
        };
        if (st.idleShowUnread()) best = longest(best, candidates[0]);
        if (st.idleShowAlarm()) best = longest(best, candidates[1]);
        if (st.idleShowBattery()) best = longest(best, candidates[2]);
        if (st.idleShowNet()) best = longest(best, candidates[3]);
        return best;
    }

    private String longest(String a, String b) {
        return a == null ? b : (b != null && b.length() > a.length() ? b : a);
    }

    /** 每秒采样一次全局上下行速率（TrafficStats，本机流量） */
    private void sampleNet() {
        try {
            long rx = android.net.TrafficStats.getTotalRxBytes();
            long tx = android.net.TrafficStats.getTotalTxBytes();
            long now = android.os.SystemClock.elapsedRealtime();
            if (netLastRx >= 0 && netStamp > 0 && now > netStamp) {
                float dt = (now - netStamp) / 1000f;
                netRxBps = Math.max(0L, (long) ((rx - netLastRx) / dt));
                netTxBps = Math.max(0L, (long) ((tx - netLastTx) / dt));
            }
            netLastRx = rx; netLastTx = tx; netStamp = now;
        } catch (Throwable ignored) {}
    }

    private String fmtRate(long bps) {
        if (bps >= 1024 * 1024) return String.format(java.util.Locale.US, "%.1fM", bps / 1048576f);
        if (bps >= 1024) return String.format(java.util.Locale.US, "%.0fk", bps / 1024f);
        return String.valueOf(bps);
    }

    private String netSpeedLabel() {
        if (netStamp == 0L) sampleNet();
        if (netStamp == 0L) return null;
        return "\u2191" + fmtRate(netTxBps) + " \u2193" + fmtRate(netRxBps);
    }

    /** 空闲胶囊文字：时钟 + 可选小组件（未读/闹钟/电池/网速）按 5 秒轮播 */
    private String clockLabel() {
        java.util.List<String> items = new java.util.ArrayList<>();
        items.add(clockBaseLabel());
        if (ctl.unreadNotif > 0 && st.idleShowUnread())
            items.add(Loc.fmt(getContext(), "%d 条未读", ctl.unreadNotif));
        if (st.idleShowAlarm()) {
            try {
                android.app.AlarmManager am = (android.app.AlarmManager)
                        getContext().getSystemService(Context.ALARM_SERVICE);
                android.app.AlarmManager.AlarmClockInfo ac = am == null ? null : am.getNextAlarmClock();
                if (ac != null) {
                    items.add(tr("闹钟") + " " + new java.text.SimpleDateFormat(
                            st.clock12h() ? "h:mm a" : "HH:mm", Loc.locale(getContext()))
                            .format(new java.util.Date(ac.getTriggerTime())));
                }
            } catch (Throwable ignored) {}
        }
        if (st.idleShowBattery() && ctl.batteryLevel >= 0)
            items.add(tr("电量") + " " + ctl.batteryLevel + "%");
        if (st.idleShowNet()) {
            String s = netSpeedLabel();
            if (s != null) items.add(s);
        }
        if (items.size() <= 1) return items.get(0);
        int idx = (int) ((System.currentTimeMillis() / 5000L) % items.size());
        return items.get(idx);
    }

    private String clockBaseLabel() {
        java.util.Date now = new java.util.Date();
        java.util.Locale loc = Loc.locale(getContext());
        String tp = (st.clock12h() ? "h:mm a" : "HH:mm") + (st.clockSeconds() ? ":ss" : "");
        String t = new java.text.SimpleDateFormat(tp, loc).format(now);
        if (!st.clockDate()) return t;
        boolean en = Loc.isEn(getContext());
        String dp;
        switch (st.dateFormat()) {
            case 1:
                dp = new java.text.SimpleDateFormat(en ? "MMM d, EEE" : "M月d日 EEE", loc).format(now);
                break;
            case 2:
                dp = new java.text.SimpleDateFormat("yyyy-MM-dd", loc).format(now);
                break;
            case 3:
                dp = new java.text.SimpleDateFormat("M/d", loc).format(now);
                break;
            default:
                dp = new java.text.SimpleDateFormat("M/d EEE", loc).format(now);
                break;
        }
        return t + "  " + dp;
    }

    /** 按白名单/黑名单过滤当前前台应用 */
    private boolean appAllowed() {
        try { return !st.isCapsuleHiddenIn(ctl.foregroundPkg); }
        catch (Throwable t) { return true; }
    }

    /** 屏幕宽度（dp）：布局推导见 IslandLayout（解耦第 4 步），此处仅薄封装 */
    private float screenWdp() { return IslandLayout.screenWdp(getContext()); }
    private boolean isLandscape() { return IslandLayout.isLandscape(getContext()); }
    /** 相对 360dp 手机的设备宽度系数，限制在 0.9~1.8，避免平板显得过窄 */
    private float deviceWidthScale() { return IslandLayout.deviceWidthScale(getContext()); }
    /** 展开卡片基础宽度：竖屏随屏宽增长但封顶，横屏按较短边比例放宽 */
    private float panelBaseW() { return dp(IslandLayout.panelBaseW(getContext())); }
    private float scaled(float baseDp) {
        return Math.max(dp(IslandLayout.scaledDp(getContext(), st, baseDp)), dp(72));
    }

    private void computeTargets(int s) {
        float tw, th, tr;
        if (expanded) {
            float maxW = (winW > 0 ? winW : getResources().getDisplayMetrics().widthPixels) - dp(20);
            float ws = st.expandedWidthScale();
            float pb = panelBaseW();
            // 可让展开宽度与收起单行同宽；正常模式按独立展开宽度倍率并留出弹跳余量
            tw = st.expandedWidthSame() ? Math.min(idleW(), maxW - dp(8))
                    : Math.min(pb * ws, maxW - dp(8));
            switch (s) {
                case IslandController.ST_MUSIC:
                    tw = st.expandedWidthSame() ? tw : Math.min((pb + dp(18)) * ws, maxW - dp(8));
                    break;
                default: break;
            }
            th = dp(IslandLayout.expandedHeightDp(s, st));
            float maxH = getResources().getDisplayMetrics().heightPixels * 0.58f;
            if (th > maxH) th = maxH;
            tr = Math.min(Math.min(tw, th) * 0.5f, dp(30) * st.radiusScale());
        } else {
            float hs = st.heightScale();
            tw = idleW();
            th = idleH();
            switch (s) {
                case IslandController.ST_MUSIC: tw = Math.max(tw, scaled(186) * hs); th = Math.max(th, dp(42) * hs); break;
                case IslandController.ST_CHARGING: {
                    // 宽度跟着文字走，短文案不该撑出一条空荡荡的长胶囊
                    int lvl = ctl.batteryLevel;
                    String lbl = tr(ctl.fastCharge ? "快速充电" : "正在充电")
                            + (lvl >= 0 ? " " + lvl + "%" : "");
                    String extra = batteryCompact();
                    if (!extra.isEmpty()) lbl += " · " + extra;
                    tw = Math.max(tw, fitWidth(lbl, 12.5f, 14 + 7 + 16, 120, 260) * hs);
                    th = Math.max(th, dp(38) * hs);
                    break;
                }
                case IslandController.ST_TIMER:
                    tw = Math.max(tw, (ctl.tomatoRunning ? scaled(152) : scaled(122)) * hs);
                    th = Math.max(th, dp(38) * hs);
                    break;
                case IslandController.ST_NOTIF: {
                    String t = ctl.notifTitle == null ? tr("新通知") : ctl.notifTitle.toString();
                    tw = Math.max(tw, fitWidth(t, 12f, 20 + 8 + 18, 150, 286) * hs);
                    th = Math.max(th, dp(38) * hs);
                    break;
                }
                case IslandController.ST_VOLUME: tw = Math.max(tw, scaled(112) * hs); th = Math.max(th, dp(36) * hs); break;
                case IslandController.ST_HEADSET: tw = Math.max(tw, scaled(132) * hs); th = Math.max(th, dp(36) * hs); break;
                case IslandController.ST_FLASHLIGHT: tw = Math.max(tw, scaled(132) * hs); th = Math.max(th, dp(36) * hs); break;
                case IslandController.ST_TIMER_DONE: tw = Math.max(tw, scaled(126) * hs); th = Math.max(th, dp(38) * hs); break;
                case IslandController.ST_BATTERY_ALERT: {
                    String lbl = ctl.batteryAlertTitle == null ? tr("电量提醒") : ctl.batteryAlertTitle.toString();
                    String val = ctl.batteryAlertText == null ? "" : " " + ctl.batteryAlertText;
                    tw = Math.max(tw, fitWidth(lbl + val, 12.5f, 14 + 7 + 16, 120, 260) * hs);
                    th = Math.max(th, dp(38) * hs);
                    break;
                }
            }
            // 高度可到 1.6 倍，但宽度不能超出屏幕
            float maxW = (winW > 0 ? winW : getResources().getDisplayMetrics().widthPixels) - dp(10);
            tw = Math.min(tw, Math.max(dp(72), maxW));
            tr = th / 2f;
        }
        if (!expanded) lastCollapsedW = tw;
        eng.wS.setTarget(tw);
        eng.hS.setTarget(th);
        eng.rS.setTarget(tr);
        // 之前在这里补初速度制造“弹开感”，反而让宽度冲过头再回弹，看起来像抽动。
        // 现在交给近临界阻尼弹簧，起步就已经够快。
        eng.aS.setTarget(visibleTarget() ? 1f : 0f);
        eng.cS.setTarget(visibleTarget() && (s != IslandController.ST_NONE || expanded) ? 1f : 0f);
        eng.eS.setTarget(expanded ? 1f : 0f);
        float cxTarget = centerXFor(tw);
        if (!xInit) { eng.xS.jumpTo(cxTarget); xInit = true; } else { eng.xS.setTarget(cxTarget); }
        startLoop();
    }

    private boolean visibleTarget() {
        if (!whost.isScreenOn() || !appAllowed()) return false;
        if (!st.lockScreenShow() && whost.isKeyguardLocked()) return false;
        if (expanded) return true;
        if (swipeHidden) return false;
        boolean normal;
        if (ctl.importantUntil > System.currentTimeMillis()) normal = true;
        else if (ctl.state != IslandController.ST_NONE) normal = true;
        else normal = st.idleVisible() && st.idleInWindow();
        int shade = st.shadeMode();
        if (shade == 1 && ctl.shadeOpen) return false;      // 下拉时始终隐藏
        if (shade == 2 && ctl.shadeOpen) return !normal;    // 下拉时跟随显隐（反转）
        return normal;
    }

    // ================= Host =================

    @Override public void onStateChanged() {
        ui.post(new Runnable() { @Override public void run() {
            int s = ctl.state;
            boolean switched = s != lastState;
            // 刚插上电源：自动弹开一次充电卡；之后保持折叠的常驻小胶囊
            boolean chargePeek = s == IslandController.ST_CHARGING && switched
                    && ctl.charging
                    && System.currentTimeMillis() - ctl.chargePeekAt < 1500;
            // 换了一种卡片：内容先淡下去再随形变淡入，避免文字在旧尺寸里一闪
            if (switched && s != IslandController.ST_NONE && eng.cS.position > 0.4) eng.cS.jumpTo(0.4);
            lastState = s;
            retargetAll();
            if (chargePeek && !expanded && whost.isScreenOn()) {
                expand();
                ui.removeCallbacks(autoCollapseRun);
                ui.postDelayed(autoCollapseRun, 3600);
            }
        }});
    }

    @Override public void onFrameSize(int w, int h) { }

    @Override public void collapseCard() {
        ui.post(new Runnable() { @Override public void run() { if (expanded) collapse(); } });
    }

    @Override public void shakeCapsule() {
        ui.post(new Runnable() { @Override public void run() {
            shakeStart = android.os.SystemClock.uptimeMillis();
            startLoop();
            invalidate();
        }});
    }

    public void onScreenChanged() {
        if (!whost.isScreenOn()) {
            // 熄屏：彻底停止帧循环与静态定时刷新，不重绘、不轮询
            ui.removeCallbacks(staticRefresh);
            stopLoop();
            eng.aS.jumpTo(0f);
            invalidate();
            return;
        }
        retargetAll();
    }

    // ================= 主题 =================

    private void resolveTheme() {
        // 分应用外观：当前前台应用可覆盖主题与强调色，未设置时回退到全局；
        // 黑夜模式（跟随系统 / 夜间定时）在合并后生效，手动 OLED 优先级最高
        theme = st.applyAutoDark(st.themeForApp(ctl.foregroundPkg));
        switch (theme) {
            case SettingsStore.THEME_LIGHT:
                colText = 0xFF0B0B0F;
                colSub = 0xFF6E6E75;
                colTrack = 0x1F000000;
                colBtn = 0x0F000000;
                colBtnPressed = 0x1F000000;
                colHair = 0x1A000000;
                break;
            case SettingsStore.THEME_GLASS:
                colText = 0xFFFDFDFF;
                colSub = 0xFFC6CBD6;
                colTrack = 0x3DFFFFFF;
                colBtn = 0x30FFFFFF;
                colBtnPressed = 0x44FFFFFF;
                colHair = 0x2EFFFFFF;
                break;
            case SettingsStore.THEME_LIQUID:
                colText = 0xFFFFFFFF;
                colSub = 0xE6FFFFFF;
                colTrack = 0x40FFFFFF;
                colBtn = 0x38FFFFFF;
                colBtnPressed = 0x4DFFFFFF;
                colHair = 0x33FFFFFF;
                break;
            case SettingsStore.THEME_ART:
                colText = 0xFFFFFFFF;
                colSub = 0xCCFFFFFF;
                colTrack = 0x40FFFFFF;
                colBtn = 0x33FFFFFF;
                colBtnPressed = 0x4DFFFFFF;
                colHair = 0x33FFFFFF;
                break;
            default:
                colText = 0xFFF7F7F9;
                colSub = 0xFF9E9EA6;
                colTrack = 0x33FFFFFF;
                colBtn = 0x24FFFFFF;
                colBtnPressed = 0x3AFFFFFF;
                colHair = 0x16FFFFFF;
                break;
        }
        accentUi = st.accentForApp(ctl.foregroundPkg);
    }

    /** 胶囊底色（含渐变）。缓存 shader，按主题/主色/高度失效。 */
    private Bitmap coverBmp;
    private int coverBmpKey = -1;

    /** 深色用压暗版、浅色用去灰版；ambient=小胶囊用的模糊图 */
    private Bitmap coverBmpFor(boolean ambient) {
        int key = theme * 2 + (ambient ? 1 : 0);
        if (coverBmp != null && coverBmpKey == key) return coverBmp;
        int res;
        if (isLightTheme()) {
            // 浅色主题原先用的 ambient_light 已经洗成近白，再叠一层白蒙版就成了纯白块，
            // 这里改用保留色彩与笔触的模糊图，才和设置页预览里看到的一致。
            res = ambient ? R.drawable.cover_pill_light : R.drawable.base_cover_sq;
        } else {
            res = ambient ? R.drawable.cover_ambient : R.drawable.cover_bg_dark;
        }
        try {
            coverBmp = BitmapFactory.decodeResource(getResources(), res);
            coverBmpKey = key;
        } catch (Throwable t) {
            coverBmp = null;
        }
        return coverBmp;
    }

    /** 封面做底时，按钮与副标题需要更实的对比，否则糊在插画里 */
    private void tuneCoverContrast() {
        if (isLightTheme()) {
            colSub = 0xFF55555C;
            colBtn = 0x1C000000;
            colBtnPressed = 0x33000000;
        } else {
            colSub = 0xE8FFFFFF;
            colBtn = 0x3CFFFFFF;
            colBtnPressed = 0x55FFFFFF;
        }
    }

    /** 用内置封面铺底：裁切铺满 + 主题蒙版，让空岛也有画面感 */
    private void drawCoverBg(Canvas c, RectF r, float a, boolean expandedBg) {
        Bitmap bm = coverBmpFor(!expandedBg);
        if (bm == null) return;
        int save = c.save();
        c.clipPath(path);

        int bw = bm.getWidth(), bh = bm.getHeight();
        float sc = Math.max(r.width() / Math.max(1, bw), r.height() / Math.max(1, bh));
        int sw = Math.min(bw, Math.max(1, (int) (r.width() / sc)));
        int sh = Math.min(bh, Math.max(1, (int) (r.height() / sc)));
        int sx = (bw - sw) / 2;
        // 小胶囊取脸部附近（像一枚头像条），大卡片取上半身
        float anchor = expandedBg ? 0.14f : 0.26f;
        int sy = Math.max(0, Math.min(bh - sh, (int) ((bh - sh) * anchor)));

        dstRect.set(r);
        p.setShader(null);
        p.setFilterBitmap(true);
        p.setAlpha((int) (255 * a));
        c.drawBitmap(bm, new android.graphics.Rect(sx, sy, sx + sw, sy + sh), dstRect, p);
        p.setFilterBitmap(false);

        if (isLightTheme()) {
            // 浅色主题：只压一层薄薄的暖白，插画必须还看得见（80% 以上白会直接糊成白块）
            p.setShader(expandedBg
                    ? new LinearGradient(0, r.top, 0, r.bottom,
                    new int[]{0x14FFFFFF, 0x73FFFDFA}, null, Shader.TileMode.CLAMP)
                    : new LinearGradient(0, r.top, 0, r.bottom,
                    new int[]{0x1FFFFFFF, 0x66FFFDFA}, null, Shader.TileMode.CLAMP));
        } else {
            p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                    expandedBg ? new int[]{0x26000000, 0x8C05030A}
                            : new int[]{0x14000000, 0x7A05030A}, null, Shader.TileMode.CLAMP));
        }
        p.setAlpha((int) (255 * a));
        c.drawRect(dstRect, p);
        p.setShader(null);
        p.setAlpha(255);
        c.restoreToCount(save);
    }

    private void ensureBg(float hh) {
        int accent = ctl.accentColor;
        int key = (theme << 24) ^ (accent & 0xFFFFFF) ^ (ctl.state << 4);
        if (bgPaint.getShader() != null && key == bgKey && Math.abs(hh - bgKeyH) < 1f) return;
        bgKey = key;
        bgKeyH = hh;
        float top = pillTop, bottom = pillTop + Math.max(1f, hh);
        int fillTop = IslandStyle.fillTop(theme, accent);
        int fillBot = IslandStyle.fillBottom(theme, accent);
        bgPaint.setShader(null);
        if (IslandStyle.isSolid(theme)) {
            bgPaint.setColor(fillTop);
        } else {
            bgPaint.setShader(new LinearGradient(0, top, 0, bottom,
                    new int[]{fillTop, fillBot}, null, Shader.TileMode.CLAMP));
        }
    }

    private static int mix(int a, int b, float t) {
        t = clamp01(t);
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000 | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    private static float clamp01(float v) { return v < 0 ? 0 : (v > 1 ? 1 : v); }

    private boolean isLightTheme() { return theme == SettingsStore.THEME_LIGHT; }

    /** 音乐卡上的前景色：浅色主题用近黑，其余用白 */
    private int onMusic() { return isLightTheme() ? 0xFF15111A : 0xFFFFFFFF; }

    // ================= 文本 =================

    private float baselined(float centerY, float sp) {
        tx.setTextSize(spx(sp));
        Paint.FontMetrics fm = tx.getFontMetrics();
        return centerY - (fm.ascent + fm.descent) / 2f;
    }

    /** 填充：保留颜色自带透明度（轨道 0x33FFFFFF 这类不会被压成纯白） */
    private void setFill(int color, float a) {
        p.setColor(color);
        p.setAlpha((int) (Color.alpha(color) * clamp01(a)));
    }

    private void text(Canvas c, CharSequence s, float x, float centerY, float sp, int color,
                      boolean bold, Paint.Align align, float alpha, float maxW) {
        if (s == null) s = "";
        tx.setTextSize(spx(sp));
        tx.setTypeface(bold ? tfBold : tfNormal);
        tx.setColor(color);
        tx.setAlpha((int) (255 * clamp01(alpha)));
        tx.setTextAlign(align);
        CharSequence out = maxW > 0 ? TextUtils.ellipsize(s, tx, maxW, TextUtils.TruncateAt.END) : s;
        c.drawText(out.toString(), x, baselined(centerY, sp), tx);
    }

    private float widthOf(CharSequence s, float sp, boolean bold) {
        tx.setTextSize(spx(sp));
        tx.setTypeface(bold ? tfBold : tfNormal);
        return tx.measureText(s == null ? "" : s.toString());
    }

    /** 按文字实际宽度算出胶囊宽度，夹在 [minDp, maxDp] 之间（边距跟随用户的宽度缩放） */
    private float fitWidth(String label, float sp, float extraDp, float minDp, float maxDp) {
        float scale = st.widthScale();
        float need = dp(extraDp) * scale + widthOf(label, sp, true);
        return Math.max(dp(minDp) * scale, Math.min(dp(maxDp) * scale, need));
    }

    // ================= 绘制 =================

    private int drawErrors = 0;

    @Override protected void onDraw(Canvas canvas) {
        // 任何绘制异常都只记录、不向系统抛出：无障碍服务进程绝不能因一帧画面反复崩溃
        try {
            if (Math.abs(shakeDx) > 0.01f) {
                canvas.save();
                canvas.translate(shakeDx, 0f);
                drawFrame(canvas);
                canvas.restore();
            } else drawFrame(canvas);
        } catch (Throwable t) {
            drawErrors++;
            Log.e(TAG, "onDraw failed", t);
            Diag.log(TAG, "onDraw failed #" + drawErrors, t);
            if (drawErrors >= 3) stopLoop();
        }
    }

    private void drawFrame(Canvas canvas) {
        if (!appAllowed()) return;   // 黑名单应用立即隐藏，不等弹簧淡出
        if (!expanded && (hasSatellite() || eng.satBirthS.position > 0.01f)) {
            drawDualIslands(canvas);
            return;
        }
        float overall = clamp01((float) eng.aS.position);
        if (hideAnimating || collapseAnimating) {
            overall = Math.min(overall, clamp01((float) eng.wS.position / dp(16)));
        }
        if (overall <= 0.004f) return;
        int s = ctl.state;
        if (expanded && s == IslandController.ST_NONE) s = IslandController.ST_QUICK;
        drawOneIsland(canvas, s, overall, curW, pillCx);
    }

    /**
     * 双胶囊布局（全程连续形变）：
     *  - 左槽恒为卫星球内容、右槽恒为主胶囊内容；dualSwapped 只交换两槽大小（左胶囊 / 右卫星球）。
     *  - 出现/消失走 eng.satBirthS：卫星球从胶囊左端背后「分化」出来，收回时缩回胶囊里。
     *  - 换位走 eng.dualSwapS：两槽宽度同步横向形变（圆 ↔ 胶囊），球图标与胶囊内容交叉淡化。
     *  - 光学居中偏移随换位角余弦连续过渡，不再在 0.5 处瞬跳。
     *  - 卫星球直径严格等于胶囊当前渲染高度，不额外放大。
     */
    private void drawDualIslands(Canvas canvas) {
        resolveTheme();
        float shrink = gs.swipeActive ? Math.max(0.02f, 1f - gs.swipeProgress) : 1f;
        float fullW = Math.max(idleW(), curW) * shrink;
        float squish = gs.swipeActive ? 1f + 0.12f * gs.swipeProgress * (1f - 0.35f * gs.swipeProgress) : 1f;
        float bs = clamp01((float) eng.bumpS.position);
        float hVis = curH * squish * Math.max(0.85f, bs);
        float ballD = hVis;                       // 直径与胶囊渲染高度完全一致
        float gap = dp(8) * shrink;
        float b = clamp01((float) eng.satBirthS.position);
        float p = clamp01((float) eng.dualSwapS.position);
        // 光学居中：胶囊视觉更重，整组朝「卫星球所在一侧」偏移；方向随换位连续翻转
        float bias = -dp(st.opticalBiasDp()) * b * (float) Math.cos(Math.PI * p);
        float total = fullW + b * (ballD + gap);
        float anchor = centerXFor(total) + bias;
        float wl = ballD + (fullW - ballD) * p;
        float wr = fullW + (ballD - fullW) * p;
        float cxl = anchor - total / 2f + ballD / 2f;
        float cxr = anchor + total / 2f - fullW / 2f;
        dualLeftCx = cxl; dualRightCx = cxr; dualFullW = fullW;
        dualDotD = ballD;
        dualLeftW = b < 0.999f ? Math.max(dp(2f), ballD * b) : wl;
        dualRightW = wr;
        float overall = clamp01((float) eng.aS.position);
        if (overall <= 0.004f) return;
        float cy = pillTop + hVis / 2f;
        int kindNow = satelliteKind();
        int leftKind = kindNow != SAT_NONE ? kindNow : satKind;
        int leftState = kindNow != SAT_NONE ? satelliteState() : satStateCache;
        if (leftKind == SAT_NONE) { leftKind = SAT_DOT; leftState = IslandController.ST_NONE; }

        // 分化 / 收回阶段：左小球从胶囊左端背后长出，主胶囊在右；完全收回后由单胶囊接管
        if (b < 0.999f) {
            if (b > 0.001f) {
                drawSatelliteOrb(canvas, cxl, cy, Math.max(dp(2f), ballD * b),
                        leftKind, overall * clamp01(b * 1.6f));
            }
            drawOneIslandSaved(canvas, ctl.state, overall, 1f, fullW, cxr);
            return;
        }
        int rightKind = orbKindForState(ctl.state);
        if (p < 0.001f) {
            drawSatelliteOrb(canvas, cxl, cy, ballD, leftKind, overall);
            drawOneIslandSaved(canvas, ctl.state, overall, 1f, fullW, cxr);
        } else if (p > 0.999f) {
            drawOneIslandSaved(canvas, leftState, overall, 1f, fullW, cxl);
            drawSatelliteOrb(canvas, cxr, cy, ballD, rightKind, overall);
        } else {
            drawMorphSlot(canvas, cxl, wl, leftState, leftKind, overall, ballD, fullW, cy);
            drawMorphSlot(canvas, cxr, wr, ctl.state, rightKind, overall, ballD, fullW, cy);
        }
    }

    /** 主胶囊内容缩成卫星球时对应的图标类型 */
    private int orbKindForState(int state) {
        if (state == IslandController.ST_MUSIC) return SAT_MUSIC;
        if (state == IslandController.ST_BT) return SAT_BT;
        if (state == IslandController.ST_PRIVACY) return SAT_PRIVACY;
        if (state == IslandController.ST_NONE) return SAT_IDLE;
        if (state == IslandController.ST_NOTIF) return SAT_SYNC;
        return SAT_DOT;
    }

    /** 换位中间态：槽宽在球径与胶囊宽之间连续形变，球图标与胶囊内容交叉淡入淡出 */
    private void drawMorphSlot(Canvas canvas, float cx, float w, int state, int kind,
                               float overall, float ballD, float fullW, float cy) {
        float n = clamp01((w - ballD) / Math.max(1f, fullW - ballD));
        float capA = smooth01((n - 0.22f) / 0.5f);
        drawOneIslandSaved(canvas, state, overall, capA, w, cx);
        if (capA < 0.999f) {
            int save = canvas.save();
            float rr = ballD / 2f;
            canvas.clipRect(cx - rr, cy - rr, cx + rr, cy + rr);
            drawOrbGlyph(canvas, cx, cy, ballD, kind, overall * (1f - capA));
            canvas.restoreToCount(save);
        }
    }

    private static float smooth01(float x) {
        float t = clamp01(x);
        return t * t * (3f - 2f * t);
    }

    /** 调用单胶囊绘制但保存/恢复共享布局字段，避免双槽互相覆盖 curW / pillCx */
    private void drawOneIslandSaved(Canvas canvas, int s, float overall, float contentA, float w, float cx) {
        float saveW = curW, saveCx = pillCx;
        drawOneIsland(canvas, s, overall, contentA, w, cx);
        curW = saveW; pillCx = saveCx;
    }

    private void drawPrivDot(Canvas c, float cx, float cy, float d, int color, float a) {
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setAlpha((int) (245 * a));
        c.drawCircle(cx, cy, d / 2f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, dp(0.8f)));
        p.setColor(0x55FFFFFF);
        p.setAlpha((int) (200 * a));
        c.drawCircle(cx, cy, d / 2f, p);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
    }

    /** 隐私卡：说明当前麦克风 / 相机使用状态 */
    private void drawPrivacyCard(Canvas c, float left, float top, float w, float h, float a) {
        float pad = dp(18);
        drawCardBg(c, left, top, w, h, a);
        drawChevron(c, left + pad + dp(5), top + dp(27), dp(7f), colText, a * 0.7f);
        text(c, tr("隐私"), left + pad + dp(20), top + dp(27), 9.5f, colText,
                false, Paint.Align.LEFT, a * 0.72f, w - 2 * pad - dp(40));
        Btn close = mkBtn(left + pad - dp(6), top + dp(12), dp(64), dp(30), "", 0,
                new Runnable() { public void run() { collapse(); } }, false);
        close.style = 4;
        btns.add(close);

        float y = top + dp(62);
        boolean mic = PrivacyMonitor.micActive();
        boolean cam = PrivacyMonitor.cameraActive();

        drawPrivDot(c, left + pad + dp(8), y, dp(12), 0xFF34C759, a);
        text(c, tr("麦克风"), left + pad + dp(26), y, 13f, colText, true, Paint.Align.LEFT, a, w / 2f - dp(30));
        if (mic) {
            StringBuilder sb = new StringBuilder();
            for (String pkg : PrivacyMonitor.micPackages()) {
                String lbl = pkg;
                try {
                    android.content.pm.ApplicationInfo ai = getContext().getPackageManager()
                            .getApplicationInfo(pkg, 0);
                    lbl = getContext().getPackageManager().getApplicationLabel(ai).toString();
                } catch (Throwable ignored) {}
                if (sb.length() > 0) sb.append("\u3001");
                sb.append(lbl);
            }
            text(c, sb.length() > 0 ? Loc.fmt(getContext(), "使用中：%s", sb.toString()) : tr("使用中"),
                    left + w / 2f, y, 10.5f, colSub, false, Paint.Align.RIGHT, a, w / 2f - dp(28));
        } else {
            text(c, tr("空闲"), left + w / 2f, y, 10.5f, colSub, false, Paint.Align.RIGHT, a, w / 2f - dp(28));
        }

        y = top + dp(96);
        drawPrivDot(c, left + pad + dp(8), y, dp(12), 0xFFFFB300, a);
        text(c, tr("相机"), left + pad + dp(26), y, 13f, colText, true, Paint.Align.LEFT, a, w / 2f - dp(30));
        text(c, cam ? tr("使用中") : tr("空闲"), left + w / 2f, y, 10.5f, colSub,
                false, Paint.Align.RIGHT, a, w / 2f - dp(28));

        text(c, tr("位置无公开接口，系统指示灯为准"), left + w / 2f, top + h - dp(20), 9f, colSub,
                false, Paint.Align.CENTER, a, w - 2 * pad);
    }

    private void openPrivacy() {
        eng.beginOpen();
        IslandActions.cancelTransientRestore();
        expanded = true;
        ctl.setState(IslandController.ST_PRIVACY, 0);
        retargetAll();
        startLoop();
    }

    /** 当前是否存在可见卫星球（优先级见 satelliteKind，且已与主胶囊去重） */
    private boolean hasSatellite() { return satelliteKind() != SAT_NONE; }

    /** 主胶囊当前是否正在显示音乐（用于卫星球去重，避免胶囊与卫星球同为音乐） */
    private boolean mainShowsMusic() {
        if (ctl.state == IslandController.ST_MUSIC) return true;
        if (ctl.state == IslandController.ST_NONE) {
            boolean recent = ctl.notifTitle != null && st.notifEnabled() && appAllowed()
                    && System.currentTimeMillis() - ctl.notifAt < 12000L;
            return !recent && ctl.playing && ctl.trackTitle != null;
        }
        return false;
    }

    /**
     * 卫星球内容优先级：隐私绿点 > 第二路活动（通知/计时）> 音乐封面 > 蓝牙电量 > Syncthing 传输。
     * 主胶囊已经显示同源内容时跳过该候选；总开关 satEnabled 关闭时一律不显示。
     */
    private int satelliteKind() {
        if (!st.satEnabled()) return SAT_NONE;
        if (st.privacyDots() && (PrivacyMonitor.micActive() || PrivacyMonitor.cameraActive()))
            return SAT_PRIVACY;
        if (ctl.secondaryState != IslandController.ST_NONE && ctl.state == IslandController.ST_MUSIC)
            return SAT_SECONDARY;
        if (st.satMusic() && ctl.playing && ctl.trackTitle != null && !mainShowsMusic())
            return SAT_MUSIC;
        if (st.satBt() && BtDevices.hasAny() && ctl.state != IslandController.ST_BT)
            return SAT_BT;
        if (st.satSync() && "com.github.catfriend1.syncthingandroid".equals(ctl.notifPkg)
                && System.currentTimeMillis() - ctl.notifAt < 10000L
                && ctl.state != IslandController.ST_NOTIF)
            return SAT_SYNC;
        return SAT_NONE;
    }

    private int satelliteState() {
        switch (satelliteKind()) {
            case SAT_PRIVACY:   return IslandController.ST_PRIVACY;
            case SAT_SECONDARY: return ctl.secondaryState;
            case SAT_MUSIC:     return IslandController.ST_MUSIC;
            case SAT_BT:        return IslandController.ST_BT;
            case SAT_SYNC:      return IslandController.ST_NOTIF;
            default:            return IslandController.ST_NONE;
        }
    }

    /** 卫星球：底色跟随主题材质（IslandStyle），内容按 kind 绘制；直径严格等于胶囊渲染高度 */
    private void drawSatelliteOrb(Canvas c, float cx, float cy, float d, int kind, float overall) {
        if (d <= 1f || overall <= 0.004f) return;
        drawOrbSurface(c, cx, cy, d, overall);
        drawOrbGlyph(c, cx, cy, d, kind, overall);
    }

    /** 圆底材质：与胶囊底共用 IslandStyle 色板 + 同一套毛玻璃 / 液态玻璃绘制函数 */
    private void drawOrbSurface(Canvas c, float cx, float cy, float d, float overall) {
        float r = d / 2f;
        tmp.set(cx - r, cy - r, cx + r, cy + r);
        path.reset();
        path.addCircle(cx, cy, r, Path.Direction.CW);
        float saveR = curR;
        curR = r;
        float alpha = clamp01(overall) * clamp01(st.bgAlpha());
        int top = IslandStyle.fillTop(theme, ctl.accentColor);
        int bot = IslandStyle.fillBottom(theme, ctl.accentColor);
        bgPaint.setShader(null);
        if (IslandStyle.isSolid(theme)) {
            bgPaint.setColor(top);
        } else {
            bgPaint.setShader(new LinearGradient(0, cy - r, 0, cy + r,
                    new int[]{top, bot}, null, Shader.TileMode.CLAMP));
        }
        bgPaint.setAlpha((int) (255 * alpha));
        c.drawPath(path, bgPaint);
        bgPaint.setShader(null);
        bgPaint.setAlpha(255);

        int glass = IslandStyle.glassOf(theme);
        if (glass == SettingsStore.THEME_GLASS) drawGlassSheen(c, tmp, overall);
        else if (glass == SettingsStore.THEME_LIQUID) drawLiquidGlass(c, tmp, overall);

        hairPaint.setStyle(Paint.Style.STROKE);
        hairPaint.setStrokeWidth(Math.max(1f, dp(theme == SettingsStore.THEME_LIGHT ? 0.8f : 1.0f)));
        hairPaint.setColor(colHair);
        hairPaint.setAlpha((int) (Color.alpha(colHair) * clamp01(overall)));
        c.drawPath(path, hairPaint);
        hairPaint.setStyle(Paint.Style.FILL);
        curR = saveR;
    }

    /** 球内图标内容（不含底） */
    private void drawOrbGlyph(Canvas c, float cx, float cy, float d, int kind, float overall) {
        if (kind == SAT_PRIVACY) {
            float pulse = 1f;
            if (st.privacyPulse()) {
                float sv = (float) (0.5 + 0.5 * Math.sin(frameClock / 1000.0 * 3.2));
                pulse = 0.86f + 0.22f * sv;
                overall *= (0.68f + 0.32f * sv);
            }
            drawPrivDot(c, cx, cy, d * 0.34f * pulse, 0xFF34C759, overall);
        } else if (kind == SAT_MUSIC) {
            Bitmap art = ctl.albumArt != null ? ctl.albumArt : baseCover();
            if (art != null && !art.isRecycled() && art.getWidth() > 0) {
                float inset = Math.max(dp(1f), d * 0.10f);
                tmp.set(cx - d / 2f + inset, cy - d / 2f + inset,
                        cx + d / 2f - inset, cy + d / 2f - inset);
                drawBitmapCropped(c, art, tmp, tmp.width() / 2f, overall);
            } else {
                drawIcon(c, ICON_HEADSET, cx, cy, d * 0.45f, 0xFF34C759, overall);
            }
        } else if (kind == SAT_BT) {
            java.util.List<BtDevices.Dev> ds = BtDevices.devices();
            int lv = ds.isEmpty() ? -1 : ds.get(0).level;
            drawBatteryIcon(c, cx, cy, d * 0.52f, lv >= 0 ? lv : 50, false, overall);
        } else if (kind == SAT_SYNC) {
            drawIcon(c, ICON_LYRICS, cx, cy, d * 0.48f, isLightTheme() ? colText : onMusic(), overall);
        } else if (kind == SAT_IDLE) {
            drawClockGlyph(c, cx, cy, d * 0.42f, isLightTheme() ? 0xFF0B0B0F : 0xFFFFFFFF, overall);
        } else {
            drawSatelliteDot(c, cx, cy, d * 0.30f, accentUi, overall);
        }
    }

    /** 简洁时钟图标：圆环 + 时针分针（空闲主胶囊缩成卫星球时使用） */
    private void drawClockGlyph(Canvas c, float cx, float cy, float s, int color, float a) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, s * 0.13f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        p.setAlpha((int) (255 * clamp01(a)));
        c.drawCircle(cx, cy, s * 0.52f, p);
        c.drawLine(cx, cy, cx, cy - s * 0.30f, p);
        c.drawLine(cx, cy, cx + s * 0.24f, cy + s * 0.10f, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
    }

    private void drawSatelliteDot(Canvas c, float cx, float cy, float d, int color, float a) {
        float rr = d / 2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(color);
        p.setAlpha((int) (245 * a));
        c.drawCircle(cx, cy, rr, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, dp(0.8f)));
        p.setColor(0x55FFFFFF);
        p.setAlpha((int) (200 * a));
        c.drawCircle(cx, cy, rr, p);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
    }

    /** 卫星球（较小槽）命中判定：按两槽实际宽度与球半径，不跨到胶囊上 */
    private boolean hitOrb(float x, float y) {
        if (expanded) return false;
        float cy = pillTop + curH / 2f;
        if (Math.abs(y - cy) > dualDotD * 0.62f) return false;
        if (dualLeftW < dualDotD * 1.45f && Math.abs(x - dualLeftCx) < dualDotD * 0.62f) return true;
        if (dualRightW < dualDotD * 1.45f && Math.abs(x - dualRightCx) < dualDotD * 0.62f) return true;
        return false;
    }

    /** 卫星球当前承载的内容状态：未换位＝卫星球内容；已换位（球在右）＝原主胶囊内容 */
    private int orbContentState() {
        if (dualSwapped) return ctl.state;
        return satelliteState();
    }

    private void toggleDualSwap() {
        dualSwapped = !dualSwapped;
        eng.dualSwapS.retarget(dualSwapped ? 1f : 0f, dualSwapped ? 0.35 : -0.35);
        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        startLoop();
        invalidate();
    }

    /** 绘制单个胶囊（单岛与双岛槽位复用） */
    private void drawOneIsland(Canvas canvas, int s, float overall, float w0, float cx0) {
        drawOneIsland(canvas, s, overall, 1f, w0, cx0);
    }

    /** contentA：内容层额外淡入淡出系数（双胶囊换位中间态交叉淡化用；底不受影响） */
    private void drawOneIsland(Canvas canvas, int s, float overall, float contentA, float w0, float cx0) {
        resolveTheme();
        float reveal = gs.swipeActive ? Math.max(0.02f, 1f - gs.swipeProgress) : 1f;
        float a = clamp01((float) eng.cS.position) * clamp01(contentA);
        if (swipeHidden && gs.swipeActive) {
            overall = Math.max(overall, reveal);
            a = Math.max(a, reveal);
        }
        if (overall <= 0.004f) return;
        curW = w0;
        pillCx = cx0;
        float bs = clamp01((float) eng.bumpS.position);
        float availW = (winW > 0 ? winW : getResources().getDisplayMetrics().widthPixels) - dp(8);
        float press = (expanded && bs < 1f) ? 1f + 0.06f * (1f - bs) : 1f;
        float squish = gs.swipeActive ? 1f + 0.12f * gs.swipeProgress * (1f - 0.35f * gs.swipeProgress) : 1f;
        float w = Math.min(w0 * reveal * press, availW);
        if (gs.swipeActive && !expanded) w = Math.max(w, dp(24));
        float h = curH * squish * Math.max(0.85f, bs);
        float r = Math.min(curR, w / 2f);
        rect.set(pillCx - w / 2, pillTop, pillCx + w / 2, pillTop + h);
        tmp.set(rect);
        path.reset();
        path.addRoundRect(tmp, r, r, Path.Direction.CW);
        if (coverBgOn) tuneCoverContrast();

        // 展开卡片背景：跟随主题 / 纯色 / 透明（无背景）；收起态始终沿用主题胶囊底
        int pbg = st.panelBg();
        boolean noBg = expanded && pbg == SettingsStore.PANEL_BG_NONE;
        boolean solidBg = expanded && pbg == SettingsStore.PANEL_BG_SOLID;
        boolean themedBg = !noBg && !solidBg;

        // 空闲胶囊 / 快捷面板：可以换成「底层封面」，不再是纯色
        boolean coverBg = themedBg && st.idleCover() && baseCover() != null
                && (s == IslandController.ST_NONE || (expanded && s == IslandController.ST_QUICK));
        coverBgOn = coverBg;
        if (noBg) {
            // 透明卡片：不铺任何底，只留内容
        } else if (solidBg) {
            bgPaint.setShader(null);
            bgPaint.setColor(st.panelBgColor());
            bgPaint.setAlpha((int) (255 * overall * st.bgAlpha()));
            canvas.drawPath(path, bgPaint);
            bgPaint.setAlpha(255);
        } else if (coverBg) {
            drawCoverBg(canvas, tmp, overall, expanded);
        } else {
            ensureBg(h);
            float op = expanded ? st.expandedBgAlpha() : st.bgAlpha();
            int custom = expanded ? st.expandedBgColor() : 0;
            if (custom != 0) {
                bgPaint.setShader(null);
                bgPaint.setColor(custom);
            }
            bgPaint.setAlpha((int) (255 * overall * op));
            canvas.drawPath(path, bgPaint);
            bgPaint.setAlpha(255);
        }

        // 毛玻璃 / 液态玻璃 / 发丝描边：展开卡可独立指定材质
        if (themedBg) {
            int glass = expanded && st.expandedGlassMode() != 0 ? st.expandedGlassMode() : theme;
            if (glass == SettingsStore.THEME_GLASS) drawGlassSheen(canvas, tmp, overall);
            if (glass == SettingsStore.THEME_LIQUID) drawLiquidGlass(canvas, tmp, overall);
            if (true) {
                hairPaint.setStyle(Paint.Style.STROKE);
                hairPaint.setStrokeWidth(Math.max(1f, dp(theme == SettingsStore.THEME_LIGHT ? 0.8f : 1.0f)));
                hairPaint.setColor(colHair);
                hairPaint.setAlpha((int) (Color.alpha(colHair) * overall));
                canvas.drawPath(path, hairPaint);
            }
        }
        if (a > 0.01f) {
            int save = canvas.save();
            canvas.clipPath(path);
            if (expanded) drawExpanded(canvas, s, a);
            else drawCollapsed(canvas, s, a);
            canvas.restoreToCount(save);
        }
        // 展开卡片时，第二岛小球顺滑吸附进卡片内；收起时再脱离回左侧槽位
        if (expanded && ctl.secondaryState != IslandController.ST_NONE) drawDualAbsorb(canvas);
    }

    /** 小球被展开卡片吸附 / 脱离的连续动画 */
    private void drawDualAbsorb(Canvas c) {
        float v = clamp01((float) eng.dualAbsorbS.position);
        if (v <= 0.005f) return;
        float ballD = Math.min(curH, idleH());
        float fullW = Math.max(idleW(), curW);
        float cxl = centerXFor(ballD + dp(8) + fullW) - (ballD + dp(8) + fullW) / 2f + ballD / 2f;
        float x0 = cxl;
        float x1 = pillCx - curW / 2f + dp(18);
        float y0 = pillTop + curH / 2f;
        float y1 = pillTop + dp(26);
        float x = x0 + (x1 - x0) * v;
        float y = y0 + (y1 - y0) * v;
        float d = ballD * (1f - 0.55f * v);
        drawSatelliteDot(c, x, y, d, accentUi, clamp01((float) eng.aS.position) * (1f - v));
    }

    /** 毛玻璃质感：上半部柔和高光 + 内圈渐变描边，让半透明面板有磨砂玻璃的边缘感 */
    private void drawGlassSheen(Canvas c, RectF r, float a) {
        int save = c.save();
        c.clipPath(path);
        float sheenH = Math.min(r.height() * 0.58f, dp(66));
        p.setShader(new LinearGradient(0, r.top, 0, r.top + sheenH,
                new int[]{0x40FFFFFF, 0x14FFFFFF, 0x00000000},
                new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        p.setAlpha((int) (255 * clamp01(a)));
        c.drawRect(r.left, r.top, r.right, r.top + sheenH, p);
        p.setShader(null);

        float inset = Math.max(1f, dp(1f));
        tmp.set(r.left + inset, r.top + inset, r.right - inset, r.bottom - inset);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, dp(1f)));
        p.setShader(new LinearGradient(0, r.top, 0, r.bottom,
                new int[]{0x66FFFFFF, 0x22FFFFFF, 0x14FFFFFF, 0x0AFFFFFF},
                new float[]{0f, 0.35f, 0.7f, 1f}, Shader.TileMode.CLAMP));
        p.setAlpha((int) (255 * clamp01(a)));
        float rr = Math.max(1f, curR - inset);
        c.drawRoundRect(tmp, rr, rr, p);
        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        p.setAlpha(255);
        c.restoreToCount(save);
    }

    // ---- 液态玻璃（Liquid Glass）：流动光斑 + 斜向扫光 + 折射亮边 + 色散细边 ----
    private RadialGradient lgBlobA, lgBlobB, lgBlobC;
    private LinearGradient lgSweep, lgTopLight, lgBottomShade, lgRim, lgFringe;
    private float lgRimH = -1f, lgFringeW = -1f;
    private final RectF rect2 = new RectF();

    /** 液态玻璃质感：半透明冰蓝底上叠加缓慢游走的光斑、周期性斜向扫光与折射边缘；强度/速度可调 */
    private void drawLiquidGlass(Canvas c, RectF r, float a) {
        float inten = Math.max(0f, st.lgIntensity());
        if (inten <= 0.001f) return;
        float spd = st.lgSpeed();
        if (lgBlobA == null) {
            lgBlobA = new RadialGradient(0, 0, dp(96),
                    new int[]{0x99FFFFFF, 0x33FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
            lgBlobB = new RadialGradient(0, 0, dp(76),
                    new int[]{0x80B8E8FF, 0x2AB8E8FF, 0x00B8E8FF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            lgBlobC = new RadialGradient(0, 0, dp(64),
                    new int[]{0x66E0C8FF, 0x1AE0C8FF, 0x00E0C8FF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            lgSweep = new LinearGradient(0, 0, dp(80), 0,
                    new int[]{0x00FFFFFF, 0x38FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            lgTopLight = new LinearGradient(0, 0, 0, dp(60),
                    new int[]{0x4DFFFFFF, 0x14FFFFFF, 0x00FFFFFF}, new float[]{0f, 0.42f, 1f}, Shader.TileMode.CLAMP);
            lgBottomShade = new LinearGradient(0, 0, 0, dp(46),
                    new int[]{0x00000000, 0x33000000}, new float[]{0f, 1f}, Shader.TileMode.CLAMP);
        }
        float w = r.width(), h = r.height();
        if (w <= 0 || h <= 0) return;
        float baseSec = (android.os.SystemClock.uptimeMillis() % 600000L) / 1000f;
        float tSec = baseSec * spd;
        float aa = clamp01(a);
        // 强度同时对透明度与体积起作用：0.5 减半，1.0 为默认，>1 让光斑与扫光更饱满
        float ga = clamp01(aa * Math.min(1.25f, inten));
        float grow = 0.70f + 0.36f * inten;
        int save = c.save();
        c.clipPath(path);
        p.setStyle(Paint.Style.FILL);

        // 1) 顶部冷光带
        int s2 = c.save();
        c.translate(0, r.top);
        c.clipRect(r.left, 0, r.right, dp(60));
        p.setShader(lgTopLight);
        p.setAlpha((int) (255 * ga));
        c.drawRect(r.left, 0, r.right, dp(60), p);
        c.restoreToCount(s2);

        // 2) 三团缓慢游走的光斑：白 / 冰蓝 / 淡紫，模拟液体内部折射
        drawBlob(c, lgBlobA, r.left + w * (0.26f + 0.12f * (float) Math.sin(tSec * 0.62f)),
                r.top + h * (0.30f + 0.16f * (float) Math.cos(tSec * 0.47f)), dp(96 * grow), ga);
        drawBlob(c, lgBlobB, r.left + w * (0.74f + 0.10f * (float) Math.sin(tSec * 0.53f + 1.3f)),
                r.top + h * (0.64f + 0.14f * (float) Math.cos(tSec * 0.39f + 0.7f)), dp(76 * grow), ga);
        drawBlob(c, lgBlobC, r.left + w * (0.52f + 0.16f * (float) Math.sin(tSec * 0.33f + 2.4f)),
                r.top + h * (0.20f + 0.10f * (float) Math.cos(tSec * 0.58f + 1.9f)), dp(64 * grow), ga);

        // 3) 斜向扫光带：速度可调，默认约每 6.2 秒从左上滑过面板一次
        float period = 6.2f;
        float ph = (tSec % period) / period;
        float bandW = dp(80 * (0.72f + 0.34f * inten));
        float travel = w + h * 0.5f + bandW;
        float sx = r.left - bandW - h * 0.25f + travel * ph;
        int s3 = c.save();
        c.rotate(-24f, r.centerX(), r.centerY());
        c.translate(sx, r.top - dp(10));
        p.setShader(lgSweep);
        p.setAlpha((int) (255 * ga * 0.85f * Math.min(1.18f, 0.50f + 0.50f * inten)));
        c.drawRect(0, 0, bandW, h + dp(20), p);
        c.restoreToCount(s3);

        // 4) 底部内阴影：给面板一点厚度
        int s4 = c.save();
        c.translate(0, r.bottom - dp(46));
        c.clipRect(r.left, 0, r.right, dp(46));
        p.setShader(lgBottomShade);
        p.setAlpha((int) (255 * aa * Math.min(1f, 0.4f + 0.6f * inten)));
        c.drawRect(r.left, 0, r.right, dp(46), p);
        c.restoreToCount(s4);

        // 5) 折射亮边（上亮下暗）+ 色散细边（左上偏青、右下偏粉）
        if (lgRimH != h) {
            lgRimH = h;
            lgRim = new LinearGradient(0, 0, 0, h,
                    new int[]{0xF2FFFFFF, 0x4DFFFFFF, 0x22FFFFFF, 0xCCFFFFFF},
                    new float[]{0f, 0.34f, 0.66f, 1f}, Shader.TileMode.CLAMP);
        }
        if (lgFringeW != w) {
            lgFringeW = w;
            lgFringe = new LinearGradient(0, 0, w, 0,
                    new int[]{0x99A8E6FF, 0x00A8E6FF, 0x00FFD0E6, 0x88FFC8E0},
                    new float[]{0f, 0.36f, 0.64f, 1f}, Shader.TileMode.CLAMP);
        }
        float inset = Math.max(1f, dp(1.0f));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, dp(1.2f)));
        p.setShader(lgRim);
        p.setAlpha((int) (255 * ga));
        rect2.set(inset, inset, w - inset, h - inset);
        int s5 = c.save();
        c.translate(r.left, r.top);
        c.drawRoundRect(rect2, Math.max(1f, curR - inset), Math.max(1f, curR - inset), p);
        p.setStrokeWidth(Math.max(1f, dp(0.9f)));
        p.setShader(lgFringe);
        p.setAlpha((int) (255 * ga * 0.75f));
        rect2.set(dp(2.4f), dp(2.4f), w - dp(2.4f), h - dp(2.4f));
        c.drawRoundRect(rect2, Math.max(1f, curR - dp(2.4f)), Math.max(1f, curR - dp(2.4f)), p);
        c.restoreToCount(s5);

        p.setStyle(Paint.Style.FILL);
        p.setShader(null);
        p.setAlpha(255);
        c.restoreToCount(save);
    }

    private void drawBlob(Canvas c, RadialGradient g, float x, float y, float radius, float aa) {
        int s = c.save();
        c.translate(x, y);
        p.setStyle(Paint.Style.FILL);
        p.setShader(g);
        p.setAlpha((int) (255 * aa));
        c.drawCircle(0, 0, radius, p);
        c.restoreToCount(s);
    }

    // ---------- 收起态 ----------

    private void drawCollapsed(Canvas c, int s, float a) {
        float h = curH, top = pillTop, cy = top + h / 2f;
        float left = pillCx - curW / 2f, right = pillCx + curW / 2f;
        // 收起态的所有文字、图标、留白都随「胶囊高度」等比缩放
        float hs = st.heightScale();

        switch (s) {
            case IslandController.ST_MUSIC:
                drawMusicMini(c, left, right, cy, a, hs);
                break;
            case IslandController.ST_TIMER: {
                String lbl = fmtTimer();
                if (ctl.tomatoRunning) {
                    String ph = ctl.tomatoPhase == null ? tr("番茄钟") : tr(ctl.tomatoPhase);
                    lbl = ph + " " + lbl;
                }
                drawIconText(c, ICON_HOURGLASS, lbl, pillCx, cy, 13f * hs, colText, colText, a, hs);
                break;
            }
            case IslandController.ST_NOTIF:
                drawNotifMini(c, left, right, cy, a, hs);
                break;
            case IslandController.ST_CHARGING: {
                int lvl = ctl.batteryLevel;
                String lbl = tr(ctl.fastCharge ? "快速充电" : "正在充电")
                        + (lvl >= 0 ? " " + lvl + "%" : "");
                String extra = batteryCompact();
                if (!extra.isEmpty()) lbl += " · " + extra;
                drawBatteryText(c, lbl, pillCx, cy, 12.5f * hs, colText, a, hs);
                break;
            }
            case IslandController.ST_VOLUME: {
                String lbl = ctl.ringerMode == android.media.AudioManager.RINGER_MODE_SILENT ? tr("静音")
                        : ctl.ringerMode == android.media.AudioManager.RINGER_MODE_VIBRATE ? tr("振动") : tr("响铃");
                drawIconText(c, ICON_BELL, lbl, pillCx, cy, 12.5f * hs, colText, colText, a, hs);
                break;
            }
            case IslandController.ST_HEADSET: {
                drawIconText(c, ICON_HEADSET, tr("耳机已连接"), pillCx, cy, 12f * hs, 0xFF30D158, colText, a, hs);
                break;
            }
            case IslandController.ST_FLASHLIGHT: {
                drawIconText(c, ICON_TORCH, tr(ctl.torchOn ? "手电筒已开" : "手电筒已关"),
                        pillCx, cy, 12f * hs, ctl.torchOn ? 0xFFFFD60A : colSub, colText, a, hs);
                break;
            }
            case IslandController.ST_TIMER_DONE: {
                drawIconText(c, ICON_CHECK, tr("计时结束"), pillCx, cy, 12.5f * hs, 0xFF30D158, colText, a, hs);
                break;
            }
            case IslandController.ST_BATTERY_ALERT: {
                String lbl = ctl.batteryAlertTitle == null ? tr("电量提醒") : ctl.batteryAlertTitle.toString();
                String val = ctl.batteryAlertText == null ? "" : " " + ctl.batteryAlertText;
                int ic = ctl.batteryAlertHot ? ICON_TEMP : ICON_BOLT;
                int col = ctl.batteryAlertHot ? 0xFFFF9F0A : batteryTierColor(ctl.batteryLevel);
                if (ctl.batteryAlertHot) {
                    drawIconText(c, ic, lbl + val, pillCx, cy, 12.5f * hs, col, colText, a, hs);
                } else {
                    drawBatteryText(c, lbl + val, pillCx, cy, 12.5f * hs, colText, a, hs);
                }
                break;
            }
            default: {
                // 空闲态：优先显示刚到达的通知，其次正在播放的音乐（若状态尚未切回），最后才是时钟
                boolean recentNotif = ctl.notifTitle != null && st.notifEnabled() && appAllowed()
                        && System.currentTimeMillis() - ctl.notifAt < 12000L;
                if (recentNotif) {
                    drawNotifMini(c, left, right, cy, a, hs);
                } else if (ctl.playing && ctl.trackTitle != null) {
                    drawMusicMini(c, left, right, cy, a, hs);
                } else if (st.clockEnabled()) {
                    text(c, clockLabel(), pillCx, cy, st.idleClockSp() * hs, colText, true,
                            Paint.Align.CENTER, a, Math.max(dp(20), curW - dp(16)));
                }
                break; // 未开启时钟且没有任何内容时：空胶囊
            }
        }
    }

    /** 收起态音乐：专辑封面 + 歌名 + 律动条（收起态不显示任何应用图标） */
    private void drawMusicMini(Canvas c, float left, float right, float cy, float a, float hs) {
        float d = Math.min(curH - dp(10 * hs), dp(26 * hs));
        float ax = left + dp(8 * hs);
        RectF iconR = new RectF(ax, cy - d / 2f, ax + d, cy + d / 2f);
        drawArt(c, iconR, dp(7f * hs), a);

        float barsW = dp(26 * hs);
        float tLeft = iconR.right + dp(8 * hs);
        float tRight = right - dp(8 * hs) - barsW - dp(5 * hs);
        float maxW = Math.max(dp(10), tRight - tLeft);
        // 窄条：歌名与歌词同字号 13sp，中间一道竖线分隔；歌词不显示译文
        String title = ctl.trackTitle == null ? tr("正在播放") : ctl.trackTitle;
        String lyric = ctl.trackEmbeddedLyric;
        if (lyric == null || lyric.isEmpty()) {
            try {
                String[] ls = Lyrics.lines;
                int li = Lyrics.indexAtExact(ctl.estPosition());
                if (ls != null && li >= 0 && li < ls.length && ls[li] != null && !ls[li].isEmpty()) lyric = ls[li];
            } catch (Throwable ignored) {}
        }
        boolean hasLyric = lyric != null && !lyric.isEmpty();
        float tSp = st.miniTitleSp() * hs;
        float lSp = st.miniLyricSp() * hs;
        tx.setTextSize(spx(tSp));
        tx.setTypeface(tfBold);
        CharSequence tOut = TextUtils.ellipsize(title, tx,
                Math.max(dp(10), maxW * (hasLyric ? 0.42f : 1f)), TextUtils.TruncateAt.END);
        text(c, tOut, tLeft, cy, tSp, colText, true, Paint.Align.LEFT, a, 0);
        if (hasLyric) {
            float used = widthOf(tOut, tSp, true);
            float sepW = widthOf("|", lSp, false);
            float sx = tLeft + used + dp(5);
            float lw2 = tRight - sx;
            if (lw2 > sepW + dp(10)) {
                text(c, "|", sx, cy, lSp, colSub, false, Paint.Align.LEFT, a * 0.55f, 0);
                text(c, lyric, sx + sepW + dp(5), cy, lSp, colSub, false,
                        Paint.Align.LEFT, a * 0.9f, lw2 - sepW - dp(5));
            }
        }

        float ex = right - dp(10 * hs);
        int n = 4;
        float bw = dp(2.4f * hs), gap = dp(3.2f * hs);
        double tt = frameClock / 1000.0;
        for (int i = 0; i < n; i++) {
            float animated = (float) (0.45 + 0.55 * Math.abs(Math.sin(tt * 5.4 + i * 1.35)));
            float f = 0.18f + (animated - 0.18f) * waveAmp;
            float bh = dp(4.5f * hs) + dp(11 * hs) * f;
            p.setColor(rhythmColor(i % 3));
            p.setAlpha((int) (225 * a));
            float bx = ex - (n - i) * (bw + gap);
            c.drawRoundRect(bx, cy - bh / 2f, bx + bw, cy + bh / 2f, bw / 2f, bw / 2f, p);
        }
        p.setAlpha(255);
    }

    /** 收起态通知：应用图标 + 标题 */
    private void drawNotifMini(Canvas c, float left, float right, float cy, float a, float hs) {
        float d = dp(20 * hs);
        float iw = d + dp(8 * hs);
        float sp = 12f * hs;
        String title = ctl.notifTitle == null ? tr("新通知") : ctl.notifTitle.toString();
        float tw = widthOf(title, sp, true);
        float maxTw = (right - left) - iw - dp(14 * hs);
        if (tw > maxTw) tw = Math.max(dp(12), maxTw);
        float total = iw + tw;
        float x0 = pillCx - total / 2f;
        float icx = x0 + d / 2f;
        // 进度类型：在应用图标外圈画一枚按百分比取弧长的圆环
        if (ctl.notifPercent >= 0) {
            int pct = Math.max(0, Math.min(100, ctl.notifPercent));
            float pr = d / 2f + dp(3.2f * hs);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(Math.max(dp(1.6f), dp(2.2f * hs)));
            p.setColor(colTrack);
            p.setAlpha((int) (255 * a));
            c.drawCircle(icx, cy, pr, p);
            p.setColor(accentUi);
            p.setAlpha((int) (255 * a));
            hpArc.set(icx - pr, cy - pr, icx + pr, cy + pr);
            if (pct > 0) c.drawArc(hpArc, -90f, 360f * pct / 100f, false, p);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
        }
        drawNotifIcon(c, icx, cy, d, a);
        text(c, title, x0 + iw, cy, sp, colText, true, Paint.Align.LEFT, a, tw + dp(2));
    }

    /**
     * 取当前启用的启动器图标：先 resolveActivity 再 loadIcon，
     * 因此像音理音理这类通过 activity-alias 切换自定义图标的应用，能拿到用户当前选中的那一枚，
     * 而不是写死在 AndroidManifest 里的默认图标；按「包名 + 当前 Activity 组件名」缓存。
     */
    private Bitmap appIcon() {
        String pkg = ctl.mediaPkg;
        if (pkg == null || pkg.isEmpty()) return null;
        try {
            android.content.pm.PackageManager pm = getContext().getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg);
            android.content.pm.ResolveInfo ri = pm.resolveActivity(main, 0);
            String key = pkg + "|" + (ri != null ? ri.activityInfo.name : "default");
            if (key.equals(appIconPkg) && appIconBmp != null && !appIconBmp.isRecycled()) return appIconBmp;
            android.graphics.drawable.Drawable dw = ri != null
                    ? ri.loadIcon(pm) : pm.getApplicationIcon(pkg);
            int sz = Math.max(24, (int) dp(96));
            Bitmap b = Bitmap.createBitmap(sz, sz, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            dw.setBounds(0, 0, sz, sz);
            dw.draw(cv);
            appIconPkg = key;
            appIconBmp = b;
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    /** Battery Monitor 详情里取一个简短读数（温度 / 电压 / 电流）附在充电胶囊上 */
    private String batteryCompact() {
        if (!st.batteryMonitorEnabled() || ctl.batteryExtra == null || ctl.batteryExtra.isEmpty()) return "";
        for (String part : ctl.batteryExtra.split(" · ")) {
            if (!part.endsWith("%")) return part;
        }
        return "";
    }

    /** 电量分档颜色：高/满绿、中橙、低红（不区分极低档） */
    private int batteryTierColor(int lvl) {
        if (lvl < st.batteryMidLowPct()) return 0xFFFF453A;   // 低电量：红
        if (lvl < st.batteryHighMidPct()) return 0xFFFF9F0A;  // 中电量：橙
        return 0xFF32D74B;                 // 高 / 满电量：绿
    }

    /** 竖向电池图标（参考 Battery Monitor）：白色外框 + 按档位着色的电量条 + 充电绿色闪电 */
    private void drawBatteryIcon(Canvas c, float cx, float cy, float h, int lvl,
                                 boolean charging, float a) {
        float bw = h * 0.60f;
        float l = cx - bw / 2f, t = cy - h / 2f, r = cx + bw / 2f, bt = cy + h / 2f;
        float rad = Math.min(dp(2.4f), bw * 0.22f);
        int col = batteryTierColor(lvl);
        // 白色外框
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, dp(1.35f)));
        p.setColor(0xEBFFFFFF);
        p.setAlpha((int) (240 * a));
        c.drawRoundRect(l, t, r, bt, rad, rad, p);
        // 顶部正极小凸起
        float nubW = bw * 0.42f, nubH = dp(2.2f);
        c.drawRoundRect(cx - nubW / 2f, t - nubH + dp(0.8f), cx + nubW / 2f, t + dp(0.8f),
                dp(0.9f), dp(0.9f), p);
        // 电量填充（自底向上，满电即填满）
        float pad = dp(1.8f);
        float innerH = (bt - t - 2 * pad) * Math.max(0.04f, Math.min(1f, lvl / 100f));
        p.setStyle(Paint.Style.FILL);
        p.setColor(col);
        p.setAlpha((int) (235 * a));
        c.drawRoundRect(l + pad, bt - pad - innerH, r - pad, bt - pad,
                dp(1f), dp(1f), p);
        if (charging) {
            // 充电时电池中间一枚绿色闪电，百分比由右侧文字显示
            drawIcon(c, ICON_BOLT, cx, cy + dp(0.5f), bw * 0.78f, 0xFF32D74B, a);
        }
        p.setAlpha(255);
        p.setStyle(Paint.Style.FILL);
    }

    /** 电量图标 + 文字整组居中（替代旧闪电图标） */
    private void drawBatteryText(Canvas c, String label, float cx, float cy,
                                 float sp, int textColor, float a, float hs) {
        float iconW = dp(15 * hs);
        float gap = dp(7 * hs);
        float tw = widthOf(label, sp, true);
        float total = iconW + gap + tw;
        float x0 = cx - total / 2f;
        drawBatteryIcon(c, x0 + iconW / 2f, cy, iconW, ctl.batteryLevel, ctl.charging, a);
        text(c, label, x0 + iconW + gap, cy, sp, textColor, true, Paint.Align.LEFT, a, tw + dp(4));
    }

    /** 图标 + 文字整组居中 */
    private void drawIconText(Canvas c, int icon, String label, float cx, float cy,
                              float sp, int iconColor, int textColor, float a, float hs) {
        float iconW = dp(14 * hs);
        float gap = dp(7 * hs);
        float tw = widthOf(label, sp, true);
        float total = iconW + gap + tw;
        float x0 = cx - total / 2f;
        drawIcon(c, icon, x0 + iconW / 2f, cy, iconW * 0.82f, iconColor, a);
        text(c, label, x0 + iconW + gap, cy, sp, textColor, true, Paint.Align.LEFT, a, tw + dp(4));
    }

    // ---------- 通知图标 ----------

    private final RectF iconRect = new RectF();

    /**
     * 通知图标：优先用真实位图（通知大图 / 应用图标），
     * 只有在完全拿不到时才退回系统单色小图标——那玩意常常只有一个白色字形。
     */
    private void drawNotifIcon(Canvas c, float cx, float cy, float d, float a) {
        Bitmap bm = ctl.notifLargeIcon;
        if (bm != null && !bm.isRecycled() && bm.getWidth() > 0 && bm.getHeight() > 0) {
            float rad = d * 0.31f;
            iconRect.set(cx - d / 2f, cy - d / 2f, cx + d / 2f, cy + d / 2f);
            // 透明底图标（图标本身留白多）后面垫一层主色，避免糊在岛上看不清
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(ctl.notifAccent);
            p.setAlpha((int) (255 * clamp01(a)));
            c.drawRoundRect(iconRect, rad, rad, p);
            drawBitmapCropped(c, bm, iconRect, rad, a);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, dp(0.8f)));
            p.setColor(0x40FFFFFF);
            p.setAlpha((int) (0x40 * clamp01(a)));
            c.drawRoundRect(iconRect, rad, rad, p);
            p.setStyle(Paint.Style.FILL);
            return;
        }
        // 兜底：主色圆 + 系统小图标
        p.setColor(ctl.notifAccent);
        p.setAlpha((int) (255 * clamp01(a)));
        c.drawCircle(cx, cy, d / 2f, p);
        if (ctl.notifIcon != null) {
            try {
                android.graphics.drawable.Drawable dw = ctl.notifIcon.loadDrawable(getContext());
                if (dw != null) {
                    float q = d * 0.33f;
                    dw.setBounds((int) (cx - q), (int) (cy - q), (int) (cx + q), (int) (cy + q));
                    dw.setAlpha((int) (255 * clamp01(a)));
                    dw.draw(c);
                }
            } catch (Throwable ignored) {}
        }
    }

    // ---------- 展开态 ----------

    private void drawExpanded(Canvas c, int s, float a) {
        btns.clear();
        accentUi = s == IslandController.ST_MUSIC ? ctl.accentColor
                : s == IslandController.ST_NOTIF ? (ctl.notifAccent | 0xFF000000)
                : st.accentForApp(ctl.foregroundPkg);
        float left = pillCx - curW / 2f, top = pillTop, w = curW, h = curH;
        float pad = dp(18);

        switch (s) {
            case IslandController.ST_MUSIC: {
                drawMusicCard(c, left, top, w, h, a);
                break;
            }
            case IslandController.ST_TIMER: {
                if (ctl.tomatoRunning) {
                    // Tomato 番茄钟：只读倒计时专用卡，不提供无法调用其内部 API 的伪控制
                    text(c, tr("番茄钟") + (ctl.tomatoPhase == null ? "" : " · " + tr(ctl.tomatoPhase)),
                            left + pad, top + dp(22), 10.5f, colSub, false,
                            Paint.Align.LEFT, a, w - 2 * pad);
                    text(c, fmtTimer(), left + w / 2f, top + dp(88), 40f, colText, true,
                            Paint.Align.CENTER, a, w - 2 * pad);
                    btns.add(mkBtn(left + w / 2f - dp(68), top + dp(148), dp(136), dp(34),
                            tr("打开番茄钟"), 0, new Runnable() {
                                @Override public void run() {
                                    try {
                                        Intent i = getContext().getPackageManager()
                                                .getLaunchIntentForPackage("org.nsh07.pomodoro");
                                        if (i != null) {
                                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                            getContext().startActivity(i);
                                            collapse();
                                        }
                                    } catch (Throwable ignored) {}
                                }
                            }, false));
                    drawBtnRow(c, a);
                    break;
                }
                text(c, tr("计时器"), left + pad, top + dp(22), 10.5f, colSub, false,
                        Paint.Align.LEFT, a, w - 2 * pad);
                text(c, fmtTimer(), left + w / 2f, top + dp(88), 40f, colText, true,
                        Paint.Align.CENTER, a, w - 2 * pad);

                float py = top + dp(126);
                float f = 0f;
                if (ctl.timerTotalMs > 0) {
                    if (ctl.timerPaused) f = ctl.timerPausedRemainMs / (float) ctl.timerTotalMs;
                    else f = Math.max(0f, (ctl.timerEndAt - System.currentTimeMillis()) / (float) ctl.timerTotalMs);
                }
                setFill(colTrack, a);
                c.drawRoundRect(left + pad, py, left + w - pad, py + dp(5), dp(2.5f), dp(2.5f), p);
                p.setColor(accentUi);
                p.setAlpha((int) (255 * a));
                c.drawRoundRect(left + pad, py, left + pad + (w - 2 * pad) * Math.max(0f, Math.min(1f, f)),
                        py + dp(5), dp(2.5f), dp(2.5f), p);

                float by = top + dp(166);
                btns.add(mkBtn(left + pad, by - dp(15), dp(84), dp(30),
                        tr(ctl.timerPaused ? "继续" : "暂停"), 0,
                        new Runnable() { public void run() { IslandActions.timerToggle(); } }, false));
                btns.add(mkBtn(left + pad + dp(92), by - dp(15), dp(74), dp(30), tr("+1 分钟"), 0,
                        new Runnable() { public void run() { IslandActions.timerAddMinute(); } }, false));
                btns.add(mkBtn(left + w - pad - dp(70), by - dp(15), dp(70), dp(30), tr("取消"), 0,
                        new Runnable() { public void run() { IslandActions.timerCancel(); } }, true));
                drawBtnRow(c, a);
                break;
            }
            case IslandController.ST_NOTIF: {
                float iy = top + dp(24);
                float d = dp(26);
                float pctRingW = ctl.notifPercent >= 0 ? dp(34) : 0f;
                drawNotifIcon(c, left + pad + d / 2f, iy, d, a);
                text(c, ctl.notifApp == null ? tr("通知") : ctl.notifApp, left + pad + d + dp(9), iy,
                        11f, colSub, false, Paint.Align.LEFT, a, w - 2 * pad - d - dp(12) - pctRingW);
                // 进度类型：右上角使用按百分比取弧长的圆弧环替代线性进度条
                if (ctl.notifPercent >= 0) {
                    int pct = Math.max(0, Math.min(100, ctl.notifPercent));
                    float rd = dp(26);
                    float rcx = left + w - pad - rd / 2f;
                    float rr = rd / 2f - dp(2.2f);
                    p.setShader(null);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeCap(Paint.Cap.ROUND);
                    p.setStrokeWidth(dp(3f));
                    p.setColor(colTrack);
                    p.setAlpha((int) (255 * a));
                    c.drawCircle(rcx, iy, rr, p);
                    p.setColor(accentUi);
                    p.setAlpha((int) (255 * a));
                    hpArc.set(rcx - rr, iy - rr, rcx + rr, iy + rr);
                    if (pct > 0) c.drawArc(hpArc, -90f, 360f * pct / 100f, false, p);
                    p.setStrokeCap(Paint.Cap.BUTT);
                    p.setStyle(Paint.Style.FILL);
                    p.setAlpha(255);
                    text(c, pct + "%", rcx, iy, 8f, colText, true, Paint.Align.CENTER, a, rd);
                }

                text(c, ctl.notifTitle == null ? "" : ctl.notifTitle, left + pad, top + dp(58),
                        st.notifTitleSp(), colText, true, Paint.Align.LEFT, a, w - 2 * pad);

                TextPaint bp = new TextPaint(tx);
                bp.setColor(mix(colText, colSub, 0.35f));
                bp.setTextSize(spx(st.notifTextSp()));
                bp.setTypeface(Typeface.DEFAULT);
                bp.setTextAlign(Paint.Align.LEFT);
                bp.setAlpha((int) (255 * a));
                int availW = (int) (w - 2 * pad);
                CharSequence body = (ctl.notifParsedSummary != null && !ctl.notifParsedSummary.isEmpty())
                        ? ctl.notifParsedSummary : ctl.notifText;
                StaticLayout sl = new StaticLayout(body == null ? "" : body, bp,
                        availW, Layout.Alignment.ALIGN_NORMAL, 1.22f, 0f, false);
                c.save();
                c.translate(left + pad, top + dp(70));
                c.clipRect(0, 0, availW, (int) dp(31));
                sl.draw(c);
                c.restore();

                float by = top + h - dp(28);
                Notification.Action[] acts = ctl.notifActions;
                int n = acts == null ? 0 : Math.min(3, acts.length);
                if (n > 0) {
                    float bwid = (w - 2 * pad - dp(8) * (n - 1)) / Math.max(1, n);
                    for (int i = 0; i < n; i++) {
                        final int ai = i;
                        final Notification.Action act = acts[i];
                        String lbl = act.title == null ? "" : act.title.toString();
                        Btn bb = new Btn(lbl, 0, new Runnable() {
                            public void run() {
                                if (ai == ctl.notifReplyAction) {
                                    try { IslandNotificationListener.launchReply(getContext()); }
                                    catch (Throwable ignored) {}
                                } else {
                                    try { act.actionIntent.send(); } catch (Throwable ignored) {}
                                }
                                collapse();
                            }
                        }, i == n - 1, false);
                        bb.b.set(left + pad + i * (bwid + dp(8)), by - dp(15),
                                left + pad + i * (bwid + dp(8)) + bwid, by + dp(15));
                        btns.add(bb);
                    }
                } else {
                    btns.add(mkBtnAccent(left + pad, by - dp(15), w - 2 * pad, dp(30), tr("打开"), 0,
                            new Runnable() {
                                public void run() {
                                    try { if (ctl.notifIntent != null) ctl.notifIntent.send(); } catch (Throwable ignored) {}
                                    collapse();
                                }
                            }));
                }
                drawBtnRow(c, a);
                break;
            }
            case IslandController.ST_CHARGING: {
                float cxm = left + w / 2f, cym = top + dp(80);
                float rr = dp(44);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(7));
                p.setStrokeCap(Paint.Cap.ROUND);
                setFill(colTrack, a);
                c.drawCircle(cxm, cym, rr, p);
                int lvl = Math.max(0, Math.min(100, ctl.batteryLevel));
                p.setColor(batteryTierColor(lvl));
                p.setAlpha((int) (255 * a));
                c.drawArc(cxm - rr, cym - rr, cxm + rr, cym + rr, -90, 360f * lvl / 100f, false, p);
                p.setStyle(Paint.Style.FILL);
                p.setStrokeCap(Paint.Cap.BUTT);

                text(c, lvl + "%", cxm, cym, 24f, colText, true, Paint.Align.CENTER, a, rr * 2);
                text(c, tr(ctl.fastCharge ? "快速充电中" : "正在充电"), cxm, top + dp(152), 12f,
                        colSub, false, Paint.Align.CENTER, a, w - 2 * pad);
                if (st.batteryMonitorEnabled() && ctl.batteryExtra != null && !ctl.batteryExtra.isEmpty()) {
                    text(c, ctl.batteryExtra, cxm, top + dp(170), 10.5f,
                            colSub, false, Paint.Align.CENTER, a, w - 2 * pad);
                }
                break;
            }
            case IslandController.ST_VOLUME: {
                String m = ctl.ringerMode == android.media.AudioManager.RINGER_MODE_SILENT ? tr("静音模式")
                        : ctl.ringerMode == android.media.AudioManager.RINGER_MODE_VIBRATE ? tr("振动模式") : tr("响铃模式");
                text(c, m, left + w / 2f, top + dp(34), 15f, colText, true, Paint.Align.CENTER, a, w - 2 * pad);
                float py = top + dp(62);
                setFill(colTrack, a);
                c.drawRoundRect(left + pad, py, left + w - pad, py + dp(6), dp(3), dp(3), p);
                float f = ctl.volumeMax > 0 ? ctl.volumeLevel / (float) ctl.volumeMax : 0;
                p.setColor(0xFFFFFFFF);
                p.setAlpha((int) (230 * a));
                c.drawRoundRect(left + pad, py, left + pad + (w - 2 * pad) * Math.max(0.02f, f),
                        py + dp(6), dp(3), dp(3), p);
                text(c, ctl.volumeLevel + " / " + ctl.volumeMax, left + w / 2f, top + dp(96),
                        11f, colSub, false, Paint.Align.CENTER, a, w - 2 * pad);
                break;
            }
            case IslandController.ST_HEADSET: {
                drawIcon(c, ICON_HEADSET, left + w / 2f, top + dp(52), dp(24), 0xFF30D158, a);
                text(c, tr("耳机已连接"), left + w / 2f, top + dp(96), 15f, colText, true,
                        Paint.Align.CENTER, a, w - 2 * pad);
                text(c, tr("声音已切换到耳机"), left + w / 2f, top + dp(118), 11.5f, colSub, false,
                        Paint.Align.CENTER, a, w - 2 * pad);
                break;
            }
            case IslandController.ST_FLASHLIGHT: {
                drawIcon(c, ICON_TORCH, left + w / 2f, top + dp(52), dp(24),
                        ctl.torchOn ? 0xFFFFD60A : colSub, a);
                text(c, tr(ctl.torchOn ? "手电筒已开启" : "手电筒已关闭"), left + w / 2f, top + dp(96),
                        15f, colText, true, Paint.Align.CENTER, a, w - 2 * pad);
                break;
            }
            case IslandController.ST_BATTERY_ALERT: {
                text(c, tr("电量与温度提醒"), left + pad, top + dp(22), 10.5f, colSub, false,
                        Paint.Align.LEFT, a, w - 2 * pad);
                text(c, ctl.batteryAlertTitle == null ? tr("电量提醒") : ctl.batteryAlertTitle.toString(),
                        left + w / 2f, top + dp(74), 24f, ctl.batteryAlertHot ? 0xFFFF9F0A : 0xFFFFD60A,
                        true, Paint.Align.CENTER, a, w - 2 * pad);
                text(c, ctl.batteryAlertText == null ? "" : ctl.batteryAlertText.toString(),
                        left + w / 2f, top + dp(108), 32f, colText, true,
                        Paint.Align.CENTER, a, w - 2 * pad);
                if (st.batteryMonitorEnabled() && ctl.batteryExtra != null && !ctl.batteryExtra.isEmpty()) {
                    text(c, ctl.batteryExtra, left + w / 2f, top + dp(136), 10.5f,
                            colSub, false, Paint.Align.CENTER, a, w - 2 * pad);
                }
                break;
            }
            case IslandController.ST_TIMER_DONE: {
                drawIcon(c, ICON_CHECK, left + w / 2f, top + dp(52), dp(24), 0xFF30D158, a);
                text(c, tr("计时结束"), left + w / 2f, top + dp(96), 15f, colText, true,
                        Paint.Align.CENTER, a, w - 2 * pad);
                break;
            }
            case IslandController.ST_BT: {
                drawBtCard(c, left, top, w, h, a);
                break;
            }
            case IslandController.ST_PRIVACY: {
                drawPrivacyCard(c, left, top, w, h, a);
                break;
            }
            case IslandController.ST_QUICK: {
                text(c, tr("快捷操作"), left + pad, top + dp(20), 10.5f, colSub, false,
                        Paint.Align.LEFT, a, w - 2 * pad);

                // 第一排按钮由设置页「快捷面板按钮」决定，最多 3 个
                java.util.List<String> q = new java.util.ArrayList<>();
                for (String k : st.quickButtons()) {
                    if (!SettingsStore.QB_ADB.equals(k) || st.adbShortcut()) q.add(k);
                }
                int qn = Math.max(1, q.size());
                float rowY = top + dp(52);
                float gapQ = dp(8);
                float bwid = (w - 2 * pad - gapQ * (qn - 1)) / qn;
                for (int i = 0; i < qn; i++) {
                    String key = q.get(i);
                    String lbl;
                    int icon;
                    Runnable act;
                    if (SettingsStore.QB_DND.equals(key)) {
                        lbl = tr("勿扰"); icon = ICON_MOON;
                        act = new Runnable() { public void run() { runQuick(new Runnable() { public void run() { IslandActions.toggleDnd(); } }); } };
                    } else if (SettingsStore.QB_LOCK.equals(key)) {
                        lbl = tr("锁屏"); icon = ICON_LOCK;
                        act = new Runnable() { public void run() { runQuick(new Runnable() { public void run() { IslandActions.lockScreen(); } }); } };
                    } else if (SettingsStore.QB_SHOT.equals(key)) {
                        lbl = tr("截屏"); icon = ICON_SHOT;
                        act = new Runnable() { public void run() { runQuick(new Runnable() { public void run() { IslandActions.takeScreenshot(); } }); } };
                    } else if (SettingsStore.QB_BRIGHT_UP.equals(key)) {
                        lbl = tr("亮度 +"); icon = ICON_SUN_PLUS;
                        act = new Runnable() { public void run() { runQuick(new Runnable() { public void run() { IslandActions.brightnessStep(1); } }); } };
                    } else if (SettingsStore.QB_BRIGHT_DOWN.equals(key)) {
                        lbl = tr("亮度 −"); icon = ICON_SUN_MINUS;
                        act = new Runnable() { public void run() { runQuick(new Runnable() { public void run() { IslandActions.brightnessStep(-1); } }); } };
                    } else if (SettingsStore.QB_ADB.equals(key)) {
                        lbl = tr("无线调试"); icon = ICON_ADB;
                        act = new Runnable() { public void run() { runQuick(new Runnable() {
                            public void run() { WirelessDebug.openWirelessDebugging(getContext()); }
                        }); } };
                    } else {
                        lbl = tr(ctl.torchOn ? "关手电筒" : "手电筒"); icon = ICON_TORCH;
                        act = new Runnable() { public void run() { runQuick(new Runnable() { public void run() { IslandActions.setTorch(!ctl.torchOn); } }); } };
                    }
                    btns.add(mkBtn(left + pad + i * (bwid + gapQ), rowY - dp(17), bwid, dp(34),
                            lbl, icon, act, false));
                }

                text(c, tr("开始计时"), left + pad, top + dp(92), 10.5f, colSub, false,
                        Paint.Align.LEFT, a, w - 2 * pad);
                float tw2 = (w - 2 * pad - dp(10) * 2) / 3f;
                int[] mins = {1, 3, 5};
                for (int i = 0; i < 3; i++) {
                    final int m = mins[i];
                    btns.add(mkBtn(left + pad + i * (tw2 + dp(10)), top + dp(104), tw2, dp(32),
                            Loc.fmt(getContext(), "%d 分钟", m), 0,
                            new Runnable() { public void run() { runQuick(new Runnable() { public void run() { IslandActions.startTimer(m * 60); } }); } }, false));
                }
                drawBtnRow(c, a);
                break;
            }
        }
    }

    /** 快捷面板动作：先收起展开卡片，再执行动作，避免临时状态恢复时跳回音乐/视频展开卡 */
    private void runQuick(Runnable act) {
        if (expanded) collapse();
        act.run();
    }

    // ================= 蓝牙电量卡 =================

    private void drawBtCard(Canvas c, float left, float top, float w, float h, float a) {
        float pad = dp(18);
        drawCardBg(c, left, top, w, h, a);
        drawChevron(c, left + pad + dp(5), top + dp(27), dp(7f), colText, a * 0.7f);
        text(c, tr("蓝牙设备"), left + pad + dp(20), top + dp(27), 9.5f, colText,
                false, Paint.Align.LEFT, a * 0.72f, w - 2 * pad - dp(40));
        Btn close = mkBtn(left + pad - dp(6), top + dp(12), dp(64), dp(30), "", 0,
                new Runnable() { public void run() { collapse(); } }, false);
        close.style = 4;
        btns.add(close);

        List<BtDevices.Dev> devs = BtDevices.devices();
        if (devs.isEmpty()) {
            text(c, tr("未连接蓝牙设备"), left + w / 2f, top + h / 2f + dp(6), 12f, colSub,
                    false, Paint.Align.CENTER, a, w - 2 * pad);
            return;
        }
        int n = Math.min(4, devs.size());
        float rowH = dp(38);
        float y0 = top + dp(52);
        for (int i = 0; i < n; i++) {
            BtDevices.Dev d = devs.get(i);
            float cy = y0 + rowH * i + rowH / 2f;
            float ringC = left + pad + dp(15);
            float rr = dp(13);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(2.6f));
            p.setColor(colTrack);
            p.setAlpha((int) (255 * a));
            c.drawCircle(ringC, cy, rr, p);
            if (d.level >= 0) {
                int col = d.level <= 20 ? 0xFFFF453A : (d.level <= 50 ? 0xFFFFB300 : accentUi);
                p.setColor(col);
                p.setAlpha((int) (255 * a));
                hpArc.set(ringC - rr, cy - rr, ringC + rr, cy + rr);
                c.drawArc(hpArc, -90f, 360f * d.level / 100f, false, p);
            }
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
            int iconCol = d.level >= 0 ? colText : colSub;
            if (d.pen) drawLucide(c, 1, ringC, cy, dp(15), iconCol, a);
            else if (d.headphone) drawLucide(c, 0, ringC, cy, dp(15), iconCol, a);
            else drawLucide(c, 2, ringC, cy, dp(14), iconCol, a);
            float tx0 = ringC + rr + dp(12);
            text(c, d.name, tx0, cy - (d.level >= 0 ? dp(6) : 0), 12.5f, colText,
                    false, Paint.Align.LEFT, a, left + w - pad - tx0);
            if (d.level >= 0) {
                text(c, d.level + "%", tx0, cy + dp(9), 9.5f, colSub,
                        false, Paint.Align.LEFT, a, left + w - pad - tx0);
            }
        }
        if (devs.size() > 4) {
            text(c, Loc.fmt(getContext(), "…还有 %d 台设备", devs.size() - 4),
                    left + w / 2f, y0 + rowH * 4 + dp(10), 9.5f, colSub,
                    false, Paint.Align.CENTER, a, w - 2 * pad);
        }
    }

    /** 触控笔图标：斜杆 + 笔尖圆点 */
    private void drawPenIcon(Canvas c, float cx, float cy, float s, int color, float a) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.34f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        p.setAlpha((int) (255 * a));
        c.drawLine(cx - s * 0.55f, cy + s * 0.55f, cx + s * 0.45f, cy - s * 0.45f, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(cx + s * 0.62f, cy - s * 0.62f, s * 0.20f, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setAlpha(255);
    }

    private void drawCardBg(Canvas c, float left, float top, float w, float h, float a) {
        int pbg = st.panelBg();
        if (pbg == SettingsStore.PANEL_BG_NONE) {
        } else if (pbg == SettingsStore.PANEL_BG_SOLID) {
            dstRect.set(left, top, left + w, top + h);
            p.setShader(null);
            p.setColor(st.panelBgColor());
            p.setAlpha((int) (255 * a * st.bgAlpha()));
            c.drawRect(dstRect, p);
            p.setAlpha(255);
        } else {
            drawMusicBackdrop(c, left, top, w, h, a);
        }
    }

    /** 点小球展开蓝牙电量卡 */
    private void openBt() {
        eng.beginOpen();
        IslandActions.cancelTransientRestore();
        expanded = true;
        ctl.viewExpanded = true;   // 同步给后台：展开期间媒体刷新不抢切状态
        ctl.setState(IslandController.ST_BT, 0);
        retargetAll();
        startLoop();
    }

    // ================= 音乐卡（模糊封面 + 模糊歌词） =================

    private void drawMusicCard(Canvas c, float left, float top, float w, float h, float a) {
        float pad = dp(18);
        int pbg = st.panelBg();
        if (pbg == SettingsStore.PANEL_BG_NONE) {
            // 透明卡片：音乐卡片本身也不铺底
        } else if (pbg == SettingsStore.PANEL_BG_SOLID) {
            dstRect.set(left, top, left + w, top + h);
            p.setShader(null);
            p.setColor(st.panelBgColor());
            p.setAlpha((int) (255 * a * st.bgAlpha()));
            c.drawRect(dstRect, p);
            p.setAlpha(255);
        } else {
            drawMusicBackdrop(c, left, top, w, h, a);
        }

        // 顶部：收起箭头 + 应用名 + 耳机徽章 + 律动条
        drawChevron(c, left + pad + dp(5), top + dp(27), dp(7f), colText, a * 0.7f);
        String appLbl = ctl.appLabel == null ? tr("正在播放") : ctl.appLabel;
        text(c, appLbl, left + pad + dp(20), top + dp(27),
                9.5f, colText, false, Paint.Align.LEFT, a * 0.72f, w - 2 * pad - dp(56));
        if (playMorph > 0.01f) drawBars(c, left + w - pad - dp(6), top + dp(27), a * playMorph);
        // 音频输出为耳机时：徽章挂右上角、律动条左侧，纯展示不可点；暂停不清空（输出没变就一直挂着）
        {
            String hp = headphoneName();
            if (hp != null) {
                float iconS = dp(5.4f);
                float fixed = dp(10) + iconS * 2 + dp(6) + dp(10);
                float badgeRight = left + w - pad - dp(6) - dp(17);   // 律动条左缘再留 8dp
                float avail = badgeRight - (left + pad + dp(20) + widthOf(appLbl, 9.5f, false)) - fixed - dp(8);
                if (avail >= dp(8)) {
                    tx.setTextSize(spx(9.5f));
                    tx.setTypeface(tfNormal);
                    CharSequence name = TextUtils.ellipsize(hp, tx, Math.min(avail, dp(90)),
                            TextUtils.TruncateAt.END);
                    float bw = fixed + widthOf(name, 9.5f, false);
                    float bx = badgeRight - bw;
                    float bh = dp(20);
                    // 只要边缘：透明中底 + 1dp 描边
                    p.setShader(null);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1f, dp(1f)));
                    p.setColor(0x66FFFFFF);
                    p.setAlpha((int) (255 * a));
                    c.drawRoundRect(bx, top + dp(27) - bh / 2f, bx + bw, top + dp(27) + bh / 2f,
                            bh / 2f, bh / 2f, p);
                    p.setStyle(Paint.Style.FILL);
                    p.setAlpha(255);
                    float icx = bx + dp(10) + iconS;
                    drawLucide(c, 0, icx, top + dp(27), iconS * 1.7f, colSub, a);
                    text(c, name, icx + iconS + dp(6), top + dp(27), 9.5f, colSub,
                            false, Paint.Align.LEFT, a, widthOf(name, 9.5f, false) + dp(6));
                } else {
                    Diag.log("badge", "skipped: avail=" + avail + " appLbl=" + appLbl + " hp=" + hp, null);
                }
            } else {
                Diag.log("badge", "no audio output headphone route", null);
            }
        }

        Btn close = mkBtn(left + pad - dp(6), top + dp(12), dp(64), dp(30), "", 0,
                new Runnable() { public void run() { collapse(); } }, false);
        close.style = 4;
        btns.add(close);

        // 封面（略缩小；右下角轻附当前启用的应用图标，收起态不放应用图标）
        float art = dp(78);
        RectF artR = new RectF(left + pad, top + dp(48), left + pad + art, top + dp(48) + art);
        drawArt(c, artR, dp(13), a);
        Bitmap appIc = appIcon();
        if (appIc != null) {
            float bs = dp(22);
            RectF badgeR = new RectF(artR.right - bs + dp(4), artR.bottom - bs + dp(4),
                    artR.right + dp(4), artR.bottom + dp(4));
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF111116);
            p.setAlpha((int) (255 * a));
            c.drawRoundRect(badgeR, dp(6), dp(6), p);
            drawBitmapCropped(c, appIc, badgeR, dp(6), a);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1f, dp(1f)));
            p.setColor(0x66FFFFFF);
            p.setAlpha((int) (255 * a));
            c.drawRoundRect(badgeR, dp(6), dp(6), p);
            p.setStyle(Paint.Style.FILL);
            p.setAlpha(255);
        }
        Btn cover = mkBtn(artR.left, artR.top, artR.width(), artR.height(), "", 0,
                new Runnable() { @Override public void run() {
                    String pkg = ctl.mediaPkg;
                    if (pkg == null) return;
                    try {
                        Intent i = getContext().getPackageManager().getLaunchIntentForPackage(pkg);
                        if (i != null) {
                            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                            getContext().startActivity(i);
                            collapse();   // 唤起播放器后卡片退回单行小胶囊
                        }
                    } catch (Throwable ignored) {}
                } }, false);
        cover.style = 4;
        btns.add(cover);

        // 歌词（封面右侧）
        float lx = artR.right + dp(12);
        float lw = left + w - pad - lx;
        if (st.lyricsLines() == 0) {
            // 单行模式：标题 + 单句歌词放在原多行歌词区域，字号更大；下方只保留进度条与播放三键
            text(c, ctl.trackTitle == null ? tr("未知曲目") : ctl.trackTitle, lx, top + dp(60), st.songTitleSp(),
                    colText, true, Paint.Align.LEFT, a, lw);
            text(c, ctl.trackArtist == null ? "" : ctl.trackArtist, lx, top + dp(82), st.songArtistSp(),
                    colSub, false, Paint.Align.LEFT, a, lw);
            // 歌词与歌名/歌手左对齐并右移，避开封面正下方区域（封面正下方留空）
            drawLyrics(c, lx, top + dp(94), lw, dp(44), a);
        } else {
            drawLyrics(c, lx, top + dp(42), lw, dp(102), a);
            float ty = top + dp(158);
            text(c, ctl.trackTitle == null ? tr("未知曲目") : ctl.trackTitle, left + pad, ty, st.songTitleSp(),
                    colText, true, Paint.Align.LEFT, a, w - 2 * pad);
            text(c, ctl.trackArtist == null ? "" : ctl.trackArtist, left + pad, ty + dp(21), st.songArtistSp(),
                    colSub, false, Paint.Align.LEFT, a, w - 2 * pad);
        }

        // 进度
        float py = top + dp(st.lyricsLines() == 0 ? 146 : 196);
        float pw = w - 2 * pad;
        seekBar.set(left + pad, py - dp(3), left + w - pad, py + dp(5));
        seekHit.set(left + pad - dp(8), py - dp(16), left + w - pad + dp(8), py + dp(11));

        float prog = 0f;
        if (ctl.songDuration > 0) {
            prog = seekDrag ? seekFrac
                    : Math.min(1f, Math.max(0f, ctl.estPosition() / (float) ctl.songDuration));
        }
        setFill(colTrack, a);
        c.drawRoundRect(left + pad, py, left + w - pad, py + dp(3), dp(1.5f), dp(1.5f), p);
        if (prog > 0.002f) {
            p.setColor(onMusic());
            p.setAlpha((int) (240 * a));
            c.drawRoundRect(left + pad, py, left + pad + pw * prog, py + dp(3),
                    dp(1.5f), dp(1.5f), p);
        }
        if (ctl.songDuration > 0) {
            float kx = left + pad + pw * prog;
            p.setColor(onMusic());
            p.setAlpha((int) (255 * a));
            c.drawCircle(kx, py + dp(1.5f), seekDrag ? dp(6) : dp(3.6f), p);
        }

        long shownPos = ctl.songDuration > 0
                ? (seekDrag ? (long) (seekFrac * ctl.songDuration) : ctl.estPosition()) : 0;
        text(c, fmtMs(shownPos), left + pad, py + dp(15), 8.5f, colSub, false,
                Paint.Align.LEFT, a, dp(60));
        if (ctl.songDuration > 0) {
            text(c, "-" + fmtMs(Math.max(0, ctl.songDuration - shownPos)), left + w - pad,
                    py + dp(15), 8.5f, colSub, false, Paint.Align.RIGHT, a, dp(70));
        }

        // 控制：上一首 / 白色圆形播放键 / 下一首（整体略左移，给右下角自定义动作留位）
        float by = top + dp(st.lyricsLines() == 0 ? 196 : 232);
        float cx = left + w / 2f;
        Btn prev = mkBtn(cx - dp(95), by - dp(22), dp(46), dp(44), "", ICON_PREV,
                new Runnable() { public void run() { IslandActions.mediaPrev(); } }, false);
        prev.style = 4;
        btns.add(prev);
        Btn play = mkBtn(cx - dp(24), by - dp(24), dp(48), dp(48), "",
                ctl.playing ? ICON_PAUSE : ICON_PLAY,
                new Runnable() { public void run() { IslandActions.mediaToggle(); } }, false);
        play.style = 3;
        btns.add(play);
        Btn next = mkBtn(cx + dp(49), by - dp(22), dp(46), dp(44), "", ICON_NEXT,
                new Runnable() { public void run() { IslandActions.mediaNext(); } }, false);
        next.style = 4;
        btns.add(next);

        drawBtnRow(c, a);
    }

    /** 当前音频输出设备名：蓝牙 / 有线 / USB 耳机；内置扬声器等返回 null（2 秒缓存避免逐帧查询） */
    private String headphoneName() {
        long now = SystemClock.elapsedRealtime();
        if (audioRouteName != null && now - audioRouteAt < 2000L) return audioRouteName;
        audioRouteAt = now;
        audioRouteName = null;
        try {
            AudioManager am = (AudioManager) getContext().getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return null;
            for (AudioDeviceInfo d : am.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
                int t = d.getType();
                boolean hp = t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
                        || t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                        || t == AudioDeviceInfo.TYPE_WIRED_HEADSET
                        || t == AudioDeviceInfo.TYPE_USB_HEADSET
                        || t == AudioDeviceInfo.TYPE_USB_DEVICE
                        || t == AudioDeviceInfo.TYPE_USB_ACCESSORY;
                if (!hp) continue;
                String n = d.getProductName() != null ? d.getProductName().toString() : "";
                if (n.isEmpty()) {
                    n = tr(t == AudioDeviceInfo.TYPE_WIRED_HEADPHONES
                            || t == AudioDeviceInfo.TYPE_WIRED_HEADSET ? "有线耳机" : "蓝牙耳机");
                }
                audioRouteName = n;
                break;
            }
        } catch (Throwable ignored) {}
        return audioRouteName;
    }

    /** Lucide 图标（ISC 协议）：0 耳机 1 触控笔 2 蓝牙；stroke 矢量随 tint/alpha 绘制 */
    private void drawLucide(Canvas c, int which, float cx, float cy, float size, int tint, float a) {
        try {
            android.graphics.drawable.Drawable d;
            if (which == 0) {
                if (icHeadphones == null) icHeadphones = getContext().getDrawable(R.drawable.ic_headphones);
                d = icHeadphones;
            } else if (which == 1) {
                if (icPencil == null) icPencil = getContext().getDrawable(R.drawable.ic_pencil);
                d = icPencil;
            } else {
                if (icBluetooth == null) icBluetooth = getContext().getDrawable(R.drawable.ic_bluetooth);
                d = icBluetooth;
            }
            if (d == null) return;
            d = d.mutate();
            d.setTint(tint);
            d.setAlpha((int) (255 * clamp01(a)));
            int half = (int) (size / 2f);
            d.setBounds((int) (cx - half), (int) (cy - half), (int) (cx + half), (int) (cy + half));
            d.draw(c);
        } catch (Throwable ignored) {}
    }

    /** 耳机图标：上半弧头梁 + 左右耳罩 */
    private void drawHeadsetIcon(Canvas c, float cx, float cy, float s, int color, float a) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.34f);
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        p.setAlpha((int) (255 * a));
        hpArc.set(cx - s, cy - s * 0.2f, cx + s, cy + s * 1.8f);
        c.drawArc(hpArc, 180f, 180f, false, p);
        p.setStyle(Paint.Style.FILL);
        float cupW = s * 0.62f;
        hpArc.set(cx - s - cupW / 2f, cy + s * 0.35f, cx - s + cupW / 2f, cy + s * 1.55f);
        c.drawRoundRect(hpArc, cupW / 2f, cupW / 2f, p);
        hpArc.set(cx + s - cupW / 2f, cy + s * 0.35f, cx + s + cupW / 2f, cy + s * 1.55f);
        c.drawRoundRect(hpArc, cupW / 2f, cupW / 2f, p);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    /** 卡片底：封面高斯模糊 + 主题化蒙版（浅色主题压白，深色主题压暗） */
    private void drawMusicBackdrop(Canvas c, float left, float top, float w, float h, float a) {
        dstRect.set(left, top, left + w, top + h);
        Bitmap art = ctl.albumArt != null ? ctl.albumArt : baseCover();
        if (art != null) {
            Bitmap sm = thumbnail(art);
            if (sm != null) {
                p.setShader(null);
                p.setAlpha((int) (255 * a));
                p.setFilterBitmap(true);
                p.setColorFilter(satFilter());
                c.drawBitmap(sm, null, dstRect, p);
                p.setColorFilter(null);
                p.setFilterBitmap(false);
            }
        } else {
            int accent = ctl.accentColor;
            p.setShader(new LinearGradient(left, top, left + w, top + h,
                    new int[]{mix(accent, 0xFFFFFFFF, 0.22f), mix(accent, 0xFF120F14, 0.62f)},
                    null, Shader.TileMode.CLAMP));
            p.setAlpha((int) (255 * a));
            c.drawRect(dstRect, p);
            p.setShader(null);
        }

        // 一点主色薄雾，让整块更「有颜色」，而不是灰
        p.setShader(null);
        p.setColor((ctl.accentColor & 0xFFFFFF) | 0x30000000);
        p.setAlpha((int) (0x30 * a));
        c.drawRect(dstRect, p);

        if (theme == SettingsStore.THEME_LIGHT) {
            p.setShader(new LinearGradient(0, top, 0, top + h,
                    new int[]{0x8CFFFFFF, 0xB4FFFDFA, 0xE0FFFFFF}, null, Shader.TileMode.CLAMP));
        } else {
            p.setShader(new LinearGradient(0, top, 0, top + h,
                    new int[]{0x26000000, 0x480A060F, 0x990A060F}, null, Shader.TileMode.CLAMP));
        }
        p.setAlpha((int) (255 * a));
        c.drawRect(dstRect, p);
        p.setShader(null);
        p.setAlpha(255);
    }

    private final Paint fadePaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private android.graphics.ColorFilter satFilter;

    /** 提饱和 + 压亮度：让模糊背景有「杂志级」的色彩，而不是一片灰 */
    private android.graphics.ColorFilter satFilter() {
        if (satFilter != null) return satFilter;
        try {
            android.graphics.ColorMatrix cm = new android.graphics.ColorMatrix();
            cm.setSaturation(2.1f);
            android.graphics.ColorMatrix dim = new android.graphics.ColorMatrix(new float[]{
                    0.58f, 0, 0, 0, 10,
                    0, 0.58f, 0, 0, 10,
                    0, 0, 0.58f, 0, 12,
                    0, 0, 0, 1, 0});
            cm.postConcat(dim);
            satFilter = new android.graphics.ColorMatrixColorFilter(cm);
        } catch (Throwable t) {
            satFilter = null;
        }
        return satFilter;
    }

    /** 缩略图：降采样后再做盒式模糊，画的时候线性拉伸 → 廉价高斯 */
    private Bitmap thumbnail(Bitmap art) {
        int key = System.identityHashCode(art);
        if (bgBlur != null && key == bgBlurKey) return bgBlur;
        try {
            int tw = 28;
            int th = Math.max(16, Math.round(tw * art.getHeight() / (float) Math.max(1, art.getWidth())));
            Bitmap small = Bitmap.createScaledBitmap(art, tw, th, true);
            bgBlur = Blur.boxBlur(small, 2, 3);
            bgBlurKey = key;
            return bgBlur;
        } catch (Throwable t) {
            return art;
        }
    }

    /**
     * 封面右侧的歌词窗：整列跟着播放位置连续上移（不是一句一句硬跳）。
     * 越靠近中心越清晰、越亮；离开中心的句子渐糊渐淡，窗口上下边缘再过一层淡出。
     */
    /** 展开卡片显示当前原歌词；若歌词源带译文且开启「展开显示译文」，在其下方附一行译文 */
    private void drawLyrics(Canvas c, float x, float yTop, float width, float height, float a) {
        // 播放器标题里自带的 lyrics（「歌名 | 歌词」）优先，直接显示这句，不依赖在线匹配
        String embedded = ctl.trackEmbeddedLyric;
        if (embedded != null && !embedded.isEmpty()) {
            float sc = st.lyricsFontScale();
            float centerY = yTop + height / 2f;
            int save = c.save();
            c.clipRect(x - dp(2), yTop, x + width + dp(6), yTop + height);
            text(c, embedded, x, centerY, st.lyricLineSp(), colText, false,
                    Paint.Align.LEFT, a, width + dp(6));
            c.restoreToCount(save);
            return;
        }
        String[] ls = Lyrics.lines;
        float centerY = yTop + height / 2f;
        if (ls == null || ls.length == 0) return;   // 无歌词时不显示「暂无歌词」占位字样
        long pos = ctl.estPosition();
        int idx = Lyrics.indexAtExact(pos);
        if (idx < 0) idx = 0;
        if (idx >= ls.length) idx = ls.length - 1;
        String line = ls[idx];
        if (line == null || line.isEmpty()) return;

        float sc = st.lyricsFontScale();
        String trLine = st.lyricsTranslation() && Lyrics.translations != null
                && idx < Lyrics.translations.length ? Lyrics.translations[idx] : null;
        boolean hasTr = trLine != null && !trLine.isEmpty();
        float yMain = centerY - (hasTr ? dp(10) : 0);
        float textW = width + dp(6);
        int save = c.save();
        c.clipRect(x - dp(2), yTop, x + width + dp(6), yTop + height);
        if (st.lyricsLines() == 1) {
            // 多行模式：按时间戳直接定位当前句，上下句虚化（整首解析缓存后无需逐帧匹配）
            float lineH = dp(24);
            int first = Math.max(0, idx - 2), last = Math.min(ls.length - 1, idx + 3);
            for (int i = first; i <= last; i++) {
                String ln = ls[i];
                if (ln == null || ln.isEmpty()) continue;
                float d = i - idx;
                float ly = centerY + d * lineH;
                if (ly < yTop - lineH || ly > yTop + height + lineH) continue;
                float al = a * (1f - 0.30f * Math.min(2f, Math.abs(d)));
                al *= clamp01((ly - yTop) / dp(13));
                al *= clamp01((yTop + height - ly) / dp(13));
                if (al <= 0.02f) continue;
                float k = clamp01((Math.abs(d) - 1.02f) / 0.38f);
                if (k < 0.995f) text(c, ln, x, ly, st.lyricLineSp(), colText, false, Paint.Align.LEFT, al * (1f - k), textW);
                if (k > 0.005f) drawBlurLine(c, ln, x, ly, st.lyricLineSp(), colText, al * k, textW);
                if (i == idx && hasTr) {
                    text(c, trLine, x, ly + dp(15), st.lyricTransSp(), colSub, false,
                            Paint.Align.LEFT, al, textW);
                }
            }
            c.restoreToCount(save);
            return;
        }
        long[][] wt = Lyrics.wordTimes;
        if (wt != null && idx < wt.length && wt[idx] != null && wt[idx].length == line.length()) {
            int n = 0;
            while (n < line.length() && wt[idx][n] <= pos) n++;
            text(c, line, x, yMain, st.lyricLineSp(), colSub, false, Paint.Align.LEFT, a * 0.85f, textW);
            if (n > 0) {
                String prefix = line.substring(0, n);
                text(c, prefix, x, yMain, st.lyricLineSp(), onMusic(), true, Paint.Align.LEFT, a, textW);
                float px = x + widthOf(prefix, st.lyricLineSp(), true);
                p.setColor(accentUi);
                p.setAlpha((int) (170 * a));
                c.drawCircle(px, yMain + dp(8), dp(1.6f), p);
                p.setAlpha(255);
            }
        } else {
            text(c, line, x, yMain, st.lyricLineSp(), colText, false, Paint.Align.LEFT, a, textW);
        }
        if (hasTr) {
            text(c, trLine, x, centerY + dp(13), st.lyricTransSp(), colSub, false,
                    Paint.Align.LEFT, a * 0.85f, textW);
        }
        c.restoreToCount(save);
    }

    /**
     * 当前句索引 + 已上滑的行数（0 = 停在正中）。
     * 平时保持在正中，只在距下一句不足 0.42 秒时用缓动滑上去，
     * 换句那一刻 e 从 1 接上 0，整列位移连续、不会跳。
     */
    float[] lyricScroll(long pos) {
        int idx = Lyrics.indexAtExact(pos);
        if (idx < 0) idx = 0;
        float e = 0f;
        long[] tm = Lyrics.times;
        if (tm != null && idx + 1 < tm.length) {
            long t0 = tm[idx], t1 = tm[idx + 1];
            long dur = Math.min(420L, Math.max(120L, (t1 - t0) / 2));
            long left = t1 - pos;
            if (left < dur) {
                e = clamp01(1f - Math.max(0L, left) / (float) dur);
                e = e * e * (3f - 2f * e);
            }
        }
        return new float[]{idx, e};
    }

    /** 没有歌词时的静默占位：匹配中用呼吸圆点，确认没有才写字（避免切歌时闪一行「加载」） */
    private void drawLyricPlaceholder(Canvas c, float x, float cy, float width, float a) {
        boolean loading = Lyrics.status == 1;
        if (loading) {
            double t = frameClock / 1000.0;
            for (int i = 0; i < 3; i++) {
                float ph = (float) (0.5 + 0.5 * Math.sin(t * 3.4 - i * 0.8));
                p.setShader(null);
                p.setColor(colText);
                p.setAlpha((int) (255 * a * (0.18f + 0.42f * ph)));
                float dx = x + dp(3) + i * dp(7);
                c.drawCircle(dx, cy, dp(2.1f), p);
            }
            p.setAlpha(255);
        } else {
            int col = isLightTheme() ? 0x73000000 : 0x73FFFFFF;
            text(c, tr("暂无歌词"), x, cy, 11f, col, false, Paint.Align.LEFT, a * 0.95f, width);
        }
    }

    /** 一行「高斯模糊」的歌词：0.7 倍尺寸绘制 + 盒式模糊，再放大 —— 比整句降采样清楚得多 */
    private void drawBlurLine(Canvas c, String s, float x, float cy, float sp, int color,
                              float alpha, float maxW) {
        if (s == null || s.isEmpty() || alpha <= 0.02f) return;
        Bitmap bm = blurLineBitmap(s, sp, color, maxW);
        if (bm == null) return;
        float sc = BLUR_SCALE;
        float dw = bm.getWidth() / sc;
        float dh = bm.getHeight() / sc;
        float ox = BLUR_PAD / sc;   // 位图左边缘到文字原点的距离
        dstRect.set(x - ox, cy - dh / 2f, x - ox + dw, cy + dh / 2f);
        p.setShader(null);
        p.setFilterBitmap(true);
        p.setAlpha((int) (255 * clamp01(alpha)));
        c.drawBitmap(bm, null, dstRect, p);
        p.setFilterBitmap(false);
        p.setAlpha(255);
    }

    private static final float BLUR_SCALE = 1.0f;
    private static final int BLUR_PAD = 10;

    private Bitmap blurLineBitmap(String s, float sp, int color, float maxW) {
        String key = sp + "|" + color + "|" + ((int) maxW) + "|" + s;
        Bitmap cached = lineCache.get(key);
        if (cached != null) return cached;
        try {
            TextPaint tp = new TextPaint(Paint.ANTI_ALIAS_FLAG);
            tp.setTypeface(tfNormal);
            tp.setTextSize(spx(sp) * BLUR_SCALE);
            tp.setColor(color);
            String txt = TextUtils.ellipsize(s, tp, dp(maxW) * BLUR_SCALE,
                    TextUtils.TruncateAt.END).toString();
            float tw = tp.measureText(txt);
            Paint.FontMetrics fm = tp.getFontMetrics();
            int padPx = BLUR_PAD;
            int bw = Math.max(4, (int) Math.ceil(tw) + padPx * 2);
            int bh = Math.max(4, (int) Math.ceil(fm.descent - fm.ascent) + padPx * 2);
            Bitmap raw = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas cc = new Canvas(raw);
            cc.drawText(txt, padPx, padPx - fm.ascent, tp);
            Bitmap out = Blur.boxBlur(raw, 1, 1);
            lineCache.put(key, out);
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 从专辑封面提取主色并与主题强调色融合（带缓存，避免逐帧采样） */
    private Bitmap artTintBm;
    private int artTintVal = 0;
    private int blendColor(int c1, int c2, float t) {
        int r = (int) (Color.red(c1) * (1 - t) + Color.red(c2) * t);
        int g = (int) (Color.green(c1) * (1 - t) + Color.green(c2) * t);
        int b = (int) (Color.blue(c1) * (1 - t) + Color.blue(c2) * t);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
    private int artTint() {
        Bitmap bm = ctl.albumArt != null ? ctl.albumArt : baseCover();
        if (bm == null || bm.isRecycled()) return accentUi;
        if (bm == artTintBm && artTintVal != 0) return artTintVal;
        artTintBm = bm;
        try {
            int w = bm.getWidth(), h = bm.getHeight();
            int step = Math.max(1, Math.min(w, h) / 16);
            long r = 0, g = 0, b = 0, n = 0;
            for (int y = 0; y < h; y += step) {
                for (int x = 0; x < w; x += step) {
                    int c = bm.getPixel(x, y);
                    int cr = Color.red(c), cg = Color.green(c), cb = Color.blue(c);
                    int mx = Math.max(cr, Math.max(cg, cb)), mn = Math.min(cr, Math.min(cg, cb));
                    if (mx - mn < 24) continue;   // 跳过灰白像素，取有色彩的部分
                    r += cr; g += cg; b += cb; n++;
                }
            }
            if (n > 0) {
                int avg = 0xFF000000 | ((int) (r / n) << 16) | ((int) (g / n) << 8) | (int) (b / n);
                artTintVal = blendColor(avg, accentUi, 0.25f);
                return artTintVal;
            }
        } catch (Throwable ignored) {}
        artTintVal = accentUi;
        return artTintVal;
    }
    /** 律动条配色：封面取色为主，与主题强调色协调，每根条略有明暗变化 */
    private int rhythmColor(int i) {
        int base = artTint();
        if (theme == SettingsStore.THEME_LIGHT) base = blendColor(base, 0xFF000000, 0.28f);
        if (i == 1) return blendColor(base, 0xFFFFFFFF, 0.22f);
        if (i == 2) return blendColor(base, accentUi, 0.40f);
        return base;
    }

    /** 展开卡律动条：底色已是主题色，用中性灰避免叠色，折叠态才用封面取色 */
    private void drawBars(Canvas c, float right, float cy, float a) {
        double t = frameClock / 1000.0;
        for (int i = 0; i < 3; i++) {
            float f = (float) (0.35 + 0.65 * Math.abs(Math.sin(t * 5.2 + i * 1.1)));
            float bh = dp(3) + dp(9) * f;
            p.setColor(colSub);
            p.setAlpha((int) ((150 + i * 20) * a));
            float bx = right - (2 - i) * dp(5);
            c.drawRoundRect(bx - dp(1.2f), cy - bh / 2f, bx + dp(1.2f), cy + bh / 2f, dp(1.2f), dp(1.2f), p);
        }
        p.setAlpha(255);
    }

    private void drawChevron(Canvas c, float cx, float cy, float size, int color, float a) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(dp(1.6f), dp(1.6f)));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setColor(color);
        p.setAlpha((int) (255 * clamp01(a)));
        Path pp = new Path();
        pp.moveTo(cx - size, cy - size * 0.45f);
        pp.lineTo(cx, cy + size * 0.5f);
        pp.lineTo(cx + size, cy - size * 0.45f);
        c.drawPath(pp, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
        p.setAlpha(255);
    }

    private Btn mkBtnAccent(float l, float t, float w, float h, String label, int icon, Runnable act) {
        Btn b = new Btn(label, icon, act, true, false);
        b.b.set(l, t, l + w, t + h);
        return b;
    }

    private Btn mkBtn(float l, float t, float w, float h, String label, int icon, Runnable act, boolean danger) {
        Btn b = new Btn(label, icon, act, false, danger);
        b.b.set(l, t, l + w, t + h);
        return b;
    }

    private void drawBtnRow(Canvas c, float a) {
        for (int i = 0; i < btns.size(); i++) {
            Btn b = btns.get(i);
            boolean pressed = i == gs.pressedIdx || (i == releasingIdx
                    && Math.abs(eng.pressS.position - 1f) > 0.004f);
            // 只在局部绘制矩形上做缩放，绝不写回 b.b：b.b 是命中区与下一帧缩放的基准
            RectF r = b.b;
            if (pressed) {
                float sc = Math.min(1.12f, Math.max(0.90f, (float) eng.pressS.position));
                float cx0 = b.b.centerX(), cy0 = b.b.centerY();
                btnDraw.set(cx0 - b.b.width() * sc / 2f, cy0 - b.b.height() * sc / 2f,
                        cx0 + b.b.width() * sc / 2f, cy0 + b.b.height() * sc / 2f);
                r = btnDraw;
            }
            float rad = r.height() / 2f;
            // 快捷面板第一排按钮使用强调色着色（全局主色或分应用强调色都会生效）
            boolean quickTint = expanded && ctl.state == IslandController.ST_QUICK && b.style == 0;

            int fill;
            switch (b.style) {
                case 1: fill = accentUi; break;
                case 2: fill = 0x33FF453A; break;
                case 3: fill = onMusic(); break;
                case 4: fill = pressed ? 0x22FFFFFF : 0; break;
                default:
                    fill = quickTint
                            ? ((accentUi & 0x00FFFFFF) | ((pressed ? 0x66 : 0x3D) << 24))
                            : (pressed ? colBtnPressed : colBtn);
                    break;
            }
            if (fill != 0) {
                setFill(fill, a);
                c.drawRoundRect(r, rad, rad, p);
                if (coverBgOn && b.style == 0) {
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(Math.max(1f, dp(0.7f)));
                    p.setColor(isLightTheme() ? 0x22000000 : 0x2EFFFFFF);
                    p.setAlpha((int) (255 * a));
                    c.drawRoundRect(r, rad, rad, p);
                    p.setStyle(Paint.Style.FILL);
                }
            }

            // 胶囊按钮点击水波纹：以触点为圆心在圆角按钮内扩散并淡出
            if (st.uiRipple() && i == rippleIdx) {
                long el = android.os.SystemClock.uptimeMillis() - rippleStartMs;
                if (el >= 0 && el < RIPPLE_MS) {
                    float t = el / (float) RIPPLE_MS;
                    float ease = 1f - (float) Math.pow(1f - t, 3);
                    float maxR = (float) Math.hypot(
                            Math.max(rippleX - r.left, r.right - rippleX),
                            Math.max(rippleY - r.top, r.bottom - rippleY)) + dp(2f);
                    int baseCol = fill != 0 ? fill : (isLightTheme() ? 0xFF000000 : 0xFFFFFFFF);
                    int lum = (((baseCol >> 16) & 0xFF) * 299 + (((baseCol >> 8) & 0xFF) * 587)
                            + ((baseCol & 0xFF) * 114)) / 1000;
                    int rc = lum > 140 ? 0x33000000 : 0x44FFFFFF;
                    int save = c.save();
                    btnRipplePath.reset();
                    btnRipplePath.addRoundRect(r, rad, rad, Path.Direction.CW);
                    c.clipPath(btnRipplePath);
                    p.setShader(null);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(rc);
                    p.setAlpha((int) (((rc >>> 24) & 0xFF) * (1f - t) * clamp01(a)));
                    c.drawCircle(rippleX, rippleY, Math.max(1f, maxR * ease), p);
                    c.restoreToCount(save);
                    p.setAlpha(255);
                }
            }

            int textColor = b.style == 3 ? (isLightTheme() ? 0xFFFFFFFF : 0xFF111114)
                    : b.style == 1 ? Color.WHITE
                    : b.style == 2 ? colDanger : colText;

            boolean iconOnly = b.label == null || b.label.isEmpty();
            if (iconOnly && b.icon != 0) {
                float size = b.style == 3 ? dp(18) : dp(17);
                drawIcon(c, b.icon, r.centerX(), r.centerY(), size, textColor, a);
                continue;
            }

            if (b.style == 3) {
                // 播放↔暂停：两枚圆角图标交叉淡入淡出并轻微缩放，消除硬切
                float cx = r.centerX(), cy = r.centerY();
                float sz = r.height() * 0.44f;
                int icCol = isLightTheme() ? 0xFF15111A : 0xFFFFFFFF;
                float m = clamp01(playMorph);
                // 形变中段：三角形朝尖端方向微移，双竖条向左移一小下再弹回
                float shift = (float) Math.sin(Math.PI * m) * dp(3.5f);
                drawIcon(c, ICON_PLAY, cx + shift * 0.6f, cy, sz * (1f - 0.10f * m),
                        icCol, a * (1f - m));
                drawIcon(c, ICON_PAUSE, cx - shift * 0.6f, cy, sz * (0.90f + 0.10f * m),
                        icCol, a * m);
                continue;
            }
            if (b.icon != 0) {
                // 图标 + 文字整组居中：先量省略后的文字宽，再算整组起点，杜绝左右不对称
                float iconW = dp(12.5f), gap = dp(6);
                tx.setTextSize(spx(12.5f));
                tx.setTypeface(tfBold);
                CharSequence lbl = TextUtils.ellipsize(b.label, tx,
                        Math.max(dp(10), r.width() - dp(38)), TextUtils.TruncateAt.END);
                float tw = widthOf(lbl, 12.5f, true);
                float total = iconW + gap + tw;
                float x0 = r.centerX() - total / 2f;
                float iconCx = x0 + iconW / 2f;
                drawIcon(c, b.icon, iconCx, r.centerY(), iconW,
                        quickTint ? accentUi : textColor, a);
                text(c, lbl, x0 + iconW + gap, r.centerY(), 12.5f, textColor,
                        true, Paint.Align.LEFT, a, tw + dp(4));
            } else {
                text(c, b.label, r.centerX(), r.centerY(), 12.5f, textColor, true,
                        Paint.Align.CENTER, a, r.width() - dp(12));
            }
        }
    }

    // ================= 封面 =================

    /** 应用内置的「底层封面」：播放器不给图时用它兜底，而不是一块死板渐变 */
    private Bitmap baseCover() {
        if (!baseArtTried) {
            baseArtTried = true;
            try {
                baseArt = BitmapFactory.decodeResource(getResources(), R.drawable.base_cover_sq);
            } catch (Throwable ignored) {}
        }
        return baseArt;
    }

    private void drawArt(Canvas c, RectF r, float rad, float a) {
        Bitmap bm = ctl.albumArt != null ? ctl.albumArt : baseCover();
        if (bm == null) {
            // 用主题色生成柔和渐变占位，而不是死黑
            int accent = ctl.accentColor;
            if (artGrad == null || artGradColor != accent
                    || Math.abs(artGradW - r.width()) > 1 || Math.abs(artGradH - r.height()) > 1) {
                artGrad = new LinearGradient(r.left, r.top, r.right, r.bottom,
                        new int[]{mix(accent, 0xFFFFFFFF, 0.12f), mix(accent, 0xFF000000, 0.45f)},
                        null, Shader.TileMode.CLAMP);
                artGradColor = accent;
                artGradW = (int) r.width();
                artGradH = (int) r.height();
            }
            p.setShader(artGrad);
            p.setAlpha((int) (255 * a));
            c.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            drawNoteIcon(c, r.centerX(), r.centerY(), r.width() * 0.26f, 0xCCFFFFFF, a);
            return;
        }
        p.setColor(mix(ctl.accentColor, 0xFF000000, 0.3f));
        p.setAlpha((int) (255 * a));
        c.drawRoundRect(r, rad, rad, p);
        drawBitmapCropped(c, bm, r, rad, a);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1f, dp(0.8f)));
        p.setColor(0x22FFFFFF);
        p.setAlpha((int) (0x22 * a));
        c.drawRoundRect(r, rad, rad, p);
        p.setStyle(Paint.Style.FILL);
    }

    private final android.graphics.Rect srcRect = new android.graphics.Rect();

    /** 居中裁切绘制：用 src/dst 矩形，避免 canvas 变换与裁剪互相干扰 */
    private void drawBitmapCropped(Canvas c, Bitmap bm, RectF r, float rad, float a) {
        int bw = bm.getWidth(), bh = bm.getHeight();
        if (bw <= 0 || bh <= 0) return;
        float sc = Math.max(r.width() / bw, r.height() / bh);
        int sw = Math.min(bw, Math.max(1, (int) (r.width() / sc)));
        int sh = Math.min(bh, Math.max(1, (int) (r.height() / sc)));
        int sx = (bw - sw) / 2, sy = (bh - sh) / 2;
        srcRect.set(sx, sy, sx + sw, sy + sh);

        int save = c.save();
        path2.reset();
        path2.addRoundRect(r, rad, rad, Path.Direction.CW);
        c.clipPath(path2);
        p.setAlpha((int) (255 * a));
        c.drawBitmap(bm, srcRect, r, p);
        c.restoreToCount(save);
        p.setAlpha(255);
    }

    // ================= 图标 =================

    private void drawIcon(Canvas c, int icon, float x, float y, float size, int color, float a) {
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
        switch (icon) {
            case ICON_PLAY: drawPlayIcon(c, x, y, size, color, a); break;
            case ICON_PAUSE: drawPauseIcon(c, x, y, size, color, a); break;
            case ICON_PREV: drawSkipIcon(c, x, y, size, color, a, true); break;
            case ICON_NEXT: drawSkipIcon(c, x, y, size, color, a, false); break;
            case ICON_TORCH: drawTorch(c, x, y, size * 0.62f, color, a); break;
            case ICON_MOON: drawMoon(c, x, y, size * 0.6f, color, a); break;
            case ICON_BOLT: drawBolt(c, x, y, size * 0.52f, color, a); break;
            case ICON_HOURGLASS: drawHourglass(c, x, y, size * 0.5f, color, a); break;
            case ICON_HEADSET: drawHeadset(c, x, y, size * 0.5f, color, a); break;
            case ICON_BELL: drawBell(c, x, y, size * 0.5f, color, a); break;
            case ICON_CHECK: drawCheck(c, x, y, size * 0.5f, color, a); break;
            case ICON_LOCK: drawLock(c, x, y, size * 0.5f, color, a); break;
            case ICON_SHOT: drawShot(c, x, y, size * 0.5f, color, a); break;
            case ICON_SUN_PLUS: drawBrightness(c, x, y, size * 0.5f, color, a, true); break;
            case ICON_SUN_MINUS: drawBrightness(c, x, y, size * 0.5f, color, a, false); break;
            case ICON_HEART: drawHeart(c, x, y, size * 0.5f, color, a); break;
            case ICON_LYRICS: drawLyricsIcon(c, x, y, size * 0.5f, color, a); break;
            case ICON_TEMP: drawTempIcon(c, x, y, size * 0.5f, color, a); break;
            case ICON_ADB: drawAdbIcon(c, x, y, size * 0.55f, color, a); break;
        }
    }

    /** adb 无线调试：圆角终端框 + 命令提示符 */
    private void drawAdbIcon(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, s * 0.14f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        float l = x - s / 2f, t = y - s * 0.38f, r = x + s / 2f, b = y + s * 0.38f;
        c.drawRoundRect(l, t, r, b, s * 0.16f, s * 0.16f, p);
        p.setStrokeWidth(Math.max(1.2f, s * 0.13f));
        c.drawLine(l + s * 0.18f, y - s * 0.11f, l + s * 0.32f, y, p);
        c.drawLine(l + s * 0.32f, y, l + s * 0.18f, y + s * 0.11f, p);
        c.drawLine(l + s * 0.45f, y + s * 0.11f, r - s * 0.16f, y + s * 0.11f, p);
        p.setStyle(Paint.Style.FILL);
        p.setAlpha(255);
    }

    /** 收藏 / 喜欢：描边爱心 */
    private void drawHeart(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, s * 0.16f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path pp = new Path();
        pp.moveTo(x, y + s * 0.85f);
        pp.cubicTo(x - s * 1.45f, y - s * 0.05f, x - s * 0.78f, y - s * 1.05f, x, y - s * 0.35f);
        pp.cubicTo(x + s * 0.78f, y - s * 1.05f, x + s * 1.45f, y - s * 0.05f, x, y + s * 0.85f);
        c.drawPath(pp, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    /** 高温提醒：温度计 */
    private void drawTempIcon(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, s * 0.16f));
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawRoundRect(x - s * 0.24f, y - s * 0.92f, x + s * 0.24f, y + s * 0.55f,
                s * 0.24f, s * 0.24f, p);
        c.drawCircle(x, y + s * 0.72f, s * 0.34f, p);
        c.drawLine(x, y - s * 0.45f, x, y + s * 0.55f, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    /** 桌面歌词：方框 + 文字行（对应网易云通知栏右下角图标） */
    private void drawLyricsIcon(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, s * 0.15f));
        p.setStrokeCap(Paint.Cap.ROUND);
        float l = x - s * 0.92f, r = x + s * 0.92f, t = y - s * 0.78f, bt = y + s * 0.78f;
        c.drawRoundRect(l, t, r, bt, s * 0.22f, s * 0.22f, p);
        c.drawLine(l + s * 0.30f, y - s * 0.30f, r - s * 0.30f, y - s * 0.30f, p);
        c.drawLine(l + s * 0.30f, y + s * 0.05f, r - s * 0.48f, y + s * 0.05f, p);
        c.drawLine(l + s * 0.30f, y + s * 0.40f, r - s * 0.28f, y + s * 0.40f, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    /** 截屏图标：四角取景框 + 中心圆 */
    private void drawShot(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, s * 0.16f));
        p.setStrokeCap(Paint.Cap.ROUND);
        float r = s * 0.95f, k = s * 0.38f;
        float l = x - r, rt = x + r, t = y - r, bt = y + r;
        Path pp = new Path();
        pp.moveTo(l, t + k); pp.lineTo(l, t); pp.lineTo(l + k, t);
        pp.moveTo(rt - k, t); pp.lineTo(rt, t); pp.lineTo(rt, t + k);
        pp.moveTo(rt, bt - k); pp.lineTo(rt, bt); pp.lineTo(rt - k, bt);
        pp.moveTo(l + k, bt); pp.lineTo(l, bt); pp.lineTo(l, bt - k);
        c.drawPath(pp, p);
        c.drawCircle(x, y, s * 0.22f, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    /** 亮度图标：太阳轮廓 + 光芒，中间为加号或减号 */
    private void drawBrightness(Canvas c, float x, float y, float s, int color, float a, boolean plus) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, s * 0.16f));
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawCircle(x, y, s * 0.40f, p);
        for (int i = 0; i < 8; i++) {
            double ang = i * Math.PI / 4.0;
            float cs = (float) Math.cos(ang), sn = (float) Math.sin(ang);
            c.drawLine(x + cs * s * 0.68f, y + sn * s * 0.68f,
                    x + cs * s * 0.98f, y + sn * s * 0.98f, p);
        }
        c.drawLine(x - s * 0.20f, y, x + s * 0.20f, y, p);
        if (plus) c.drawLine(x, y - s * 0.20f, x, y + s * 0.20f, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawLock(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.2f, s * 0.26f));
        c.drawArc(x - s * 0.52f, y - s * 1.15f, x + s * 0.52f, y + s * 0.25f, 200, 140, false, p);
        p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(x - s * 0.78f, y - s * 0.25f, x + s * 0.78f, y + s * 0.95f,
                s * 0.22f, s * 0.22f, p);
        p.setColor(0xFF111114);
        p.setAlpha((int) (220 * a));
        c.drawCircle(x, y + s * 0.3f, s * 0.17f, p);
        c.drawRoundRect(x - s * 0.07f, y + s * 0.3f, x + s * 0.07f, y + s * 0.62f,
                s * 0.07f, s * 0.07f, p);
    }

    private static final int ICON_BOLT = 7, ICON_HOURGLASS = 8, ICON_HEADSET = 9,
            ICON_BELL = 10, ICON_CHECK = 11;

    private void drawPlayIcon(Canvas c, float x, float y, float s, int color, float a) {
        Path pp = new Path();
        pp.moveTo(x - s * 0.34f, y - s * 0.55f);
        pp.lineTo(x + s * 0.52f, y);
        pp.lineTo(x - s * 0.34f, y + s * 0.55f);
        pp.close();
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.FILL_AND_STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Math.max(1f, s * 0.12f));
        c.drawPath(pp, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeJoin(Paint.Join.MITER);
    }

    private void drawPauseIcon(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        float bw = s * 0.19f, bh = s * 0.98f;
        c.drawRoundRect(x - s * 0.30f - bw / 2, y - bh / 2, x - s * 0.30f + bw / 2, y + bh / 2, bw / 2, bw / 2, p);
        c.drawRoundRect(x + s * 0.30f - bw / 2, y - bh / 2, x + s * 0.30f + bw / 2, y + bh / 2, bw / 2, bw / 2, p);
    }

    private void drawSkipIcon(Canvas c, float x, float y, float s, int color, float a, boolean prev) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        float d = prev ? -1 : 1;
        Path pp = new Path();
        pp.moveTo(x - d * s * 0.42f, y - s * 0.46f);
        pp.lineTo(x + d * s * 0.38f, y);
        pp.lineTo(x - d * s * 0.42f, y + s * 0.46f);
        pp.close();
        p.setStyle(Paint.Style.FILL_AND_STROKE);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setStrokeWidth(Math.max(1f, s * 0.12f));
        c.drawPath(pp, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeJoin(Paint.Join.MITER);
        c.drawRoundRect(x + d * s * 0.46f - s * 0.07f, y - s * 0.46f,
                x + d * s * 0.46f + s * 0.07f, y + s * 0.46f, s * 0.07f, s * 0.07f, p);
    }

    private void drawBolt(Canvas c, float x, float y, float s, int color, float a) {
        Path pp = new Path();
        pp.moveTo(x + s * 0.2f, y - s);
        pp.lineTo(x - s * 0.55f, y + s * 0.15f);
        pp.lineTo(x - s * 0.05f, y + s * 0.15f);
        pp.lineTo(x - s * 0.2f, y + s);
        pp.lineTo(x + s * 0.55f, y - s * 0.2f);
        pp.lineTo(x + s * 0.05f, y - s * 0.2f);
        pp.close();
        p.setColor(color); p.setAlpha((int) (255 * clamp01(a)));
        c.drawPath(pp, p);
    }

    private void drawHourglass(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.1f, s * 0.15f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path pp = new Path();
        pp.moveTo(x - s * 0.62f, y - s * 0.95f);
        pp.lineTo(x + s * 0.62f, y - s * 0.95f);
        pp.lineTo(x + s * 0.10f, y);
        pp.lineTo(x + s * 0.62f, y + s * 0.95f);
        pp.lineTo(x - s * 0.62f, y + s * 0.95f);
        pp.lineTo(x - s * 0.10f, y);
        pp.close();
        c.drawPath(pp, p);
        p.setStyle(Paint.Style.FILL);
        // 上下沙粒：简洁三角
        Path sand = new Path();
        sand.moveTo(x - s * 0.34f, y - s * 0.62f);
        sand.lineTo(x + s * 0.34f, y - s * 0.62f);
        sand.lineTo(x, y - s * 0.12f);
        sand.close();
        sand.moveTo(x - s * 0.30f, y + s * 0.82f);
        sand.lineTo(x + s * 0.30f, y + s * 0.82f);
        sand.lineTo(x, y + s * 0.34f);
        sand.close();
        c.drawPath(sand, p);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawHeadset(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.1f, s * 0.18f));
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawArc(x - s * 0.72f, y - s * 0.5f, x + s * 0.72f, y + s * 0.9f, 180, 180, false, p);
        p.setStyle(Paint.Style.FILL);
        c.drawRoundRect(x - s * 0.80f, y - s * 0.02f, x - s * 0.46f, y + s * 0.72f, s * 0.16f, s * 0.16f, p);
        c.drawRoundRect(x + s * 0.46f, y - s * 0.02f, x + s * 0.80f, y + s * 0.72f, s * 0.16f, s * 0.16f, p);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawBell(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.1f, s * 0.16f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path pp = new Path();
        pp.moveTo(x - s * 0.68f, y + s * 0.42f);
        pp.quadTo(x - s * 0.58f, y - s * 0.90f, x, y - s * 0.90f);
        pp.quadTo(x + s * 0.58f, y - s * 0.90f, x + s * 0.68f, y + s * 0.42f);
        pp.close();
        c.drawPath(pp, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(x, y + s * 0.72f, s * 0.16f, p);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawTorch(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.1f, s * 0.15f));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        Path pp = new Path();
        pp.moveTo(x - s * 0.48f, y - s * 0.95f);
        pp.lineTo(x + s * 0.48f, y - s * 0.95f);
        pp.lineTo(x + s * 0.22f, y - s * 0.24f);
        pp.lineTo(x + s * 0.22f, y + s * 0.92f);
        pp.lineTo(x - s * 0.22f, y + s * 0.92f);
        pp.lineTo(x - s * 0.22f, y - s * 0.24f);
        pp.close();
        c.drawPath(pp, p);
        c.drawLine(x - s * 0.22f, y + s * 0.20f, x + s * 0.22f, y + s * 0.20f, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawMoon(Canvas c, float x, float y, float s, int color, float a) {
        Path pp = new Path();
        pp.addCircle(x, y, s, Path.Direction.CW);
        Path hole = new Path();
        hole.addCircle(x + s * 0.52f, y - s * 0.42f, s * 0.86f, Path.Direction.CW);
        pp.op(hole, Path.Op.DIFFERENCE);
        p.setColor(color); p.setAlpha((int) (255 * a));
        c.drawPath(pp, p);
    }

    private void drawCheck(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color); p.setAlpha((int) (255 * a));
        c.drawCircle(x, y, s, p);
        p.setColor(0xFFFFFFFF);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(1.5f, s * 0.2f));
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x - s * 0.42f, y, x - s * 0.08f, y + s * 0.34f, p);
        c.drawLine(x - s * 0.08f, y + s * 0.34f, x + s * 0.46f, y - s * 0.32f, p);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    private void drawNoteIcon(Canvas c, float x, float y, float s, int color, float a) {
        p.setColor(color);
        p.setAlpha((int) (255 * a));
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(x - s * 0.34f, y + s * 0.46f, s * 0.3f, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.17f);
        p.setStrokeCap(Paint.Cap.ROUND);
        c.drawLine(x - s * 0.06f, y + s * 0.46f, x - s * 0.06f, y - s * 0.56f, p);
        c.drawLine(x - s * 0.06f, y - s * 0.56f, x + s * 0.56f, y - s * 0.8f, p);
        c.drawLine(x + s * 0.56f, y - s * 0.8f, x + s * 0.56f, y + s * 0.14f, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(x + s * 0.56f, y + s * 0.3f, s * 0.28f, p);
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    // ================= 手势 =================

    /** 从中心向外为正、向中心为负；按按下点相对胶囊中心的左右判断「向内/向外」 */
    private boolean isInward(float startX, float mdx) {
        float center = pillCx;
        if (swipeHidden) {
            float base = winW > 0 ? winW : (getWidth() > 0 ? getWidth() : 1);
            float hs = st.heightScale();
            float zw = Math.max(dp(96) * hs, dp(88));
            center = Math.max(zw / 2f, Math.min(base - zw / 2f, centerXFor(zw)));
        }
        return GestureMath.isInward(startX, center, mdx);
    }

    /**
     * 横滑跟手：按「有符号增量」累计进度，而不是距按下点的绝对位移。
     * 滑到上浮渐隐后不松手反向滑出时，进度连续回退到 0 并保持 0，
     * 越过最初按下点再往外也不会再次缩回；越接近收拢阻力越大，带橡皮筋手感。
     */
    private void followInwardSwipe(float x) {
        float dir = gs.downX < pillCx ? 1f : -1f;
        float step = (x - gs.lastSwipeX) * dir;
        gs.lastSwipeX = x;
        float baseW = Math.max(dp(40), expanded ? curW : idleW());
        // 两端起手严格 1:1；从靠中间的两侧起手则先快速追上手，再渐进加阻尼慢慢向内收
        float gain = eng.followGain(gs.swipeFromEdge, gs.swipeProgress);
        gs.swipeProgress = Math.max(0f, Math.min(1f, gs.swipeProgress + step * gain / baseW));
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        if (ev.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
            if (!expanded && dualSwapped && hasSatellite()) {
                toggleDualSwap();   // 点屏幕其他地方：卫星球归位、原胶囊恢复
            } else if (expanded) collapse();
            return false;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                gs.beginPoint(x, y);
                // 根因修复：卫星球分支提前 return 不经过 beginRest，旧的 longPressFired 会残留，
                // 导致长按过一次之后所有卫星球单击都被当成「长按后抬起」而失效。
                gs.longPressFired = false;
                ui.removeCallbacks(satLongPressRun);
                ui.removeCallbacks(satSingleTapRun);
                if (!expanded && hasSatellite() && eng.satBirthS.position > 0.5f && hitOrb(x, y)) {
                    gs.dotTap = true;
                    satTapState = orbContentState();
                    ui.postDelayed(satLongPressRun, 460);
                    return true;
                }
                gs.beginRest(ev);
                ui.removeCallbacks(armDragRun);
                hideAnimating = false;
                collapseAnimating = false;
                tapSecondPending = false;
                long now = android.os.SystemClock.uptimeMillis();
                // 单击已经立即执行，这里只识别紧接着的第二击（双击动作）
                tapSecondPending = lastTapCollapsed
                        && GestureMath.isDoubleTap(now, lastTapTime, x - lastTapX, y - lastTapY, dp(30));
                if (tapSecondPending) {
                    ui.removeCallbacks(longPressRun);
                    ui.removeCallbacks(singleTapRun);
                    return true;
                }
                if (swipeHidden) {
                    ui.removeCallbacks(autoCollapseRun);
                    return true;
                }
                if (expanded && ctl.state == IslandController.ST_MUSIC
                        && ctl.songDuration > 0 && seekHit.contains(x, y) && seekHit.width() > 0) {
                    seekDrag = true;
                    seekFrac = clamp01((x - seekBar.left) / Math.max(1f, seekBar.width()));
                    startLoop();
                    invalidate();
                    ui.removeCallbacks(autoCollapseRun);
                    return true;
                }
                if (expanded) {
                    gs.pressedIdx = hitBtn(x, y);
                    gs.pressedAny = gs.pressedIdx >= 0;
                    if (gs.pressedIdx >= 0) {
                        // 只缩放被按的按钮本身；不再挤压整卡（bumpS 会把整卡高度瞬缩 8%，观感是抖动）
                        releasingIdx = -1;
                        eng.pressS.setTarget(1.06f);   // 由弹簧从 1 平滑涨到 1.06（带轻微过冲），不再瞬跳
                        if (st.uiRipple()) {
                            rippleIdx = gs.pressedIdx;
                            rippleX = x; rippleY = y;
                            rippleStartMs = android.os.SystemClock.uptimeMillis();
                        } else {
                            rippleIdx = -1;
                        }
                        startLoop();
                        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        invalidate();
                    }
                } else if (st.hapticsEnabled() && !swipeHidden) {
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                }
                ui.removeCallbacks(autoCollapseRun);
                ui.postDelayed(longPressRun, 460);
                if (st.dragMoveEnabled() && !expanded && ctl.state == IslandController.ST_NONE && !swipeHidden) {
                    ui.postDelayed(armDragRun, 1100);
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (gs.swipeVt != null) gs.swipeVt.addMovement(ev);
                if (seekDrag) {
                    seekFrac = clamp01((x - seekBar.left) / Math.max(1f, seekBar.width()));
                    invalidate();
                    return true;
                }
                float mdx = x - gs.downX, mdy = y - gs.downY;
                if (GestureMath.movedBeyondTap(mdx, mdy, dp(12))) {
                    gs.gestureMoved = true;
                    ui.removeCallbacks(longPressRun);
                    if (!gs.dragArmed) ui.removeCallbacks(armDragRun);  // 必须静止按住 1.1s 才武装拖动
                }
                if (gs.dotTap) {
                    // 卫星球上只认点击 / 长按：拖动超过阈值就取消点击并吞掉手势（横滑卫星球不响应）
                    if (Math.abs(mdx) > dp(10) || Math.abs(mdy) > dp(10)) {
                        gs.dotTap = false;
                        ui.removeCallbacks(satLongPressRun);
                    }
                    return true;
                }
                boolean upEnabled = st.gestureSwipeUp() != 4
                        || (expanded && st.gestureExpandedSwipeUp() != 5);
                gs.gestureAxis = GestureMath.lockAxis(mdx, mdy, gs.gestureAxis, upEnabled);
                // 隐藏状态：在热区任意位置横划一道即可唤出小胶囊（不直接展开）
                if (swipeHidden) {
                    if (!gs.swipeConsumed && Math.abs(mdx) > dp(16)
                            && Math.abs(mdx) > Math.abs(mdy) * 1.1f) {
                        gs.swipeConsumed = true;
                        swipeHidden = false;
                        lastTapTime = 0;
                        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        eng.beginBounce();
                        eng.wS.jumpTo(Math.max(dp(8), idleW() * clamp01(Math.abs(mdx) / dp(48))));
                        retargetAll();
                        eng.wS.kick(dp(180));
                        startLoop();
                        invalidate();
                    }
                    return true;
                }
                if (expanded) {
                    if (Math.abs(mdx) > dp(14) || Math.abs(mdy) > dp(14)) ui.removeCallbacks(longPressRun);
                    if (!gs.upSwipeActive && !gs.swipeActive && gs.gestureAxis == 2
                            && mdy < -dp(18) && st.gestureExpandedSwipeUp() != 5) {
                        gs.upSwipeActive = true;
                        gs.pressedIdx = -1;
                        ui.removeCallbacks(longPressRun);
                        startLoop();
                        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    }
                    if (gs.upSwipeActive) {
                        gs.upSwipeAmount = clamp01(-mdy / dp(56));
                        eng.bumpS.jumpTo(1f - 0.06f * gs.upSwipeAmount);
                        invalidate();
                        return true;
                    }
                    if (gs.pressedIdx >= 0 && Math.abs(mdx) > dp(10)) {
                        gs.pressedIdx = -1; rippleIdx = -1; invalidate();
                    }
                    // 从卡片左右边缘向中间滑：卷轴式对称收起，松手到位才 collapse
                    if (!gs.swipeActive && !gs.swipeConsumed && gs.gestureAxis == 1
                            && Math.abs(mdx) > dp(14) && GestureMath.horizontalDominant(mdx, mdy)
                            && Math.abs(gs.downX - pillCx) > curW * 0.22f && isInward(gs.downX, mdx)) {
                        gs.swipeActive = true;
                        swipeInward = true;
                        gs.swipeProgress = 0f;
                        gs.swipeFromEdge = Math.abs(gs.downX - pillCx) > curW * 0.28f;
                        gs.lastSwipeX = x;
                        ui.removeCallbacks(longPressRun);
                        startLoop();
                        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    }
                    if (gs.swipeActive) {
                        followInwardSwipe(x);
                        invalidate();
                    }
                    return true;
                }
                if (!gs.longPressFired && !gs.dragArmed && !gs.swipeActive && gs.gestureAxis == 2
                        && mdy < -dp(18) && st.gestureSwipeUp() != 4) {
                    gs.upSwipeActive = true;
                    ui.removeCallbacks(longPressRun);
                    ui.removeCallbacks(armDragRun);
                    startLoop();
                    if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                }
                if (gs.upSwipeActive) {
                    gs.upSwipeAmount = clamp01(-mdy / dp(56));
                    eng.bumpS.jumpTo(1f - 0.06f * gs.upSwipeAmount);
                    invalidate();
                    return true;
                }
                if (!gs.longPressFired) {
                    // 仅「从任意一端向中间」的横滑收起隐藏；向外滑不直接展开（展开靠单击）
                    if (!gs.swipeActive && !gs.dragMove && gs.gestureAxis == 1
                            && Math.abs(mdx) > dp(16) && GestureMath.horizontalDominant(mdx, mdy)
                            && Math.abs(gs.downX - pillCx) > curW * 0.16f && isInward(gs.downX, mdx)) {
                        gs.swipeActive = true;
                        swipeInward = true;
                        gs.swipeProgress = 0f;
                        gs.swipeFromEdge = Math.abs(gs.downX - pillCx) > curW * 0.28f;
                        gs.lastSwipeX = x;
                        ui.removeCallbacks(longPressRun);
                        ui.removeCallbacks(singleTapRun);
                        lastTapTime = 0;
                        startLoop();
                        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    }
                    if (gs.swipeActive) {
                        followInwardSwipe(x);
                        invalidate();
                        return true;
                    }
                    // 手动拖动位置：必须先长按震动确认已按住，否则不算拖动
                    if (gs.dragArmed && st.dragMoveEnabled() && ctl.state == IslandController.ST_NONE) {
                        if (!gs.dragMove && (Math.abs(mdx) > dp(6) || Math.abs(mdy) > dp(6))) {
                            gs.dragMove = true;
                            ui.removeCallbacks(longPressRun);
                            ui.removeCallbacks(singleTapRun);
                            lastTapTime = 0;
                            dragBaseOffX = st.offsetX();
                            dragBaseOffY = st.offsetY();
                            if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        }
                        if (gs.dragMove) {
                            float dens = getResources().getDisplayMetrics().density;
                            float nx = Math.max(-400f, Math.min(400f, dragBaseOffX + mdx / dens));
                            float ny = Math.max(-250f, Math.min(400f, dragBaseOffY + mdy / dens));
                            st.put("offset_x", nx);
                            st.put("offset_y", ny);
                            retargetAll();
                            invalidate();
                            return true;
                        }
                        return true;
                    }
                }
                if (Math.abs(mdx) > dp(14) || Math.abs(mdy) > dp(14)) {
                    ui.removeCallbacks(longPressRun);
                    ui.removeCallbacks(satLongPressRun);
                }
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                ui.removeCallbacks(longPressRun);
                ui.removeCallbacks(armDragRun);
                if (gs.dotTap) {
                    gs.dotTap = false;
                    ui.removeCallbacks(satLongPressRun);
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP && !gs.longPressFired) {
                        long now = android.os.SystemClock.uptimeMillis();
                        boolean dbl = st.satDouble() != SatelliteActions.ACT_NONE
                                && GestureMath.isDoubleTap(now, satLastTapTime,
                                x - satLastTapX, y - satLastTapY, dp(30));
                        if (dbl) {
                            ui.removeCallbacks(satSingleTapRun);
                            satLastTapTime = 0;
                            runSatAction(st.satDouble());
                        } else if (st.satDouble() == SatelliteActions.ACT_NONE) {
                            // 未配置双击动作：单击零延迟立即响应
                            satLastTapTime = 0;
                            runSatAction(st.satClick());
                        } else {
                            satLastTapTime = now;
                            satLastTapX = x; satLastTapY = y;
                            ui.postDelayed(satSingleTapRun, 280);
                        }
                    }
                    return true;
                }
                gs.dragArmed = false;
                gs.gestureAxis = 0;
                if (gs.upSwipeActive) {
                    gs.upSwipeActive = false;
                    float p = gs.upSwipeAmount;
                    gs.upSwipeAmount = 0f;
                    float vy = 0f;
                    if (gs.swipeVt != null) {
                        try { gs.swipeVt.computeCurrentVelocity(1000); vy = -gs.swipeVt.getYVelocity(); }
                        catch (Throwable ignored) {}
                    }
                    eng.bumpS.retarget(1f, dp(60));
                    if ((p > 0.35f || vy > 400f) && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        doUpSwipeAction(expanded);
                    } else {
                        retargetAll();
                    }
                    startLoop();
                    lastTapTime = 0;
                    lastTapCollapsed = false;
                    invalidate();
                    return true;
                }
                if (swipeHidden || gs.swipeConsumed) {
                    gs.swipeConsumed = false;
                    gs.swipeProgress = 0f;
                    return true;
                }
                if (gs.swipeActive) {
                    gs.swipeActive = false;
                    float mdx = x - gs.downX, mdy = y - gs.downY;
                    float vx = 0f;
                    if (gs.swipeVt != null) {
                        try { gs.swipeVt.computeCurrentVelocity(1000); vx = gs.swipeVt.getXVelocity(); }
                        catch (Throwable ignored) {}
                    }
                    float dir = gs.downX < pillCx ? 1f : -1f;
                    float inwardV = vx * dir;
                    boolean fired = GestureMath.shouldCommitSwipe(gs.swipeProgress, inwardV, gs.swipeFromEdge);
                    float p = gs.swipeProgress;
                    float fadeAtRelease = gs.swipeFade;
                    gs.swipeProgress = 0f;
                    gs.swipeFade = 0f;
                    if (fired && ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        // 把当前手指画出的宽度交给 eng.wS，松手后由单弹簧连续缓动收拢，无跳变
                        if (expanded) {
                            // 卡片收拢到「小胶囊宽度」即无缝接管：先接管视觉宽度再立即完成 collapse，
                            // 高度/圆角与宽度同时收拢，避免「宽度到位、高度还停在展开值」的顿挫
                            eng.wS.jumpTo(Math.max(dp(8), Math.min(curW, lastCollapsedW)
                                    + (curW - lastCollapsedW) * (1f - p)));
                            collapse(false);
                            eng.wS.kick(-Math.min(700f, Math.max(0f, inwardV)));
                        } else if (hasSatellite()) {
                            // 有卫星球时横滑主胶囊：卫星球顺势成为新胶囊、原胶囊缩成卫星球，不收起
                            toggleDualSwap();
                        } else {
                            eng.beginHide();
                            hideAnimating = true;
                            ctl.secondaryState = IslandController.ST_NONE;
                            ui.removeCallbacks(autoCollapseRun);
                            eng.wS.jumpTo(Math.max(dp(2), idleW() * (1f - p)));
                            eng.wS.setTarget(0f);
                            eng.wS.kick(-Math.min(400f, Math.max(0f, inwardV)));
                        }
                    } else {
                        // 未达阈值：从当前宽度平滑回弹，不骤缩成窄条、不猛弹，避免「卡一下又弹回」
                        eng.beginClose();
                        retargetAll();
                        float baseW = expanded ? curW : idleW();
                        eng.wS.jumpTo(Math.max(dp(8), baseW * (1f - p)));
                        eng.wS.setTarget(baseW);
                        eng.wS.kick(dir * dp(45));
                        eng.hS.jumpTo(curH * (1f + 0.12f * p * (1f - 0.35f * p)));
                        eng.hS.setTarget(expanded ? curH : idleH());
                        eng.aS.jumpTo(Math.max(0.02f, 1f - fadeAtRelease));
                        eng.aS.setTarget(1f);
                    }
                    startLoop();
                    lastTapTime = 0;
                    lastTapCollapsed = false;
                    invalidate();
                    return true;
                }
                if (gs.dragMove) {
                    gs.dragMove = false;
                    lastTapTime = 0;
                    ui.removeCallbacks(singleTapRun);
                    invalidate();
                    return true;
                }
                if (seekDrag) {
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        IslandActions.mediaSeek((long) (seekFrac * ctl.songDuration));
                    }
                    seekDrag = false;
                    scheduleAutoCollapse();
                    invalidate();
                    return true;
                }
                if (expanded) {
                    if (gs.pressedAny) {
                        // 只回弹按钮自身缩放；不再给 bumpS 注入速度（整卡高度会被顶起再回落，表现为下部闪烁）
                        eng.pressS.setTarget(1f);
                        startLoop();
                        if (gs.pressedIdx >= 0 && st.hapticsEnabled()) {
                            performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                        }
                    }
                    if (gs.pressedIdx >= 0) releasingIdx = gs.pressedIdx;
                    gs.pressedAny = false;
                    if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
                        if (tapSecondPending) {
                            tapSecondPending = false;
                            lastTapTime = 0;
                            lastTapCollapsed = false;
                            doDoubleAction();
                        } else {
                            int idx = hitBtn(x, y);
                            if (idx >= 0) {
                                btns.get(idx).act.run();
                            } else if (ctl.state == IslandController.ST_NOTIF) {
                                try { if (ctl.notifIntent != null) ctl.notifIntent.send(); } catch (Throwable ignored) {}
                                collapse();
                            } else if (!inCard(x, y)) {
                                collapse();
                            }
                        }
                    }
                    tapSecondPending = false;
                    gs.pressedIdx = -1;
                    invalidate();
                } else if (ev.getActionMasked() == MotionEvent.ACTION_UP
                        && !gs.gestureMoved && !gs.longPressFired && !gs.shadeFired
                        && !gs.swipeActive && !gs.dragMove) {
                    long now = android.os.SystemClock.uptimeMillis();
                    boolean isDouble = lastTapCollapsed
                            && GestureMath.isDoubleTap(now, lastTapTime, x - lastTapX, y - lastTapY, dp(30));
                    if (isDouble) {
                        lastTapTime = 0;
                        lastTapCollapsed = false;
                        ui.removeCallbacks(singleTapRun);
                        doDoubleAction();
                    } else {
                        lastTapTime = now;
                        lastTapX = x;
                        lastTapY = y;
                        lastTapCollapsed = true;
                        ui.removeCallbacks(singleTapRun);
                        // 单击立即响应，不再为等待双击而延迟 300ms
                        doClickAction();
                    }
                }
                if (gs.swipeVt != null) { gs.swipeVt.recycle(); gs.swipeVt = null; }
                return true;
            }
        }
        return super.onTouchEvent(ev);
    }

    private int hitBtn(float x, float y) {
        for (int i = 0; i < btns.size(); i++) {
            if (btns.get(i).b.contains(x, y)) return i;
        }
        return -1;
    }

    private boolean inCard(float x, float y) {
        return x >= pillCx - curW / 2 && x <= pillCx + curW / 2
                && y >= pillTop && y <= pillTop + curH;
    }

    private void scheduleAutoCollapse() {
        ui.removeCallbacks(autoCollapseRun);
        ui.postDelayed(autoCollapseRun, 9000);
    }

    /** 默认唤出：空闲时打开快捷面板，否则展开当前卡片 */
    private void defaultEmerge() {
        if (ctl.state == IslandController.ST_NONE) openQuick();
        else expand();
    }

    /** 当前胶囊默认唤出：换位后左胶囊承载卫星球内容，展开它对应的卡；否则按主胶囊默认 */
    private void doCapsuleDefault() {
        // 换位动画进行中忽略单击，避免误开与当前所见不一致的卡片
        if (!expanded && hasSatellite() && !eng.dualSwapS.isSettled()) return;
        if (!expanded && dualSwapped && hasSatellite()) openSatelliteCard(satelliteState());
        else defaultEmerge();
    }

    /** 单击胶囊动作：0 默认 1 快捷面板 2 锁屏 3 无动作 */
    private void doClickAction() {
        int act = st.gestureClick();
        if (act == 1) openQuick();
        else if (act == 2) IslandActions.lockScreen();
        else if (act != 3) doCapsuleDefault();
    }

    /** 折叠态上滑动作：0 收起隐藏 1 快捷面板 2 打开当前应用 3 锁屏 4 无动作 */
    private void doUpSwipeAction(boolean fromExpanded) {
        int act = fromExpanded ? st.gestureExpandedSwipeUp() : st.gestureSwipeUp();
        if (fromExpanded) {
            // 展开态默认上滑＝收起为横向小胶囊，不直接隐藏
            if (act == 0) { collapse(); return; }
            if (act == 5) return;
        }
        if (act == 1 || (fromExpanded && act == 2)) openQuick();
        else if (act == 2 || (fromExpanded && act == 3)) IslandActions.openForegroundApp();
        else if (act == 3 || (fromExpanded && act == 4)) IslandActions.lockScreen();
        else if (act == 0 || (fromExpanded && act == 1)) {
            eng.beginHide();
            hideAnimating = true;
            expanded = false;
            ctl.viewExpanded = false;   // 同步给后台：展开期间媒体刷新不抢切状态
            ui.removeCallbacks(autoCollapseRun);
            eng.wS.setTarget(0f);
            eng.aS.setTarget(0f);
            if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            startLoop();
        }
    }

    /** 双击胶囊动作：0 锁屏 1 快捷面板 2 无动作 */
    private void doDoubleAction() {
        int act = st.gestureDouble();
        if (act == 1) openQuick();
        else if (act == 2) { /* 无动作 */ }
        else IslandActions.lockScreen();
    }

    /** 长按胶囊动作：0 默认 1 快捷面板 2 锁屏 3 无动作 */
    private void doLongAction() {
        int act = st.gestureLong();
        if (act == 1) openQuick();
        else if (act == 2) IslandActions.lockScreen();
        else if (act != 3) doCapsuleDefault();
    }

    // ================= 对外 =================

    public void expand() {
        ui.removeCallbacks(satSingleTapRun);
        ui.removeCallbacks(satLongPressRun);
        eng.beginOpen();
        IslandActions.cancelTransientRestore();
        if (ctl.state == IslandController.ST_NONE) ctl.setState(IslandController.ST_QUICK, 0);
        expanded = true;
        ctl.viewExpanded = true;   // 同步给后台：展开期间媒体刷新不抢切状态
        retargetAll();
        // 弹跳由展开弹簧自身完成，不再额外注入初速度冲过屏宽
        scheduleAutoCollapse();
        if (st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    public void collapse() { collapse(true); }

    private void collapse(boolean haptic) {
        eng.beginClose();
        expanded = false;
        ctl.viewExpanded = false;   // 同步给后台：展开期间媒体刷新不抢切状态
        gs.pressedIdx = -1;
        releasingIdx = -1;
        rippleIdx = -1;
        seekDrag = false;
        ui.removeCallbacks(autoCollapseRun);
        int s = ctl.state;
        if (s == IslandController.ST_CHARGING) {
            // 有音乐时充电卡只是“盖一下”，收起后回音乐岛；没音乐就保持常驻小胶囊
            if (IslandActions.baseState() == IslandController.ST_MUSIC) IslandActions.restoreBase();
        } else if (s == IslandController.ST_TIMER) {
            // 音乐播放时计时器作为第二路活动卫星球，从卫星球打开的计时卡收起后应回到音乐胶囊
            if (IslandActions.baseState() == IslandController.ST_MUSIC) IslandActions.restoreBase();
        } else if (s != IslandController.ST_MUSIC) {
            IslandActions.restoreBase();
        }
        retargetAll();
        eng.wS.kick(-dp(8));         // 收起从容，不产生来回抽搐
        if (haptic && st.hapticsEnabled()) performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
    }

    public void openQuick() {
        eng.beginOpen();
        IslandActions.cancelTransientRestore();
        expanded = true;
        ctl.viewExpanded = true;   // 同步给后台：展开期间媒体刷新不抢切状态
        ctl.setState(IslandController.ST_QUICK, 0);
        retargetAll();
        scheduleAutoCollapse();
    }

    public void notifyPeek() {
        ui.post(new Runnable() { @Override public void run() {
            if (!expanded) {
                eng.hS.kick(dp(2.5f));
                scheduleAutoCollapse();
            }
        }});
    }

    private String fmtTimer() {
        if (ctl.tomatoRunning && ctl.tomatoRemain != null
                && System.currentTimeMillis() - ctl.tomatoAt < 5000L) {
            return ctl.tomatoRemain;
        }
        long remain;
        if (ctl.timerPaused) remain = Math.max(0, ctl.timerPausedRemainMs);
        else if (ctl.timerEndAt == 0) remain = 0;
        else remain = Math.max(0, ctl.timerEndAt - System.currentTimeMillis());
        long s = remain / 1000;
        return String.format("%02d:%02d", s / 60, s % 60);
    }

    private String fmtMs(long ms) {
        long s = Math.max(0, ms / 1000);
        return String.format("%d:%02d", s / 60, s % 60);
    }

    @Override protected void onSizeChanged(int w, int hh, int ow, int oh) {
        super.onSizeChanged(w, hh, ow, oh);
        invalidate();
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(new Runnable() { @Override public void run() { retargetAll(); } });
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        stopLoop();
        ui.removeCallbacks(staticRefresh);
        ui.removeCallbacks(longPressRun);
        ui.removeCallbacks(armDragRun);
        ui.removeCallbacks(autoCollapseRun);
        ui.removeCallbacks(singleTapRun);
        ui.removeCallbacks(staticRefresh);
    }

    // ---- 离屏截图 / 自动化测试 ----
    void debugRetarget() { retargetAll(); }

    void debugStep(double dt) { tick(dt); }

    float debugPillCx() { return pillCx; }

    float debugCurW() { return curW; }

    float debugTargetW() { return (float) eng.wS.target; }

    float debugAlpha() { return (float) eng.aS.position; }

    boolean debugExpanded() { return expanded; }

    boolean debugSettled() { return eng.wS.isSettled() && eng.hS.isSettled() && eng.rS.isSettled(); }

    void debugSettle() {
        eng.wS.jumpTo(eng.wS.target); eng.hS.jumpTo(eng.hS.target); eng.rS.jumpTo(eng.rS.target);
        eng.aS.jumpTo(eng.aS.target); eng.cS.jumpTo(eng.cS.target); eng.eS.jumpTo(eng.eS.target);
        eng.xS.jumpTo(eng.xS.target);
        curW = (float) eng.wS.position;
        curH = (float) eng.hS.position;
        curR = (float) eng.rS.position;
        pillCx = (float) eng.xS.position;
        pillTop = computePillTop();
        invalidate();
    }
}
