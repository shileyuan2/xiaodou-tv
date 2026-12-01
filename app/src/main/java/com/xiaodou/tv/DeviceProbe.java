package com.xiaodou.tv;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.provider.Settings;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.List;

/**
 * 环境探测：把"能不能替换/劫持小爱"这件事实测出来，不靠猜。
 * 只看本机公开信息，不改任何系统设置。
 */
public class DeviceProbe {

    public static String report(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("机型：").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
        sb.append("系统：Android ").append(Build.VERSION.RELEASE)
                .append("（SDK ").append(Build.VERSION.SDK_INT).append("）\n\n");

        // 1. 默认语音助手是谁
        String vis = Settings.Secure.getString(c.getContentResolver(), "voice_interaction_service");
        sb.append("【默认语音助手】\n").append(vis == null ? "未设置" : vis).append("\n\n");

        // 2. 系统里有哪些语音助手服务
        sb.append("【系统语音助手服务】\n");
        Intent vi = new Intent("android.service.voice.VoiceInteractionService");
        List<ResolveInfo> vlist = c.getPackageManager().queryIntentServices(vi, 0);
        if (vlist == null || vlist.isEmpty()) sb.append("没找到\n");
        else for (ResolveInfo r : vlist) sb.append("· ").append(r.serviceInfo.packageName).append("\n");
        sb.append("\n");

        // 3. 有没有可用的语音识别服务
        sb.append("【语音识别服务】\n");
        Intent ri = new Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        List<ResolveInfo> rlist = c.getPackageManager().queryIntentActivities(ri, 0);
        if (rlist == null || rlist.isEmpty()) sb.append("没找到（系统识别入口不可用）\n");
        else for (ResolveInfo r : rlist) sb.append("· ").append(r.activityInfo.packageName).append("\n");
        sb.append("\n");

        // 4. 能不能申请成为默认助手（安卓 10 起才有角色机制）
        sb.append("【默认助手角色】\n");
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                android.app.role.RoleManager rm = (android.app.role.RoleManager)
                        c.getSystemService(Context.ROLE_SERVICE);
                boolean available = rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT);
                boolean held = rm != null && rm.isRoleHeld(android.app.role.RoleManager.ROLE_ASSISTANT);
                sb.append(available ? "可申请" : "系统未开放这个角色");
                sb.append(held ? "（已被本应用持有）" : "").append("\n");
            } catch (Throwable t) {
                sb.append("查询失败：").append(t.getClass().getSimpleName()).append("\n");
            }
        } else {
            sb.append("系统版本过低，没有角色机制\n");
        }
        sb.append("\n");

        // 5. 输入法（语音键那条通路）
        sb.append("【输入法】\n");
        InputMethodManager imm = (InputMethodManager) c.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            for (InputMethodInfo i : imm.getEnabledInputMethodList()) {
                sb.append("· ").append(i.getPackageName()).append("\n");
            }
        } else {
            sb.append("读不到\n");
        }
        sb.append("\n");

        // 6. 无障碍是否已开（读小爱屏幕文字要靠它）
        sb.append("【无障碍】\n");
        String acc = Settings.Secure.getString(c.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        sb.append(acc == null || acc.isEmpty() ? "没有任何无障碍服务在跑\n" : acc + "\n");

        return sb.toString();
    }
}
