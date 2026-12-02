package com.xiaodou.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Build;
import android.content.Intent;
import android.os.Bundle;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.speech.RecognizerIntent;

import java.util.List;
import android.view.KeyEvent;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.File;

/**
 * 设置与更新。只做四件事：看配置状态、进接口设置、检查更新、翻看错误日志。
 */
public class MainActivity extends Activity {

    private TextView tvState, tvHint;

    @Override
    protected void onCreate(Bundle b) {
        // 只有从菜单键进来才允许显示，防止开机或误触把它当首页弹出来
        if (!getIntent().getBooleanExtra("from_menu", false)) {
            finish();
            return;
        }
        super.onCreate(b);
        setContentView(R.layout.activity_main);

        tvState = findViewById(R.id.tvState);
        tvHint = findViewById(R.id.tvHint);

        findViewById(R.id.btnSettings).setOnClickListener(v ->
                startActivity(new Intent(this, SettingsActivity.class)));

        findViewById(R.id.btnTest).setOnClickListener(v -> {
            startActivity(new Intent(this, VoiceActivity.class));
            finish();
        });

        findViewById(R.id.btnUpdate).setOnClickListener(v -> checkUpdate());

        findViewById(R.id.btnMic).setOnClickListener(v -> runMicProbe());

        findViewById(R.id.btnLog).setOnClickListener(v -> {
            String log = App.read(this);
            if (log == null || log.trim().isEmpty()) {
                tvHint.setText("没有错误日志。");
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("错误日志")
                    .setMessage(log)
                    .setPositiveButton("清除", (d, w) -> {
                        App.clear(this);
                        tvHint.setText("日志已清除。");
                    })
                    .setNegativeButton("关闭", null)
                    .show();
        });

        tvHint.setText("提示：在语音界面按「菜单键」可以回到这里。");

        TvUi.bindFocus(getWindow().getDecorView());
        findViewById(R.id.btnUpdate).post(() -> findViewById(R.id.btnUpdate).requestFocus());
    }

    /** 量一下这台电视到底能不能录到声音，别再猜了 */
    private void runMicProbe() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            tvHint.setText("还没有录音权限，正在申请…");
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 31);
            return;
        }
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("麦克风自检")
                .setMessage("正在逐个音源采样，对着电视说几句话…")
                .setCancelable(false)
                .create();
        dlg.show();
        new Thread(() -> {
            String rep = "系统语音识别服务：" + recognizers() + "\n\n"
                    + MicProbe.report(MicProbe.run());
            runOnUiThread(() -> {
                dlg.dismiss();
                new AlertDialog.Builder(this)
                        .setTitle("麦克风自检结果")
                        .setMessage(rep)
                        .setPositiveButton("知道了", null)
                        .setNegativeButton("复制结果", (d, w) -> {
                            android.content.ClipboardManager cm =
                                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                            if (cm != null) cm.setPrimaryClip(
                                    android.content.ClipData.newPlainText("mic", rep));
                            tvHint.setText("已复制，可以发给我。");
                        })
                        .show();
            });
        }, "mic-probe").start();
    }

    /** 电视上有没有能接收"说话转文字"的服务，有就不必自己录音 */
    private String recognizers() {
        try {
            Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            List<ResolveInfo> list = getPackageManager().queryIntentActivities(i, 0);
            if (list == null || list.isEmpty()) return "没找到（只能自己录音）";
            StringBuilder sb = new StringBuilder("找到 " + list.size() + " 个：");
            for (ResolveInfo r : list) {
                if (r.activityInfo == null) continue;
                if (getPackageName().equals(r.activityInfo.packageName)) continue; // 跳过自己
                sb.append("\n  · ").append(r.activityInfo.packageName);
            }
            return sb.toString();
        } catch (Exception e) {
            return "查询失败：" + e.getClass().getSimpleName();
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == 31) {
            if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) runMicProbe();
            else tvHint.setText("录音权限被拒绝，自检没法做。");
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        StringBuilder sb = new StringBuilder();
        sb.append(mark(Config.asrReady(this), "语音识别 Key")).append("\n");
        sb.append(mark(Config.llmReady(this), "大模型 Key")).append("\n");
        sb.append(mark(true, "识别接口：" + Config.get(this, Config.K_ASR_BASE, Config.DEFAULT_ASR_BASE))).append("\n");
        sb.append(mark(true, "大模型：" + Config.get(this, Config.K_LLM_MODEL, Config.DEFAULT_LLM_MODEL))).append("\n");
        sb.append("版本：v").append(BuildConfig.VERSION_NAME);
        tvState.setText(sb.toString());
    }

    private String mark(boolean ok, String label) {
        return (ok ? "✓ " : "○ ") + label;
    }

    // ---------------- 更新 ----------------
    private void checkUpdate() {
        tvHint.setText("正在检查更新…");
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("检查更新")
                .setMessage("正在检查更新…\n（4 条线路依次问，取最新版本）")
                .setCancelable(false)
                .setNegativeButton("关闭", null)
                .create();
        dlg.show();

        Updater.check(this, new Updater.CheckCb() {
            @Override
            public void onResult(JSONObject info, String from) {
                int code = info.optInt("versionCode", 0);
                String name = info.optString("versionName", "");
                String log = info.optString("changelog", "无更新说明");
                if (dlg.isShowing()) dlg.dismiss();
                App.log(MainActivity.this, "更新清单来自: " + from + " versionCode=" + code);
                if (code <= BuildConfig.VERSION_CODE) {
                    tvHint.setText("已是最新版本 v" + BuildConfig.VERSION_NAME);
                    new AlertDialog.Builder(MainActivity.this)
                            .setTitle("已是最新版本")
                            .setMessage("当前 v" + BuildConfig.VERSION_NAME + "（" + BuildConfig.VERSION_CODE + "）\n线上 v" + name + "（" + code + "）\n清单来自：" + from)
                            .setPositiveButton("知道了", null)
                            .show();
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
                if (dlg.isShowing()) dlg.dismiss();
                App.log(MainActivity.this, "检查更新失败: " + err);
                tvHint.setText("检查更新失败：" + err);
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("检查更新失败")
                        .setMessage(err + "\n\n可能是电视没联网，或连不上 GitHub。\n点“看日志”能看到每条线路的具体错误。")
                        .setPositiveButton("重试", (d, w) -> checkUpdate())
                        .setNegativeButton("关闭", null)
                        .show();
            }
        });
    }

    private void startDownload(JSONObject info) {
        if (!Updater.canInstall(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("需要安装权限")
                    .setMessage("请允许小豆语音助手安装应用，回来后再点一次检查更新。")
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
                tvHint.setText("下载失败：" + err);
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle("下载失败")
                        .setMessage("所有线路都试过了：" + err
                                + "\n\n包没下全，直接取消安装，不会装坏。\n可以点「重试」再走一遍，或者用手机/飞书那边发来的 APK 手动装。")
                        .setPositiveButton("重试", (d2, w2) -> startDownload(info))
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            startActivity(new Intent(this, VoiceActivity.class));
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}
