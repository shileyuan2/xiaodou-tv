package com.xiaodou.tv;

import android.app.Application;
import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 兜底：任何未捕获异常都记一份日志，别让用户只看到"闪退"两个字。
 * 电视上没法看 logcat，日志写进应用私有目录，首页长按提示可查看。
 */
public class App extends Application {

    private static final String FILE = "crash.log";

    @Override
    public void onCreate() {
        super.onCreate();
        Config.migrate(this);
        final Thread.UncaughtExceptionHandler def = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                write(this, e);
            } catch (Throwable ignored) {
            }
            if (def != null) def.uncaughtException(t, e);
        });
    }

    private static File file(Context c) {
        File dir = c.getExternalFilesDir(null);
        if (dir == null) dir = c.getFilesDir();
        return new File(dir, FILE);
    }

    private static void write(Context c, Throwable e) {
        try {
            File f = file(c);
            String time = new SimpleDateFormat("MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
            try (FileWriter w = new FileWriter(f, true)) {
                w.write("===== " + time + " v" + BuildConfig.VERSION_NAME + " =====\n");
                w.write(Log.getStackTraceString(e));
                w.write("\n\n");
            }
        } catch (Exception ignored) {
        }
    }

    public static void log(Context c, String msg) {
        try {
            java.io.FileWriter w = new java.io.FileWriter(file(c), true);
            w.write(new java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.CHINA)
                    .format(new java.util.Date()) + "  " + msg + "\n");
            w.close();
        } catch (Throwable ignore) {
        }
    }

    public static String read(Context c) {
        try {
            File f = file(c);
            if (!f.exists()) return "";
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            try (java.io.FileInputStream in = new java.io.FileInputStream(f)) {
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            }
            String s = bos.toString("UTF-8");
            return s.length() > 6000 ? s.substring(s.length() - 6000) : s;
        } catch (Exception e) {
            return "";
        }
    }

    public static void clear(Context c) {
        try {
            File f = file(c);
            if (f.exists()) f.delete();
        } catch (Exception ignored) {
        }
    }
}
