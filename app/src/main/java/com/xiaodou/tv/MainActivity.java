package com.xiaodou.tv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.Button;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;

/** 首页：自检 + 一键盘点，给家人用也不至于迷路。 */
public class MainActivity extends Activity {

    private TextView tvState, tvHint;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);

        tvState = findViewById(R.id.tvState);
        tvHint = findViewById(R.id.tvHint);

        findViewById(R.id.btnStart).setOnClickListener(v -> {
            if (!hasMic()) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 21);
                }
                return;
            }
            WakeService.start(this);
            tvHint.setText("已开始待命。说\"小豆同学\"试试。");
            refresh();
        });

        findViewById(R.id.btnAcc).setOnClickListener(v -> openSystemPage(
                new String[]{Settings.ACTION_ACCESSIBILITY_SETTINGS, Settings.ACTION_SETTINGS},
                "这台电视没有标准的无障碍入口。手动路径：\n"
                        + "设置 → 更多设置 → 无障碍 → 已下载的服务 → 小豆助手 → 打开"));

        findViewById(R.id.btnOverlay).setOnClickListener(v -> {
            if (!Launch.openOverlaySetting(this)) {
                tvHint.setText("没找到悬浮窗设置页。手动路径：\n"
                        + "设置 → 应用 → 小豆助手 → 权限 → 显示悬浮窗");
            }
        });

        findViewById(R.id.btnSettings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        findViewById(R.id.btnTest).setOnClickListener(v ->
                startActivity(new Intent(this, VoiceActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));

        findViewById(R.id.btnUpdate).setOnClickListener(v -> checkUpdate());

        findViewById(R.id.btnBlock).setOnClickListener(v ->
                startActivity(new Intent(this, DisableXiaoaiActivity.class)));

        tvHint.setText("第一次用：先填 API Key → 开启无障碍 → 允许悬浮窗 → 点开始待命。"
                + "之后电视开机它自己就会起来。");

        // 上次崩过就把日志亮出来，别再让人猜
        String crash = App.read(this);
        if (!crash.isEmpty()) {
            tvHint.setText("上次有过一次崩溃。▲ 长按这行文字查看原因（点一下可清除）");
            tvHint.setOnLongClickListener(v -> {
                new AlertDialog.Builder(this)
                        .setTitle("崩溃日志")
                        .setMessage(crash)
                        .setPositiveButton("知道了", null)
                        .show();
                return true;
            });
            tvHint.setOnClickListener(v -> {
                App.clear(this);
                tvHint.setText("日志已清除");
                tvHint.setOnClickListener(null);
                tvHint.setOnLongClickListener(null);
            });
        }
    }

    /** 系统页面不一定存在，找不到就退回上一个，都找不到就告诉用户手动怎么点 */
    private void openSystemPage(String[] actions, String manualHint) {
        for (String a : actions) {
            try {
                Intent i = new Intent(a);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
                return;
            } catch (Exception ignored) {
            }
        }
        tvHint.setText(manualHint);
    }

    // ---------------- 更新 ----------------
    private void checkUpdate() {
        tvHint.setText("正在检查更新…（会在几个镜像之间自动切换）");
        Updater.check(this, new Updater.CheckCb() {
            @Override
            public void onResult(JSONObject info, String from) {
                int code = info.optInt("versionCode", 0);
                String name = info.optString("versionName", "");
                String log = info.optString("changelog", "无更新说明");
                if (code <= BuildConfig.VERSION_CODE) {
                    tvHint.setText("已是最新版本 v" + BuildConfig.VERSION_NAME);
                    return;
                }
                tvHint.setText("发现新版本 v" + name);
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("发现新版本 v" + name)
                        .setMessage(log)
                        .setPositiveButton("立即更新", (d, w) -> startDownload(info))
                        .setNegativeButton("以后再说", null)
                        .show();
            }

            @Override
            public void onFail(String err) {
                tvHint.setText("检查更新失败：" + err
                        + "\n检查一下网络，或者过会儿再试（会自动轮换镜像）。");
            }
        });
    }

    private void startDownload(JSONObject info) {
        if (!Updater.canInstall(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("需要安装权限")
                    .setMessage("请允许小豆助手安装应用，回来后再点一次检查更新。")
                    .setPositiveButton("去开启", (d, w) -> Updater.openInstallPermission(this))
                    .setNegativeButton("取消", null)
                    .show();
            return;
        }
        ProgressDialog pd = new ProgressDialog(this);
        pd.setMessage("正在下载…");
        pd.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        pd.setMax(100);
        pd.setCancelable(false);
        pd.show();

        Updater.download(this, info.optString("apk", "xiaodou.apk"), new Updater.ProgressCb() {
            @Override
            public void onProgress(int percent) {
                pd.setProgress(percent);
            }

            @Override
            public void onDone(File apk) {
                pd.dismiss();
                tvHint.setText("下载完成，正在拉起安装…");
                Updater.install(MainActivity.this, apk);
            }

            @Override
            public void onFail(String err) {
                pd.dismiss();
                tvHint.setText("下载失败：" + err + "\n所有镜像都试过了，可能是网络问题。");
            }
        });
    }

    private boolean hasMic() {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean accEnabled() {
        try {
            String s = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return s != null && s.contains(getPackageName());
        } catch (Exception e) {
            return false;
        }
    }

    private void refresh() {
        StringBuilder sb = new StringBuilder();
        sb.append(mark(hasMic(), "麦克风权限")).append("\n");
        sb.append(mark(accEnabled(), "无障碍服务（接管语音键）")).append("\n");
        sb.append(mark(Launch.canDrawOverlay(this), "悬浮窗权限（后台也能唤醒）")).append("\n");
        sb.append(mark(WakeService.RUNNING, "常驻待命")).append("\n");
        sb.append(mark(Config.asrReady(this), "语音识别 Key")).append("\n");
        sb.append(mark(Config.llmReady(this), "大模型 Key"));
        tvState.setText(sb.toString());
    }

    private String mark(boolean ok, String name) {
        return (ok ? "✔  " : "✘  ") + name;
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        refresh();
    }
}
