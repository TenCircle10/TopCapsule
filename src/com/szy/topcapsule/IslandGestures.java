package com.szy.topcapsule;

import android.view.VelocityTracker;

/**
 * 手势状态（渐进解耦第 3 步）。
 *
 * 只持有一次触摸会话里的全部手势状态与复位逻辑，不做任何绘制与动作分发；
 * IslandView 负责触摸事件路由、绘制与最终动作执行，判定口径仍集中在 GestureMath。
 * 行为零变化：字段含义、复位时机与原 IslandView 内联实现逐项一致。
 */
final class IslandGestures {

    // ---- 触摸起点与主轴 ----
    float downX, downY;
    /** 0 未锁定 1 横滑 2 上滑 */
    int gestureAxis = 0;
    boolean gestureMoved = false;

    // ---- 横滑收拢 / 隐藏 ----
    boolean swipeActive = false;
    boolean swipeConsumed = false;
    boolean swipeFromEdge = false;
    float swipeProgress = 0f;
    float swipeFade = 0f;
    float lastSwipeX = 0f;

    // ---- 上滑 ----
    boolean upSwipeActive = false;
    float upSwipeAmount = 0f;

    // ---- 长按拖动 / 下拉 ----
    boolean longPressFired = false;
    boolean shadeFired = false;
    boolean dragArmed = false;
    boolean dragMove = false;

    // ---- 点击目标 ----
    boolean dotTap = false;      // 双岛小球
    boolean btTap = false;       // 蓝牙电量小球
    boolean privTap = false;     // 隐私指示点
    boolean pressedAny = false;  // 展开卡按钮
    /** 展开卡按钮按下索引；-1 无 */
    int pressedIdx = -1;

    // ---- 速度跟踪 ----
    VelocityTracker swipeVt = null;

    /** ACTION_DOWN 首段（与原实现一致）：只记起点并清点击目标；小球命中提前返回时不重置横滑状态 */
    void beginPoint(float x, float y) {
        downX = x;
        downY = y;
        dotTap = false;
        btTap = false;
        privTap = false;
        pressedAny = false;
    }

    /** ACTION_DOWN 次段：小球判定之后才执行的完整复位（含速度跟踪器重建） */
    void beginRest(android.view.MotionEvent ev) {
        gestureAxis = 0;
        gestureMoved = false;
        swipeActive = false;
        swipeConsumed = false;
        swipeProgress = 0f;
        swipeFromEdge = false;
        lastSwipeX = 0f;
        swipeFade = 0f;
        upSwipeActive = false;
        upSwipeAmount = 0f;
        longPressFired = false;
        shadeFired = false;
        dragArmed = false;
        dragMove = false;
        pressedIdx = -1;
        if (swipeVt != null) swipeVt.recycle();
        swipeVt = VelocityTracker.obtain();
        swipeVt.addMovement(ev);
    }

    /** 会话结束释放速度跟踪器 */
    void endTouch() {
        if (swipeVt != null) {
            swipeVt.recycle();
            swipeVt = null;
        }
    }

    IslandGestures() {}
}
