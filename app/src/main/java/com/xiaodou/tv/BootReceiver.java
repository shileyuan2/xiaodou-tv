package com.xiaodou.tv;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 开机自启：电视一上电，小豆就待命。 */
public class BootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent == null ? "" : intent.getAction();
        if (Intent.ACTION_BOOT_COMPLETED.equals(a)
                || "android.intent.action.LOCKED_BOOT_COMPLETED".equals(a)
                || "android.intent.action.MY_PACKAGE_REPLACED".equals(a)) {
            if (Config.getBool(context, Config.K_AUTO_BOOT, true)) {
                WakeService.start(context);
            }
        }
    }
}
