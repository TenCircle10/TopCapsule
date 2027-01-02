package com.szy.topcapsule;

import android.app.Activity;
import android.os.Build;
import android.view.View;
import android.window.BackEvent;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

/**
 * 设置页导航与过渡（解耦第 7 步：从 MainActivity 抽出）。
 *
 * - 就地重建前做方向感知的位移动画，消除「页面切换生硬」；
 * - Android 13+/14 预测返回：跟手位移与淡出，松手完成返回，取消则回弹；
 * - 与 AppPalette 解耦，不触碰任何业务设置。
 */
public final class SettingsNavigator {

    private static boolean busy = false;
    private static OnBackInvokedCallback backCallback = null;

    private SettingsNavigator() {}

    /** 方向感知切页：forward=true 进入子页，false 返回上级 */
    public static void transition(Activity act, boolean forward, final Runnable swap) {
        View cur = act.findViewById(android.R.id.content);
        if (busy || cur == null) {
            swap.run();
            return;
        }
        busy = true;
        float px = Math.max(12f, 26f * act.getResources().getDisplayMetrics().density);
        cur.animate().cancel();
        cur.animate()
                .translationX(forward ? -px * 0.5f : px * 0.5f)
                .alpha(0f)
                .setDuration(110)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        try { swap.run(); } finally {
                            View next = act.findViewById(android.R.id.content);
                            if (next != null) {
                                next.setTranslationX(forward ? px : -px);
                                next.setAlpha(0f);
                                next.animate().translationX(0f).alpha(1f)
                                        .setDuration(190)
                                        .withEndAction(new Runnable() {
                                            @Override public void run() { busy = false; }
                                        }).start();
                            } else busy = false;
                        }
                    }
                }).start();
    }

    /** Android 14+ 系统级预测返回：跟手滑动，松手执行 onBack，取消回弹 */
    public static void registerPredictiveBack(Activity act, final Runnable onBack) {
        if (Build.VERSION.SDK_INT < 34) return;
        unregisterPredictiveBack(act);
        backCallback = new OnBackInvokedCallback() {
            // 平台编译桩尚未导出预测返回进度回调，Android 14+ 运行时按虚方法派发
            public void onBackStarted(BackEvent e) {
                View v = act.findViewById(android.R.id.content);
                if (v != null) v.animate().cancel();
            }
            // 平台编译桩尚未导出预测返回进度回调，Android 14+ 运行时按虚方法派发
            public void onBackProgressed(BackEvent e) {
                View v = act.findViewById(android.R.id.content);
                if (v == null) return;
                float p = Math.max(0f, Math.min(1f, e.getProgress()));
                float dx = 56f * act.getResources().getDisplayMetrics().density * p;
                v.setTranslationX(dx);
                v.setAlpha(1f - 0.35f * p);
            }
            // 平台编译桩尚未导出预测返回进度回调，Android 14+ 运行时按虚方法派发
            public void onBackCancelled() {
                View v = act.findViewById(android.R.id.content);
                if (v != null) v.animate().translationX(0f).alpha(1f).setDuration(160).start();
            }
            @Override public void onBackInvoked() {
                View v = act.findViewById(android.R.id.content);
                if (v != null) { v.setTranslationX(0f); v.setAlpha(1f); }
                onBack.run();
            }
        };
        try {
            act.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback);
        } catch (Throwable ignored) {}
    }

    public static void unregisterPredictiveBack(Activity act) {
        if (Build.VERSION.SDK_INT < 34 || backCallback == null) return;
        try {
            act.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(backCallback);
        } catch (Throwable ignored) {}
        backCallback = null;
    }
}
