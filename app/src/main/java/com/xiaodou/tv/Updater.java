package com.xiaodou.tv;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/**
 * 更新器：一个仓库，多条镜像，谁快用谁。
 *
 * 清单 update.json 放在仓库根目录：
 * { "versionCode": 2, "versionName": "1.1", "apk": "xiaodou-v1.1.apk", "changelog": "..." }
 *
 * 国内访问 GitHub 时 raw 经常不通，所以先把请求套到几个公共加速前缀上再试，
 * 全部失败才认为没网。
 */
public class Updater {

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build();

    public interface CheckCb {
        void onResult(JSONObject info, String fromBase);

        void onFail(String err);
    }

    public interface ProgressCb {
        void onProgress(int percent);

        void onDone(File apk);

        void onFail(String err);
    }

    public static String repo(Context c) {
        return Config.get(c, "update_repo", "silence/xiaodou-tv");
    }

    /** 同一条路径展开成多条可尝试的地址，按国内可用性排序 */
    private static List<String> mirrorUrls(String repo, String path) {
        List<String> l = new ArrayList<>();
        String raw = "https://raw.githubusercontent.com/" + repo + "/main/" + path;
        l.add("https://ghproxy.net/" + raw);
        l.add("https://gh-proxy.com/" + raw);
        l.add("https://cdn.jsdelivr.net/gh/" + repo + "@main/" + path);
        l.add(raw);
        return l;
    }

    public static void check(Context ctx, CheckCb cb) {
        new Thread(() -> {
            String repo = repo(ctx);
            String lastErr = "没有可用的更新源";
            for (String url : mirrorUrls(repo, "update.json")) {
                try {
                    Request req = new Request.Builder().url(url)
                            .addHeader("Cache-Control", "no-cache").build();
                    try (Response r = HTTP.newCall(req).execute()) {
                        if (!r.isSuccessful() || r.body() == null) {
                            lastErr = url + " → HTTP " + r.code();
                            continue;
                        }
                        String s = r.body().string();
                        JSONObject o = new JSONObject(s);
                        if (o.has("versionCode")) {
                            cb.onResult(o, url);
                            return;
                        }
                        lastErr = "清单格式不对";
                    }
                } catch (Exception e) {
                    lastErr = e.getClass().getSimpleName();
                }
            }
            cb.onFail(lastErr);
        }, "update-check").start();
    }

    public static void download(Context ctx, String apkPath, ProgressCb cb) {
        new Thread(() -> {
            String repo = repo(ctx);
            String lastErr = "所有镜像都下载失败";
            for (String url : mirrorUrls(repo, apkPath)) {
                try {
                    cb.onProgress(0);
                    Request req = new Request.Builder().url(url).build();
                    try (Response r = HTTP.newCall(req).execute()) {
                        if (!r.isSuccessful() || r.body() == null) {
                            lastErr = "HTTP " + r.code();
                            continue;
                        }
                        long total = r.body().contentLength();
                        File out = new File(ctx.getCacheDir(), "update.apk");
                        if (out.exists() && !out.delete()) {
                            lastErr = "删不掉旧安装包";
                            continue;
                        }
                        try (InputStream in = r.body().byteStream();
                             FileOutputStream fos = new FileOutputStream(out)) {
                            byte[] buf = new byte[8192];
                            long got = 0;
                            int n;
                            while ((n = in.read(buf)) > 0) {
                                fos.write(buf, 0, n);
                                got += n;
                                if (total > 0) cb.onProgress((int) (got * 100 / total));
                            }
                            fos.flush();
                        }
                        if (out.length() < 200 * 1024) {
                            lastErr = "下到的包不完整";
                            continue;
                        }
                        cb.onProgress(100);
                        cb.onDone(out);
                        return;
                    }
                } catch (Exception e) {
                    lastErr = e.getClass().getSimpleName();
                }
            }
            cb.onFail(lastErr);
        }, "update-dl").start();
    }

    public static boolean canInstall(Context ctx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            return ctx.getPackageManager().canRequestPackageInstalls();
        }
        return true;
    }

    public static void openInstallPermission(Activity act) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + act.getPackageName())));
            }
        } catch (Exception ignored) {
        }
    }

    /** 用自带 ContentProvider 共享文件，绕开 7.0 之后禁止 file:// 的限制 */
    public static void install(Context ctx, File apk) {
        Uri uri = Uri.parse("content://" + ctx.getPackageName() + ".apkprovider/" + apk.getName());
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        ctx.startActivity(i);
    }
}
