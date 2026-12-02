package com.xiaodou.tv;

import android.app.Activity;
import android.content.Context;
import android.widget.Toast;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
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

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 所有回调都必须回到主线程：调用方会直接改界面，后台线程碰 View 会闪退 */
    private static void ui(Runnable r) {
        MAIN.post(r);
    }

    public interface CheckCb {
        void onResult(JSONObject info, String fromBase);

        void onFail(String err);
    }

    public interface ProgressCb {
        void onProgress(int percent);

        void onDone(File apk);

        void onFail(String err);
    }

    /** 默认更新源：一条可直连的清单地址（GitHub 打通后换成 your/your-repo 这种仓库名即可） */
    public static final String DEFAULT_SOURCE = "shileyuan2/xiaodou-tv";

    public static String repo(Context c) {
        return Config.get(c, "update_repo", DEFAULT_SOURCE);
    }

    private static boolean isDirect(String s) {
        return s != null && (s.startsWith("http://") || s.startsWith("https://"));
    }

    /** 同一条路径展开成多条可尝试的地址，按国内可用性排序 */
    private static List<String> mirrorUrls(String repo, String path) {
        List<String> l = new ArrayList<>();
        // 清单里直接给绝对地址：不需要任何镜像，也不该再拼前缀
        if (isDirect(path)) {
            l.add(path);
            return l;
        }
        // 更新源本身就是一条完整地址（临时直链模式）
        if (isDirect(repo)) {
            if (path.endsWith("update.json")) l.add(repo);
            return l;
        }
        String raw = "https://raw.githubusercontent.com/" + repo + "/main/" + path;
        if (path.endsWith(".apk")) {
            String name = path.substring(path.lastIndexOf('/') + 1);
            l.add("https://github.com/" + repo + "/releases/latest/download/" + name);
            l.add("https://gh-proxy.com/https://github.com/" + repo + "/releases/latest/download/" + name);
            l.add("https://ghproxy.net/https://github.com/" + repo + "/releases/latest/download/" + name);
        }
        l.add("https://gh-proxy.com/" + raw);
        l.add("https://cdn.jsdelivr.net/gh/" + repo + "@main/" + path);
        l.add(raw);
        l.add("https://ghproxy.net/" + raw);
        return l;
    }

    private static boolean hasNetwork() {
        String[] probes = {"https://connect.rom.miui.com/generate_204",
                "https://www.baidu.com/favicon.ico"};
        for (String u : probes) {
            try {
                Request req = new Request.Builder().url(u).build();
                try (Response r = HTTP.newCall(req).execute()) {
                    if (r.code() > 0) return true;
                }
            } catch (Exception ignore) {
            }
        }
        return false;
    }

    public static void check(Context ctx, CheckCb cb) {
        new Thread(() -> {
            String repo = repo(ctx);
            String lastErr = "没有可用的更新源";
            // 先判断电视到底能不能上网，免得把"没网"报成"仓库有问题"
            if (!hasNetwork()) {
                App.log(ctx, "网络探测失败：电视连不上外网");
                ui(() -> cb.onFail("电视连不上外网。请先确认电视能正常上网（打开任意应用看看），再重试。"));
                return;
            }
            App.log(ctx, "网络正常，开始检查更新源");
            JSONObject best = null;
            String bestFrom = null;
            // 各镜像 CDN 缓存进度不一致：全部走一遍取最大版本号，避免把新版误判成"已是最新"
            for (String url : mirrorUrls(repo, "update.json")) {
                try {
                    String reqUrl = isDirect(url) ? url
                            : url + (url.contains("?") ? "&" : "?") + "t=" + System.currentTimeMillis();
                    Request req = new Request.Builder().url(reqUrl)
                            .addHeader("Cache-Control", "no-cache, no-store")
                            .addHeader("Pragma", "no-cache").build();
                    try (Response r = HTTP.newCall(req).execute()) {
                        if (!r.isSuccessful() || r.body() == null) {
                            lastErr = url + " → HTTP " + r.code();
                            App.log(ctx, "线路失败 " + lastErr);
                            continue;
                        }
                        JSONObject o = new JSONObject(r.body().string());
                        if (!o.has("versionCode")) {
                            lastErr = "清单格式不对";
                            continue;
                        }
                        if (best == null || o.optInt("versionCode", 0) > best.optInt("versionCode", 0)) {
                            best = o;
                            bestFrom = url;
                        }
                    }
                } catch (Exception e) {
                    lastErr = e.getClass().getSimpleName();
                }
            }
            final JSONObject fb = best;
            final String fu = bestFrom;
            final String fe = lastErr;
            if (fb != null) {
                ui(() -> cb.onResult(fb, fu));
            } else {
                ui(() -> cb.onFail(fe));
            }
        }, "update-check").start();
    }

    public static void download(Context ctx, String apkPath, ProgressCb cb) {
        new Thread(() -> {
            String repo = repo(ctx);
            String lastErr = "所有镜像都下载失败";
            for (String url : mirrorUrls(repo, apkPath)) {
                try {
                    ui(() -> cb.onProgress(0));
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
                            int lastPct = -1;
                            while ((n = in.read(buf)) > 0) {
                                fos.write(buf, 0, n);
                                got += n;
                                if (total > 0) {
                                    int pct = (int) (got * 100 / total);
                                    if (pct != lastPct) {
                                        lastPct = pct;
                                        final int fp = pct;
                                        ui(() -> cb.onProgress(fp));
                                    }
                                }
                            }
                            fos.flush();
                        }
                        if (total > 0 && out.length() != total) {
                            lastErr = "包传断了（" + out.length() + "/" + total + " 字节）";
                            App.log(ctx, "下载不完整：" + url + " " + lastErr);
                            continue;
                        }
                        if (out.length() < 200 * 1024) {
                            lastErr = "下到的包太小";
                            continue;
                        }
                        // 真开一次 Zip，确认是个完整 APK，避免装到半截包
                        if (!isValidApk(out)) {
                            lastErr = "包损坏，装不了（" + out.length() + " 字节）";
                            App.log(ctx, "校验失败：" + url + " " + lastErr);
                            continue;
                        }
                        ui(() -> cb.onProgress(100));
                        final File fo = out;
                        ui(() -> cb.onDone(fo));
                        return;
                    }
                } catch (Exception e) {
                    lastErr = e.getClass().getSimpleName();
                }
            }
            final String fe = lastErr;
            ui(() -> cb.onFail(fe));
        }, "update-dl").start();
    }

    /** 能不能当 APK 装：必须是完整 zip 且含 AndroidManifest.xml */
    private static boolean isValidApk(File f) {
        java.util.zip.ZipFile z = null;
        try {
            z = new java.util.zip.ZipFile(f);
            return z.getEntry("AndroidManifest.xml") != null
                    && z.getEntry("classes.dex") != null;
        } catch (Throwable e) {
            return false;
        } finally {
            if (z != null) try { z.close(); } catch (Exception ignore) {}
        }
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
        try {
            ctx.startActivity(i);
        } catch (Exception e) {
            App.log(ctx, "拉起安装失败: " + e);
            Toast.makeText(ctx, "这台电视没有安装器可以拉起，试着用 U 盘或手机推送安装",
                    Toast.LENGTH_LONG).show();
        }
    }
}
