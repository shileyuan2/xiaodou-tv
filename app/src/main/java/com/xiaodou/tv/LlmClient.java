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
        chat(ctx, messages, tools, 0, cb);
    }

    private static void chat(Context ctx, JSONArray messages, JSONArray tools,
                             int flags, Cb cb) {
        boolean noThinking = (flags & 1) != 0;
        boolean noTools = (flags & 2) != 0;
        final JSONArray fMessages = sanitize(messages);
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
            body.put("messages", fMessages);
            body.put("temperature", 0.3);
            body.put("max_tokens", 500);
            if (!noTools && tools != null && tools.length() > 0) {
                body.put("tools", tools);
                body.put("tool_choice", "auto");
            }
            // DeepSeek 官方默认开思考模式，电视上等不起，直接关掉
            if (!noThinking && url.contains("deepseek.com")) {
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
                        if (r.code() == 400 && !noTools && s != null && s.contains("tool_calls")) {
                            // 历史里工具链断了：丢掉工具再问一次，先让人听到回答
                            chat(ctx, fMessages, tools, flags | 2, cb);
                            return;
                        }
                        if (r.code() == 400 && !noThinking && url.contains("deepseek.com")) {
                            // 有些账号不接受 thinking 参数，去掉再试一次
                            chat(ctx, fMessages, tools, flags | 1, cb);
                            return;
                        }
                        cb.onFail("大模型接口 " + r.code() + "\n地址 " + url
                                + "\n原文 " + shortStr(s));
                        return;
                    }
                    String ct = r.header("Content-Type", "");
                    String json = unwrap(s);
                    try {
                        JSONObject o = new JSONObject(json);
                        // 先看服务端是不是直接给了错误对象
                        if (o.has("error") && !o.has("choices")) {
                            cb.onFail("接口返回错误：" + shortStr(o.opt("error").toString()));
                            return;
                        }
                        String content = null;
                        List<JSONObject> calls = new ArrayList<>();
                        if (o.has("choices")) {
                            JSONObject c0 = o.getJSONArray("choices").getJSONObject(0);
                            JSONObject msg = c0.optJSONObject("message");
                            if (msg != null) {
                                content = msg.optString("content", "");
                                JSONArray tc = msg.optJSONArray("tool_calls");
                                if (tc != null) for (int i = 0; i < tc.length(); i++) calls.add(tc.getJSONObject(i));
                                if (content == null || content.isEmpty()) {
                                    String rc = msg.optString("reasoning_content", "");
                                    if (!rc.isEmpty()) content = rc;
                                }
                            } else {
                                content = c0.optString("text", "");
                            }
                        } else if (o.has("output")) {
                            // Responses 风格
                            try {
                                content = o.getJSONArray("output").getJSONObject(0)
                                        .getJSONArray("content").getJSONObject(0).optString("text", "");
                            } catch (Exception ignore) {
                            }
                        }
                        if ((content == null || content.trim().isEmpty()) && calls.isEmpty()) {
                            cb.onFail("接口有回应但没内容\n地址：" + url + "\nHTTP " + r.code()
                                    + "\n原文：" + shortStr(json));
                            return;
                        }
                        if (content != null && content.trim().equals("null")) content = "";
                        cb.onReply(content == null ? "" : content.trim(), calls,
                                o.has("choices") ? o.getJSONArray("choices").getJSONObject(0)
                                        .optJSONObject("message") : new JSONObject());
                    } catch (Exception e) {
                        String rescued = rescue(s);
                        if (rescued != null && !rescued.trim().isEmpty()) {
                            cb.onReply(rescued.trim(), new ArrayList<>(), new JSONObject());
                            return;
                        }
                        cb.onFail("大模型结果解析失败\n地址：" + url + "\nHTTP " + r.code()
                                + "\n类型：" + ct + "\n原文：" + shortStr(s));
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

    /** 有些服务端会用 SSE 或加前缀返回，这里把真正的 JSON 抠出来 */
    private static String unwrap(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.startsWith("{")) return t;
        int idx = t.lastIndexOf("data:");
        if (idx >= 0) {
            String tail = t.substring(idx + 5).trim();
            if (tail.startsWith("{")) return tail;
        }
        int a = t.indexOf('{');
        int b = t.lastIndexOf('}');
        if (a >= 0 && b > a) return t.substring(a, b + 1);
        return t;
    }

    /**
     * 断链修复：assistant 说"我要调用工具"，后面必须紧跟每个 id 的 tool 回执；
     * 缺一条整段就丢，否则接口直接 400。
     */
    private static JSONArray sanitize(JSONArray in) {
        JSONArray out = new JSONArray();
        if (in == null) return out;
        int i = 0;
        while (i < in.length()) {
            JSONObject m = in.optJSONObject(i);
            if (m == null) { i++; continue; }
            String role = m.optString("role", "");
            JSONArray tc = m.optJSONArray("tool_calls");
            if ("assistant".equals(role) && tc != null && tc.length() > 0) {
                java.util.Set<String> need = new java.util.HashSet<>();
                for (int k = 0; k < tc.length(); k++) {
                    JSONObject c = tc.optJSONObject(k);
                    if (c != null) need.add(c.optString("id", ""));
                }
                java.util.Set<String> got = new java.util.HashSet<>();
                int j = i + 1;
                while (j < in.length()) {
                    JSONObject t = in.optJSONObject(j);
                    if (t == null || !"tool".equals(t.optString("role"))) break;
                    got.add(t.optString("tool_call_id", ""));
                    j++;
                }
                if (got.containsAll(need)) {
                    for (int k = i; k < j; k++) out.put(in.optJSONObject(k));
                }
                i = j;
                continue;
            }
            if ("tool".equals(role)) { i++; continue; }   // 游离回执，丢掉
            out.put(m);
            i++;
        }
        return out;
    }

    /** 半截 JSON 也能把正文抠出来，别让用户白等我一次 */
    private static String rescue(String s) {
        if (s == null) return null;
        // 1) 从最后一个 '}' 往回逐段截断重试
        int end = s.lastIndexOf('}');
        int guard = 0;
        while (end > 0 && guard++ < 800) {
            String cut = s.substring(0, end + 1);
            try {
                JSONObject o = new JSONObject(cut);
                JSONObject first = o.optJSONArray("choices") == null ? null
                        : o.getJSONArray("choices").optJSONObject(0);
                if (first != null) {
                    JSONObject msg = first.optJSONObject("message");
                    if (msg != null) {
                        String c = msg.optString("content", "");
                        if (c != null && !c.trim().isEmpty() && !"null".equals(c)) return c;
                    }
                }
            } catch (Exception ignore) {
            }
            end = s.lastIndexOf('}', end - 1);
        }
        // 2) 正则硬抠 "content":"…"（哪怕结尾被截断）
        int i = s.indexOf("\"content\":\"");
        if (i < 0) return null;
        StringBuilder sb = new StringBuilder();
        for (int j = i + 11; j < s.length(); j++) {
            char c = s.charAt(j);
            if (c == '\\') {
                if (j + 1 >= s.length()) break;
                char n = s.charAt(++j);
                if (n == 'n') sb.append('\n');
                else if (n == 't') sb.append('\t');
                else if (n == 'r') sb.append('\r');
                else if (n == 'u') {
                    if (j + 4 < s.length()) {
                        try {
                            sb.append((char) Integer.parseInt(s.substring(j + 1, j + 5), 16));
                            j += 4;
                        } catch (Exception ignore) {
                        }
                    }
                } else sb.append(n);
            } else if (c == '"') {
                break;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String shortStr(String s) {
        if (s == null) return "";
        return s.length() > 400 ? s.substring(0, 400) : s;
    }
}
