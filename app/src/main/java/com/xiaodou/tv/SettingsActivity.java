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
        android.widget.CheckBox cbRecord = findViewById(R.id.cbRecord);
        cbRecord.setChecked(Config.getBool(this, Config.K_FORCE_RECORD, false));

        findViewById(R.id.btnSave).setOnClickListener(v -> {
            Config.set(this, Config.K_ASR_BASE, etAsrBase.getText().toString());
            Config.set(this, Config.K_ASR_KEY, etAsrKey.getText().toString());
            Config.set(this, Config.K_ASR_MODEL, etAsrModel.getText().toString());
            Config.set(this, Config.K_LLM_BASE, etLlmBase.getText().toString());
            Config.set(this, Config.K_LLM_KEY, etLlmKey.getText().toString());
            Config.set(this, Config.K_LLM_MODEL, etLlmModel.getText().toString());
            Config.set(this, Config.K_WAKE_WORDS, etWake.getText().toString());
            Config.set(this, "update_repo", etRepo.getText().toString());
            Config.setBool(this, Config.K_FORCE_RECORD, cbRecord.isChecked());

            finish();
        });
    }
}
