package com.szy.topcapsule;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 通知快捷回复对话框：展开卡点「回复」后弹出，输入并发送 RemoteInput。
 * 不走悬浮窗（悬浮窗拿不到输入焦点），而是透明主题的普通 Activity，平板与手机都可靠。
 */
public class ReplyActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        final IslandNotificationListener.NotificationLite payload = IslandNotificationListener.takeReply();
        if (payload == null) { finish(); return; }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xD90F1015);
        root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundResource(R.drawable.reply_card);
        box.setPadding(dp(20), dp(18), dp(20), dp(16));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(dp(330), ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        root.addView(box, lp);

        TextView app = text(payload.appLabel == null ? "" : payload.appLabel, 11.5f, 0xFF9E9EA6, false);
        box.addView(app);
        TextView title = text(payload.title, 15f, 0xFFF7F7F9, true);
        title.setPadding(0, dp(2), 0, dp(10));
        title.setMaxLines(1);
        title.setEllipsize(TextUtils.TruncateAt.END);
        box.addView(title);

        final EditText edit = new EditText(this);
        edit.setHint(Loc.t(this, "回复…"));
        edit.setTextColor(0xFFF7F7F9);
        edit.setHintTextColor(0xFF8A8A8E);
        edit.setTextSize(14);
        edit.setMinLines(2);
        edit.setMaxLines(5);
        edit.setBackgroundResource(R.drawable.reply_field);
        edit.setPadding(dp(12), dp(10), dp(12), dp(10));
        box.addView(edit, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        edit.requestFocus();

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        actions.setPadding(0, dp(12), 0, 0);
        TextView cancel = text(Loc.t(this, "取消"), 14f, 0xFF9E9EA6, false);
        cancel.setPadding(dp(12), dp(8), dp(12), dp(8));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        actions.addView(cancel);
        TextView send = text(Loc.t(this, "发送"), 14f, 0xFF0A84FF, true);
        send.setPadding(dp(14), dp(8), dp(6), dp(8));
        send.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                CharSequence text = edit.getText();
                if (text == null || text.toString().trim().isEmpty()) return;
                sendReply(payload, text.toString().trim());
                finish();
            }
        });
        actions.addView(send);
        box.addView(actions);

        setContentView(root);
    }

    private void sendReply(IslandNotificationListener.NotificationLite payload, String text) {
        try {
            Bundle results = new Bundle();
            results.putCharSequence(payload.remoteKey, text);
            Intent fill = new Intent();
            Class<?> ri = Class.forName("android.app.RemoteInput");
            Class<?> arr = Class.forName("[Landroid.app.RemoteInput;");
            ri.getMethod("addResultsToIntent", arr, Intent.class, Bundle.class)
                    .invoke(null, payload.remoteInputs, fill, results);
            payload.action.actionIntent.send(this, 0, fill);
        } catch (Throwable ignored) {}
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView tv = new TextView(this);
        tv.setText(s == null ? "" : s);
        tv.setTextSize(sp);
        tv.setTextColor(color);
        if (bold) tv.setTypeface(android.graphics.Typeface.DEFAULT, android.graphics.Typeface.BOLD);
        return tv;
    }

    private int dp(float v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
}
