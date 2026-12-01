package com.xiaodou.tv;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 大模型对话 + Function Calling。
 * 走 OpenAI 兼容的 /chat/completions，任何兼容网关都能用（豆包方舟、DeepSeek、中转）。
 */
public class LlmClient {

    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build();

    public interface Cb {
        void onReply(String text, List<JSONObject> toolCalls, JSONObject rawAssistantMsg);

        void onFail(String err);
    }

    public static void chat(Context ctx, JSONArray messages, JSONArray tools, Cb cb) {
        String base = Config.get(ctx, Config.K_LLM_BASE, Config.DEFAULT_LLM_BASE);
        String key = Config.get(ctx, Config.K_LLM_KEY, "");
        String model = Config.get(ctx, Config.K_LLM_MODEL, Config.DEFAULT_LLM_MODEL);

        if (key.length() < 8) {
            cb.onFail("还没填大模型 API Key，去设置里填一下");
            return;
        }

        String url = Config.joinUrl(base, "/chat/completions");
        JSONObject body = new JSONObject();
        try {
            body.put("model", model);
            body.put("messages", messages);
            body.put("temperature", 0.3);
            body.put("max_tokens", 800);
            if (tools != null && tools.length() > 0) {
                body.put("tools", tools);
                body.put("tool_choice", "auto");
            }
            // DeepSeek 官方默认开思考模式，电视上等不起，直接关掉
            if (url.contains("deepseek.com")) {
                body.put("thinking", new JSONObject().put("type", "disabled"));
            }
        } catch (Exception ignored) {
        }

        Request req = new Request.Builder()
                .url(url)
                .addHeader("Authorization", "Bearer " + key)
                .post(RequestBody.create(body.toString(), JSON))
                .build();

        client.newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                cb.onFail("大模型请求失败: " + e.getMessage());
            }

            @Override
            public void onResponse(Call call, Response resp) throws IOException {
                try (Response r = resp) {
                    String s = r.body() != null ? r.body().string() : "";
                    if (!r.isSuccessful()) {
                        cb.onFail("大模型接口 " + r.code() + ": " + shortStr(s));
                        return;
                    }
                    try {
                        JSONObject o = new JSONObject(s);
                        JSONObject msg = o.getJSONArray("choices")
                                .getJSONObject(0).getJSONObject("message");
                        String content = msg.optString("content", "");
                        List<JSONObject> calls = new ArrayList<>();
                        JSONArray tc = msg.optJSONArray("tool_calls");
                        if (tc != null) {
                            for (int i = 0; i < tc.length(); i++) {
                                calls.add(tc.getJSONObject(i));
                            }
                        }
                        if (content != null && content.trim().equals("null")) content = "";
                        cb.onReply(content == null ? "" : content.trim(), calls, msg);
                    } catch (Exception e) {
                        cb.onFail("大模型结果解析失败: " + shortStr(s));
                    }
                }
            }
        });
    }

    public static JSONObject systemMsg(String text) {
        try {
            return new JSONObject().put("role", "system").put("content", text);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    public static JSONObject userMsg(String text) {
        try {
            return new JSONObject().put("role", "user").put("content", text);
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    private static String shortStr(String s) {
        if (s == null) return "";
        return s.length() > 400 ? s.substring(0, 400) : s;
    }
}
