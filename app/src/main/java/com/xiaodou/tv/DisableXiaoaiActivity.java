package com.xiaodou.tv;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Bundle;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 关小爱的落地页。
 *
 * 说清楚一件事：普通应用在安卓上没有权力停用别的应用（CHANGE_COMPONENT_ENABLED_STATE
 * 是系统权限，DevicePolicyManager.setApplicationHidden 只有 Device Owner 能用）。
 * 所以这里不装作能一键关，而是把电视上真实存在的语音包扫出来，
 * 拼好能直接用的 pm 命令，复制走执行一次就完事。
 */
public class DisableXiaoaiActivity extends Activity {

    private static final String[] CANDIDATES = {
            "com.xiaomi.voicecontrol",
            "com.xiaomi.voiceassist",
            "com.xiaomi.mitv.voiceassist",
            "com.xiaomi.mitv.voicecontrol",
            "com.xiaomi.mitv.voiceassistant",
            "com.xiaomi.aiasst.service",
            "com.xiaomi.voiceassistant",
            "com.miui.voiceassist",
            "com.xiaomi.tv.voice"
    };

    private StringBuilder commands = new StringBuilder();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_xiaoai);

        TextView tvFound = findViewById(R.id.tvFound);
        TextView tvCmd = findViewById(R.id.tvCmd);

        List<String> found = new ArrayList<>();
        for (String p : CANDIDATES) {
            if (installed(p)) found.add(p);
        }

        if (found.isEmpty()) {
            tvFound.setText("没扫到常见的语音包名，可能这台电视用的是别的名字。\n"
                    + "先用这条查一下真实包名：\n"
                    + "adb shell pm list packages | grep -i voice");
            commands.append("adb shell pm list packages | grep -i voice");
        } else {
            StringBuilder sb = new StringBuilder("在这台电视上找到：\n");
            for (String p : found) {
                sb.append("· ").append(p).append("\n");
                commands.append("adb shell pm disable-user --user 0 ").append(p).append("\n");
            }
            sb.append("\n执行下面命令后，它就不会再抢语音键了。随时可以恢复。");
            tvFound.setText(sb.toString());
        }

        tvCmd.setText(commands.toString().trim());

        findViewById(R.id.btnCopy).setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("cmd", commands.toString().trim()));
                ((TextView) findViewById(R.id.tvFound)).setText("已复制。粘到 ADB 里执行就行。");
            }
        });
    }

    private boolean installed(String pkg) {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(pkg, 0);
            return info != null;
        } catch (Exception e) {
            return false;
        }
    }
}
