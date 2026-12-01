package com.xiaodou.tv;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.concurrent.TimeUnit;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 连接测试：拿当前界面上填的参数真发一次请求，
 * 把 HTTP 码、耗时、服务端原话都摆出来，对错一眼可见。
 */
public class ApiProbe {

    public interface Cb {
        void onDone(String report, boolean allOk);
    }

    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static void run(Context ctx, String llmBase, String llmKey, String llmModel,
                           String asrBase, String asrKey, Cb cb) {
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            boolean ok = true;

            // ---- 1. 大模型 ----
            sb.append("【大模型 DeepSeek】\n");
            long t0 = System.currentTimeMillis();
            try {
                JSONObject body = new JSONObject();
                body.put("model", llmModel);
                JSONArray msgs = new JSONArray();
                msgs.put(new JSONObject().put("role", "user").put("content", "只回复两个字：通了"));
                body.put("messages", msgs);
                body.put("max_tokens", 16);
                body.put("stream", false);

                String url = trim(llmBase) + "/chat/completions";
                Request req = new Request.Builder().url(url)
                        .addHeader("Authorization", "Bearer " + trim(llmKey))
                        .addHeader("Content-Type", "application/json")
                        .post(RequestBody.create(body.toString(),
                                MediaType.parse("application/json; charset=utf-8")))
                        .build();
                try (Response r = HTTP.newCall(req).execute()) {
                    String s = r.body() == null ? "" : r.body().string();
                    long ms = System.currentTimeMillis() - t0;
                    sb.append("地址 ").append(url).append("\n");
                    sb.append("模型 ").append(llmModel).append("\n");
                    sb.append("状态 HTTP ").append(r.code()).append("  ").append(ms).append("ms\n");
                    if (r.isSuccessful()) {
                        String reply = "";
                        try {
                            JSONObject o = new JSONObject(s);
                            reply = o.getJSONArray("choices").getJSONObject(0)
                                    .getJSONObject("message").optString("content", "");
                        } catch (Exception ignore) {
                        }
                        sb.append("回复：").append(reply.isEmpty() ? s : reply).append("\n");
                        sb.append("结论：✅ 通了\n");
                    } else {
                        ok = false;
                        sb.append("服务端原话：").append(cut(s, 200)).append("\n");
                        sb.append("结论：❌ ").append(hint(r.code())).append("\n");
                    }
                }
            } catch (Exception e) {
                ok = false;
                sb.append("请求没发出去：").append(e.getClass().getSimpleName())
                        .append("（多为地址写错或电视无网）\n结论：❌ 失败\n");
            }

            // ---- 1b. 这把 Key 能用哪些模型 ----
            sb.append("\n【这把 Key 可用的模型】\n");
            try {
                Request req = new Request.Builder().url(trim(llmBase) + "/models")
                        .addHeader("Authorization", "Bearer " + trim(llmKey)).build();
                try (Response r = HTTP.newCall(req).execute()) {
                    String s = r.body() == null ? "" : r.body().string();
                    if (r.isSuccessful()) {
                        org.json.JSONArray arr = new JSONObject(s).optJSONArray("data");
                        StringBuilder names = new StringBuilder();
                        if (arr != null) {
                            for (int i = 0; i < arr.length() && i < 20; i++) {
                                String id = arr.optJSONObject(i).optString("id", "");
                                if (!id.isEmpty()) names.append(id).append(i == arr.length() - 1 ? "" : "、");
                            }
                        }
                        sb.append(names.length() == 0 ? "服务端没列出模型名" : names.toString()).append("\n");
                        sb.append("（你现在填的：").append(llmModel).append("）\n");
                    } else {
                        sb.append("HTTP ").append(r.code()).append("  查不到模型列表：")
                                .append(cut(s, 120)).append("\n");
                    }
                }
            } catch (Exception e) {
                sb.append("查模型列表失败：").append(e.getClass().getSimpleName()).append("\n");
            }

            // ---- 2. 语音识别 ----
            sb.append("\n【语音识别】\n");
            long t1 = System.currentTimeMillis();
            String aBase = trim(asrBase);
            String aKey = trim(asrKey).isEmpty() ? trim(llmKey) : trim(asrKey);
            boolean ds = aBase.contains("deepseek.com");
            String aUrl = ds ? aBase + "/v1/tools/asr" : aBase;
            sb.append("地址 ").append(aUrl).append("\n");
            try {
                // 不带音频：只为验证地址是否可达、Key 是否被认
                okhttp3.MultipartBody.Builder mb = new okhttp3.MultipartBody.Builder()
                        .setType(okhttp3.MultipartBody.FORM);
                mb.addFormDataPart("file", "probe.wav",
                        RequestBody.create(new byte[]{0}, MediaType.parse("audio/wav")));
                Request req = new Request.Builder().url(aUrl)
                        .addHeader("Authorization", "Bearer " + aKey)
                        .post(mb.build()).build();
                try (Response r = HTTP.newCall(req).execute()) {
                    String s = r.body() == null ? "" : r.body().string();
                    long ms = System.currentTimeMillis() - t1;
                    sb.append("状态 HTTP ").append(r.code()).append("  ").append(ms).append("ms\n");
                    if (r.code() == 401 || r.code() == 403) {
                        ok = false;
                        sb.append("结论：❌ Key 不对（地址是通的，钥匙没认）\n");
                    } else if (r.code() == 404) {
                        ok = false;
                        sb.append("结论：❌ 地址不存在（路径写错了）\n");
                    } else {
                        sb.append("结论：✅ 地址与 Key 都被接受（这次故意不带真音频，报格式/参数错是正常的）\n");
                    }
                }
            } catch (Exception e) {
                ok = false;
                sb.append("请求没发出去：").append(e.getClass().getSimpleName()).append("\n结论：❌ 失败\n");
            }

            // ---- 3. 与 App 完全一致的请求（带工具），专门复现"解析失败" ----
            sb.append("\n【正式对话（带工具，与 App 完全一致）】\n");
            try {
                JSONArray msgs2 = new JSONArray();
                msgs2.put(new JSONObject().put("role", "user").put("content", "现在几点？"));
                final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
                final String[] res = new String[2];   // 0=成功内容 1=错误
                LlmClient.chat(ctx, msgs2, ToolExecutor.toolSchema(), new LlmClient.Cb() {
                    public void onReply(String text, java.util.List<JSONObject> calls, JSONObject raw) {
                        res[0] = (text == null || text.isEmpty() ? "(工具调用)" : text)
                                + (calls != null && !calls.isEmpty() ? "  [工具×" + calls.size() + "]" : "");
                        latch.countDown();
                    }
                    public void onFail(String err) {
                        res[1] = err;
                        latch.countDown();
                    }
                });
                latch.await(45, TimeUnit.SECONDS);
                if (res[1] != null) {
                    ok = false;
                    sb.append("结论：❌ 正式对话失败\n").append(res[1]).append("\n");
                } else if (res[0] != null) {
                    sb.append("结论：✅ 正式对话正常，回复：").append(cut(res[0], 120)).append("\n");
                } else {
                    ok = false;
                    sb.append("结论：❌ 超时没返回\n");
                }
            } catch (Exception e) {
                ok = false;
                sb.append("结论：❌ ").append(e.getClass().getSimpleName()).append("\n");
            }

            final String rep = sb.toString();
            final boolean allOk = ok;
            MAIN.post(() -> cb.onDone(rep, allOk));
        }, "api-probe").start();
    }

    private static String hint(int code) {
        if (code == 401 || code == 403) return "Key 不对或已失效";
        if (code == 404) return "地址写错了";
        if (code == 400) return "模型名不对（多半是模型填错）";
        if (code == 402) return "账户余额不足";
        if (code == 429) return "请求太频繁";
        if (code >= 500) return "服务端故障，过会再试";
        return "失败";
    }

    private static String trim(String s) {
        if (s == null) return "";
        s = s.trim();
        while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String cut(String s, int n) {
        if (s == null) return "";
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }
}
