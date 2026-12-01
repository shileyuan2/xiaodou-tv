package com.xiaodou.tv;

import android.content.Context;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.util.Base64;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 语音播报：优先走 DeepSeek 的 TTS（音色统一、不依赖电视机有没有中文引擎），
 * 接口不通就退回系统 TTS，再不行就静默——但屏幕上的字一直都在。
 */
public class TtsSpeaker {

    private static TtsSpeaker inst;

    private final Context ctx;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextToSpeech sys;
    private boolean sysReady;
    private MediaPlayer player;

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build();

    public static TtsSpeaker get(Context c) {
        if (inst == null) inst = new TtsSpeaker(c.getApplicationContext());
        return inst;
    }

    private TtsSpeaker(Context c) {
        this.ctx = c;
        try {
            sys = new TextToSpeech(c, status -> {
                if (status == TextToSpeech.SUCCESS) {
                    int r = sys.setLanguage(Locale.CHINA);
                    sysReady = r != TextToSpeech.LANG_MISSING_DATA
                            && r != TextToSpeech.LANG_NOT_SUPPORTED;
                }
            });
        } catch (Exception ignored) {
        }
    }

    public boolean isReady() {
        return sysReady || Config.llmReady(ctx);
    }

    public void speak(String text) {
        if (text == null || text.trim().isEmpty()) return;
        stop();
        if (useApi()) {
            speakViaApi(text.trim());
        } else {
            speakSystem(text.trim());
        }
    }

    private boolean useApi() {
        String base = Config.get(ctx, Config.K_LLM_BASE, Config.DEFAULT_LLM_BASE);
        String key = Config.get(ctx, Config.K_LLM_KEY, "");
        return base.contains("deepseek.com") && key.length() > 8;
    }

    private void speakViaApi(String text) {
        new Thread(() -> {
            try {
                String base = Config.get(ctx, Config.K_LLM_BASE, Config.DEFAULT_LLM_BASE);
                String key = Config.get(ctx, Config.K_LLM_KEY, "");
                String b = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
                String url = b.endsWith("/v1") ? b + "/tools/tts" : b + "/v1/tools/tts";

                JSONObject body = new JSONObject();
                body.put("text", text);
                body.put("format", "wav");

                Request req = new Request.Builder()
                        .url(url)
                        .addHeader("Authorization", "Bearer " + key)
                        .post(RequestBody.create(body.toString(),
                                MediaType.parse("application/json; charset=utf-8")))
                        .build();

                try (Response r = HTTP.newCall(req).execute()) {
                    if (!r.isSuccessful() || r.body() == null) {
                        speakSystem(text);
                        return;
                    }
                    String ct = r.header("Content-Type", "");
                    byte[] audio;
                    if (ct != null && ct.contains("json")) {
                        // 有些实现会把音频塞进 json 的 base64 字段
                        JSONObject o = new JSONObject(r.body().string());
                        String b64 = o.optString("audio", o.optString("data", ""));
                        if (b64.isEmpty()) {
                            speakSystem(text);
                            return;
                        }
                        audio = Base64.decode(b64, Base64.DEFAULT);
                    } else {
                        audio = r.body().bytes();
                    }
                    if (audio == null || audio.length < 1000) {
                        speakSystem(text);
                        return;
                    }
                    File f = new File(ctx.getCacheDir(), "tts_play.wav");
                    try (FileOutputStream fos = new FileOutputStream(f)) {
                        fos.write(audio);
                    }
                    playFile(f, text);
                }
            } catch (Exception e) {
                speakSystem(text);
            }
        }, "tts-api").start();
    }

    private void playFile(File f, String fallbackText) {
        ui.post(() -> {
            try {
                if (player != null) {
                    player.release();
                    player = null;
                }
                player = new MediaPlayer();
                player.setDataSource(f.getAbsolutePath());
                player.prepare();
                player.start();
            } catch (Exception e) {
                speakSystem(fallbackText);
            }
        });
    }

    private void speakSystem(String text) {
        if (!sysReady || sys == null) return;
        try {
            sys.speak(text, TextToSpeech.QUEUE_FLUSH, null, "xd" + System.currentTimeMillis());
        } catch (Exception ignored) {
        }
    }

    public void stop() {
        try {
            if (sys != null) sys.stop();
        } catch (Exception ignored) {
        }
        ui.post(() -> {
            try {
                if (player != null) {
                    player.stop();
                    player.release();
                    player = null;
                }
            } catch (Exception ignored) {
            }
        });
    }

    public void shutdown() {
        stop();
        try {
            if (sys != null) {
                sys.shutdown();
            }
        } catch (Exception ignored) {
        }
        sys = null;
        sysReady = false;
        inst = null;
    }
}
