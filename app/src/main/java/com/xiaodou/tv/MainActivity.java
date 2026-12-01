package com.xiaodou.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.os.Bundle;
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
                tvHint.setText("检查更新失败：" + err + "\n检查一下网络，或者过会儿再试。");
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
                tvHint.setText("下载失败：" + err + "\n所有线路都试过了，可能是网络问题。");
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
