package com.xiaodou.tv;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.TextView;

/**
 * 接管语音键的落地页。
 *
 * 小米电视普遍没有暴露系统的无障碍设置页，直接 startActivity 会抛异常，
 * 用户看到的就是"按下去没反应"。所以这里把状态、可行路径、ADB 命令都摆在明面上。
 */
public class EnableAccessibilityActivity extends Activity {

    private TextView tvStatus;
    private TextView tvTip;
    private TextView tvFound;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_voicekey);

        tvStatus = findViewById(R.id.tvStatus);
        tvTip = findViewById(R.id.tvTip);
        tvFound = findViewById(R.id.tvFound);

        String svc = getPackageName() + "/" + VoiceKeyService.class.getName();
        String cmd = "adb shell settings put secure enabled_accessibility_services " + svc + "\n"
                + "adb shell settings put secure accessibility_enabled 1";
        ((TextView) findViewById(R.id.tvCmd)).setText(cmd);

        findViewById(R.id.btnCopy).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("cmd", cmd));
                tvFound.setText("已复制。粘到甲壳虫 ADB 里，一条一条执行。");
            }
        });

        findViewById(R.id.btnOpenSys).setOnClickListener(v -> tryOpenSystem());
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        boolean on = enabled();
        tvStatus.setText(on
                ? "当前状态：已开启 ✓\n回到首页点「开始待命」，然后按住遥控语音键说话。"
                : "当前状态：未开启\n下面两条路任选一条，开好就能拦住语音键。");
        tvStatus.setTextColor(on ? 0xFF4ADE80 : 0xFFFBBF24);
    }

    /** 逐个试候选入口，都失败就把"为什么会没反应"讲清楚，而不是静默 */
    private void tryOpenSystem() {
        Intent[] tries = new Intent[]{
                new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                new Intent("android.settings.ACCESSIBILITY_SETTINGS"),
                new Intent(Settings.ACTION_SETTINGS),
                new Intent().setComponent(new ComponentName(
                        "com.android.settings", "com.android.settings.Settings$AccessibilitySettingsActivity")),
                new Intent().setComponent(new ComponentName(
                        "com.android.settings", "com.android.settings.accessibility.AccessibilitySettings"))
        };
        for (Intent i : tries) {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                startActivity(i);
                tvTip.setText("已尝试打开系统页面。如果跳出来的是别的界面、或者一闪就回来了，说明这台电视把入口阉掉了，直接用下面的命令。");
                return;
            } catch (Exception ignored) {
            }
        }
        tvTip.setText("系统里没有可用的无障碍页面（这就是刚才按了没反应的原因）。只能用下面的 ADB 命令。");
    }

    private boolean enabled() {
        try {
            String s = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            if (s == null) return false;
            String me = getPackageName() + "/" + VoiceKeyService.class.getName();
            String me2 = getPackageName() + "/.VoiceKeyService";
            return s.contains(me) || s.contains(me2);
        } catch (Exception e) {
            return false;
        }
    }
}
