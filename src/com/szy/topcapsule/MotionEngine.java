package com.szy.topcapsule;

/**
 * 动效引擎：独占所有弹簧状态与积分循环，对外只提供「场景切换」与「读当前值」。
 * 参数来自 MotionSpec，不再由绘制或手势代码直接改刚度/阻尼。
 */
final class MotionEngine {

    final Spring wS = new Spring(132);
    final Spring hS = new Spring(34);
    final Spring rS = new Spring(17);
    final Spring aS = new Spring(0f);
    final Spring cS = new Spring(0f);
    final Spring eS = new Spring(0f);
    final Spring xS = new Spring(0f);
    final Spring pressS = new Spring(1f);
    final Spring bumpS = new Spring(1f);
    final Spring dualSwapS = new Spring(0f);
    /** 双岛小球被展开卡片吸附的进度 0~1 */
    final Spring dualAbsorbS = new Spring(0f);
    /** 卫星球「从胶囊里分化出来」的进度 0~1（0＝尚未出现，1＝完全体） */
    final Spring satBirthS = new Spring(0f);

    private final SettingsStore st;

    MotionEngine(SettingsStore st) {
        this.st = st;
        pressS.stiffness = 380; pressS.damping = 20;   // ζ≈0.51，按钮按压回弹
        bumpS.stiffness = 400; bumpS.damping = 22;     // ζ≈0.55，整体挤压回弹
        dualSwapS.stiffness = 320; dualSwapS.damping = 24;
        dualAbsorbS.stiffness = 260; dualAbsorbS.damping = 24;
        satBirthS.stiffness = 300; satBirthS.damping = 26;
        // 0~1 归一化进度弹簧：收敛阈值必须按比例缩小，否则会在 0.65 处瞬跳到 1，
        // 换位 / 分化 / 吸附动画末尾都会「咔」地跳一下（切换不顺滑的根因之一）。
        dualSwapS.settleEps = 0.002; dualSwapS.settleVel = 0.03;
        dualAbsorbS.settleEps = 0.002; dualAbsorbS.settleVel = 0.03;
        satBirthS.settleEps = 0.002; satBirthS.settleVel = 0.03;
        apply(MotionSpec.open(st.motionStyle()));
    }

    private void apply(MotionSpec.Profile p) {
        wS.stiffness = p.wK; wS.damping = p.wC;
        hS.stiffness = p.hK; hS.damping = p.hC;
        rS.stiffness = p.rK; rS.damping = p.rC;
        eS.stiffness = p.eK; eS.damping = p.eC;
        cS.stiffness = p.cK; cS.damping = p.cC;
        xS.stiffness = p.xK; xS.damping = p.xC;
        if (p.aK > 0f) { aS.stiffness = p.aK; aS.damping = p.aC; }
    }

    void beginOpen()   { apply(MotionSpec.open(st.motionStyle())); }
    void beginClose()  { apply(MotionSpec.close(st.motionStyle())); }
    void beginHide()   { apply(MotionSpec.hide(st.motionStyle())); }
    void beginBounce() { apply(MotionSpec.bounce(st.motionStyle())); }

    /** 横滑跟手增益（两端 1:1 / 中间侧快追手再缓收） */
    float followGain(boolean fromEdge, float progress) {
        return MotionSpec.followGain(fromEdge, progress);
    }

    /** 推进一帧，返回是否仍在运动 */
    boolean step(double dt) {
        boolean moving = false;
        moving |= !wS.step(dt);
        moving |= !hS.step(dt);
        moving |= !rS.step(dt);
        moving |= !aS.step(dt);
        moving |= !cS.step(dt);
        moving |= !eS.step(dt);
        moving |= !xS.step(dt);
        moving |= !pressS.step(dt);
        moving |= !bumpS.step(dt);
        moving |= !dualSwapS.step(dt);
        moving |= !dualAbsorbS.step(dt);
        moving |= !satBirthS.step(dt);
        return moving;
    }
}
