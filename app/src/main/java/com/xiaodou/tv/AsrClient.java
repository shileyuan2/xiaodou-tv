package com.xiaodou.tv;

import android.content.Context;

import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 语音识别：走 OpenAI 兼容的 /audio/transcriptions 接口。
 * 只要接口兼容，就能用（火山方舟、各类中转、自建 whisper 服务均可）。
 */
public class AsrClient {

    private static OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(35, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build();

    public interface Cb {
        void onText(String text);

        void onFail(String err);
    }

    public static void recognize(Context ctx, byte[] pcm, Cb cb) {
        String base = Config.get(ctx, Config.K_ASR_BASE, Config.DEFAULT_ASR_BASE);
        String key = Config.asrKey(ctx);
        String model = Config.get(ctx, Config.K_ASR_MODEL, Config.DEFAULT_ASR_MODEL);

        if (key.length() < 8) {
            cb.onFail("还没填 API Key，去设置里填一下");
            return;
        }

        byte[] wav = WavUtil.wrapPcm16(pcm, AudioCapture.SAMPLE_RATE, 1);

        // DeepSeek 用的是自己的语音接口，不是 OpenAI 那套：POST /v1/tools/asr，不带 model
        boolean deepseek = base.contains("deepseek.com");
        String url;
        if (deepseek) {
            String b = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
            url = b.endsWith("/v1") ? b + "/tools/asr" : b + "/v1/tools/asr";
        } else {
            url = Config.joinUrl(base, "/audio/transcriptions");
        }

        RequestBody fileBody = RequestBody.create(wav, MediaType.parse("audio/wav"));
        MultipartBody.Builder mb = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", "speech.wav", fileBody);
        if (!deepseek) {
            mb.addFormDataPart("model", model);
        }
        MultipartBody body = mb.build();

        Request req = new Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer " + key)
                .post(body)
                .build();

        client.newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                cb.onFail("识别请求失败: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response resp) throws IOException {
                try (Response r = resp) {
                    String s = r.body() != null ? r.body().string() : "";
                    if (!r.isSuccessful()) {
                        cb.onFail("识别接口 " + r.code() + ": " + trim(s));
                        return;
                    }
                    String text = "";
                    try {
                        JSONObject o = new JSONObject(s);
                        if (o.has("text")) text = o.optString("text", "");
                        else if (o.optJSONArray("choices") != null) {
                            text = o.getJSONArray("choices").getJSONObject(0)
                                    .optJSONObject("message") != null
                                    ? o.getJSONArray("choices").getJSONObject(0)
                                    .getJSONObject("message").optString("content", "")
                                    : "";
                        }
                    } catch (Exception e) {
                        cb.onFail("识别结果解析失败: " + trim(s));
                        return;
                    }
                    cb.onText(text == null ? "" : text.trim());
                }
            }
        });
    }

    private static String trim(String s) {
        if (s == null) return "";
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
