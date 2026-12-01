package com.xiaodou.tv;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

/** 统一的唤醒入口：无论来自语音词、遥控器按键还是外部 Intent，都从这里进。 */
public class Launch {

    public static final String EXTRA_SOURCE = "source";

    public static void wake(Context ctx, String source) {
        try {
            Intent i = new Intent(ctx, VoiceActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            i.putExtra(EXTRA_SOURCE, source);
            ctx.startActivity(i);
            screenOn(ctx);
        } catch (Exception e) {
            notifyFallback(ctx, "小豆需要一次点击", e.getMessage());
        }
    }

    /** 后台拉起界面失败时，退化成通知，点一下即进 */
    private static void notifyFallback(Context ctx, String title, String msg) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            String ch = "xiaodou_wake";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(new NotificationChannel(ch, "小豆唤醒",
                        NotificationManager.IMPORTANCE_HIGH));
            }
            Intent i = new Intent(ctx, VoiceActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(ctx, 99, i, flags);
            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(ctx, ch) : new Notification.Builder(ctx);
            b.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle(title)
                    .setContentText(msg == null ? "点按唤醒小豆" : msg)
                    .setAutoCancel(true)
                    .setContentIntent(pi);
            nm.notify(99, b.build());
        } catch (Exception ignored) {
        }
    }

    /** 唤醒时把屏幕点亮，避免息屏状态下白唤 */
    public static void screenOn(Context ctx) {
        try {
            PowerManager pm = (PowerManager) ctx.getSystemService(Context.POWER_SERVICE);
            if (pm != null && !pm.isScreenOn()) {
                PowerManager.WakeLock wl = pm.newWakeLock(
                        PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "xiaodou:screen");
                wl.acquire(4000);
            }
        } catch (Exception ignored) {
        }
    }

    public static boolean canDrawOverlay(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return Settings.canDrawOverlays(ctx);
        }
        return true;
    }

    public static boolean openOverlaySetting(Activity act) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:" + act.getPackageName()));
            act.startActivity(i);
            return true;
        } catch (Exception ignored) {
        }
        try {
            act.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION));
            return true;
        } catch (Exception ignored) {
        }
        return false;
    }
}
