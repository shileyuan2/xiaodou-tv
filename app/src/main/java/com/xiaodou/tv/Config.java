package com.xiaodou.tv;

import android.content.Context;
import android.content.SharedPreferences;

public class Config {
    private static final String PREF = "xiaodou_cfg";

    public static final String K_ASR_BASE = "asr_base";
    public static final String K_ASR_KEY = "asr_key";
    public static final String K_ASR_MODEL = "asr_model";
    public static final String K_LLM_BASE = "llm_base";
    public static final String K_LLM_KEY = "llm_key";
    public static final String K_LLM_MODEL = "llm_model";
    public static final String K_WAKE_WORDS = "wake_words";
    public static final String K_TTS = "tts_on";
    public static final String K_AUTO_BOOT = "auto_boot";
    public static final String K_MIC_GAIN = "mic_gain";
    public static final String K_KEYCODE = "voice_keycode";
    public static final String K_BLOCK_XIAOAI = "block_xiaoai";

    public static final String DEFAULT_ASR_BASE = "https://api.deepseek.com";
    public static final String DEFAULT_ASR_MODEL = "deepseek-asr";
    public static final String DEFAULT_LLM_BASE = "https://api.deepseek.com";
    public static final String DEFAULT_LLM_MODEL = "deepseek-flash";
    public static final String DEFAULT_WAKE = "小豆同学,小豆小豆,豆豆同学,小豆";

    public static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String get(Context c, String k, String def) {
        String v = sp(c).getString(k, null);
        return (v == null || v.trim().length() == 0) ? def : v.trim();
    }

    public static void set(Context c, String k, String v) {
        sp(c).edit().putString(k, v).apply();
    }

    public static boolean getBool(Context c, String k, boolean def) {
        return sp(c).getBoolean(k, def);
    }

    public static void setBool(Context c, String k, boolean v) {
        sp(c).edit().putBoolean(k, v).apply();
    }

    public static int getInt(Context c, String k, int def) {
        return sp(c).getInt(k, def);
    }

    public static void setInt(Context c, String k, int v) {
        sp(c).edit().putInt(k, v).apply();
    }

    public static String asrKey(Context c) {
        String k = get(c, K_ASR_KEY, "");
        if (k.length() > 8) return k;
        // 走 DeepSeek 时，语音识别和对话共用同一把 Key，填一次就行
        if (get(c, K_ASR_BASE, DEFAULT_ASR_BASE).contains("deepseek.com")) {
            return get(c, K_LLM_KEY, "");
        }
        return k;
    }

    public static boolean asrReady(Context c) {
        return asrKey(c).length() > 8;
    }

    public static boolean llmReady(Context c) {
        return get(c, K_LLM_KEY, "").length() > 8;
    }

    public static String joinUrl(String base, String path) {
        if (base == null) base = "";
        base = base.trim();
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (base.endsWith(path)) return base;
        return base + path;
    }
}
