package com.xiaodou.tv;

import android.app.Activity;
import android.os.Bundle;
import android.widget.EditText;

public class SettingsActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_settings);

        TvUi.bindFocus(getWindow().getDecorView());

        EditText etAsrBase = findViewById(R.id.etAsrBase);
        EditText etAsrKey = findViewById(R.id.etAsrKey);
        EditText etAsrModel = findViewById(R.id.etAsrModel);
        EditText etLlmBase = findViewById(R.id.etLlmBase);
        EditText etLlmKey = findViewById(R.id.etLlmKey);
        EditText etLlmModel = findViewById(R.id.etLlmModel);
        EditText etWake = findViewById(R.id.etWake);
        EditText etRepo = findViewById(R.id.etRepo);

        etAsrBase.setText(Config.get(this, Config.K_ASR_BASE, Config.DEFAULT_ASR_BASE));
        etAsrKey.setText(Config.get(this, Config.K_ASR_KEY, ""));
        etAsrModel.setText(Config.get(this, Config.K_ASR_MODEL, Config.DEFAULT_ASR_MODEL));
        etLlmBase.setText(Config.get(this, Config.K_LLM_BASE, Config.DEFAULT_LLM_BASE));
        etLlmKey.setText(Config.get(this, Config.K_LLM_KEY, ""));
        etLlmModel.setText(Config.get(this, Config.K_LLM_MODEL, Config.DEFAULT_LLM_MODEL));
        etWake.setText(Config.get(this, Config.K_WAKE_WORDS, Config.DEFAULT_WAKE));
        etRepo.setText(Config.get(this, "update_repo", Updater.DEFAULT_SOURCE));
        android.widget.CheckBox cbAutoArm = findViewById(R.id.cbAutoArm);
        cbAutoArm.setChecked(Config.getBool(this, Config.K_AUTO_ARM, true));
        android.widget.CheckBox cbAlwaysKeyboard = findViewById(R.id.cbAlwaysKeyboard);
        String keyMode = Config.get(this, Config.K_KEY_MODE, "auto");
        cbAlwaysKeyboard.setChecked("always".equals(keyMode));
        android.widget.CheckBox cbBlockIme = findViewById(R.id.cbBlockIme);
        cbBlockIme.setChecked(Config.getBool(this, Config.K_BLOCK_IME, false));
        android.widget.CheckBox cbRecord = findViewById(R.id.cbRecord);
        cbRecord.setChecked(Config.getBool(this, Config.K_FORCE_RECORD, false));

        findViewById(R.id.btnClearHist).setOnClickListener(v ->
                new android.app.AlertDialog.Builder(this)
                        .setTitle("清空对话记录？")
                        .setMessage("清掉之后，它就不记得之前聊过什么了。")
                        .setPositiveButton("清空", (d, w) -> {
                            new android.app.AlertDialog.Builder(this)
                                    .setTitle("再确认一次")
                                    .setMessage("这会连备份一起删掉，删了找不回来。确定清空？")
                                    .setPositiveButton("确定清空", (dd, ww) -> {
                                        HistoryStore.clear(this);
                                        App.log(this, "已清空对话记录");
                                        new android.app.AlertDialog.Builder(this)
                                                .setTitle("已清空")
                                                .setMessage("下次打开就是全新的对话。")
                                                .setPositiveButton("知道了", null).show();
                                    })
                                    .setNegativeButton("取消", null).show();
                        })
                        .setNegativeButton("取消", null).show());

        findViewById(R.id.btnIme).setOnClickListener(v -> {
            try {
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showInputMethodPicker();
                new android.app.AlertDialog.Builder(this)
                        .setTitle("请选带电键盘的那个输入法")
                        .setMessage("刚才弹出的是输入法选择框，选有「小焦同学」那一项。\n\n"
                                + "这台电视的语音键必须配合键盘才生效：键盘不出现，按语音键就是小爱。\n\n"
                                + "所以这里要选系统自带的输入法（会显示键盘的那个），不要选小焦。")
                        .setPositiveButton("知道了", null).show();
            } catch (Throwable t) {
                App.log(this, "切换输入法失败: " + t);
                new android.app.AlertDialog.Builder(this)
                        .setTitle("这台电视没有输入法选择框")
                        .setMessage("请到 系统设置 → 输入法/键盘 里手动选择「小焦同学」。")
                        .setPositiveButton("知道了", null).show();
            }
        });

        findViewById(R.id.btnMicAsr).setOnClickListener(v -> {
            final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                    .setTitle("正在录 6 秒")
                    .setMessage("现在对着电视正常说一句话，比如：今天天气怎么样")
                    .setCancelable(false)
                    .setNegativeButton("取消", null)
                    .create();
            dlg.show();
            MicAsrTest.run(this, 6, report -> {
                if (dlg.isShowing()) dlg.dismiss();
                App.log(this, "麦克风实测：\n" + report);
                new android.app.AlertDialog.Builder(this)
                        .setTitle("麦克风实测结果")
                        .setMessage(report)
                        .setPositiveButton("知道了", null)
                        .show();
            });
        });

        findViewById(R.id.btnProbe).setOnClickListener(v -> {
            String rep = DeviceProbe.report(this);
            App.log(this, "环境探测：\n" + rep);
            new android.app.AlertDialog.Builder(this)
                    .setTitle("环境探测结果")
                    .setMessage(rep)
                    .setPositiveButton("知道了", null)
                    .show();
        });

        findViewById(R.id.btnRole).setOnClickListener(v -> requestAssistantRole());

        findViewById(R.id.btnTest).setOnClickListener(v -> {
            final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                    .setTitle("连接测试")
                    .setMessage("正在用界面上填的值真发一次请求…")
                    .setCancelable(false)
                    .setNegativeButton("关闭", null)
                    .create();
            dlg.show();
            ApiProbe.run(this,
                    etLlmBase.getText().toString(), etLlmKey.getText().toString(),
                    etLlmModel.getText().toString(),
                    etAsrBase.getText().toString(), etAsrKey.getText().toString(),
                    (report, allOk) -> {
                        if (dlg.isShowing()) dlg.dismiss();
                        new android.app.AlertDialog.Builder(this)
                                .setTitle(allOk ? "✅ 连接正常" : "❌ 有问题，看下面")
                                .setMessage(report)
                                .setPositiveButton("知道了", null)
                                .show();
                        App.log(this, "连接测试：\n" + report);
                    });
        });

        findViewById(R.id.btnSave).setOnClickListener(v -> {
            Config.set(this, Config.K_ASR_BASE, etAsrBase.getText().toString());
            Config.set(this, Config.K_ASR_KEY, etAsrKey.getText().toString());
            Config.set(this, Config.K_ASR_MODEL, etAsrModel.getText().toString());
            Config.set(this, Config.K_LLM_BASE, etLlmBase.getText().toString());
            Config.set(this, Config.K_LLM_KEY, etLlmKey.getText().toString());
            Config.set(this, Config.K_LLM_MODEL, etLlmModel.getText().toString());
            Config.set(this, Config.K_WAKE_WORDS, etWake.getText().toString());
            Config.set(this, "update_repo", etRepo.getText().toString());
            Config.setBool(this, Config.K_AUTO_ARM, cbAutoArm.isChecked());
            if (cbAlwaysKeyboard.isChecked()) Config.set(this, Config.K_KEY_MODE, "always");
            else if (cbBlockIme.isChecked()) Config.set(this, Config.K_KEY_MODE, "block");
            else Config.set(this, Config.K_KEY_MODE, "auto");
            Config.setBool(this, Config.K_BLOCK_IME, cbBlockIme.isChecked());
            Config.setBool(this, Config.K_FORCE_RECORD, cbRecord.isChecked());

            finish();
        });
    }

    /** 试着申请系统默认助手；申请成功，语音键就有机会直接落到我们身上 */
    private void requestAssistantRole() {
        if (android.os.Build.VERSION.SDK_INT < 29) {
            new android.app.AlertDialog.Builder(this)
                    .setTitle("系统不支持")
                    .setMessage("这台电视的安卓版本低于 10，没有「默认助手角色」这套机制，只能走输入法或识别入口。")
                    .setPositiveButton("知道了", null).show();
            return;
        }
        try {
            android.app.role.RoleManager rm =
                    (android.app.role.RoleManager) getSystemService(android.content.Context.ROLE_SERVICE);
            if (rm == null || !rm.isRoleAvailable(android.app.role.RoleManager.ROLE_ASSISTANT)) {
                new android.app.AlertDialog.Builder(this)
                        .setTitle("这台电视没开放这个开关")
                        .setMessage("厂商把「默认助手角色」关掉了，第三方申请不了。\n\n"
                                + "这不是代码问题，是系统不开放。走输入法那条路更实际。")
                        .setPositiveButton("知道了", null).show();
                return;
            }
            startActivityForResult(
                    rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_ASSISTANT), 9001);
        } catch (Throwable t) {
            App.log(this, "申请默认助手失败: " + t);
            new android.app.AlertDialog.Builder(this)
                    .setTitle("申请失败")
                    .setMessage(String.valueOf(t))
                    .setPositiveButton("知道了", null).show();
        }
    }
}
