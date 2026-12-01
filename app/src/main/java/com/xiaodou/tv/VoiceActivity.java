package com.xiaodou.tv;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 对话主界面。流程：
 * 听 → 识别 → 大模型判断（要不要调工具）→ 执行 → 回答 → 继续听
 */
public class VoiceActivity extends Activity implements ToolExecutor.Ui {

    private static String sPending = null;

    public static void startWith(android.content.Context ctx, String pendingText) {
        sPending = pendingText;
        try {
            Intent i = new Intent(ctx, VoiceActivity.class)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(i);
        } catch (Exception ignored) {
        }
    }

    private TextView tvStatus, tvUser, tvAnswer, tvLog;
    private View dot;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final List<JSONObject> history = new ArrayList<>();
    private AudioCapture audio;

    private boolean listening = false;
    private boolean destroyed = false;

    private static final int MAX_TOOL_ROUNDS = 4;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_voice);

        tvStatus = findViewById(R.id.tvStatus);
        tvUser = findViewById(R.id.tvUser);
        tvAnswer = findViewById(R.id.tvAnswer);
        tvLog = findViewById(R.id.tvLog);
        dot = findViewById(R.id.dot);

        history.add(LlmClient.systemMsg(systemPrompt()));

        WakeService.pause();

        if (!Config.llmReady(this) || !Config.asrReady(this)) {
            tvStatus.setText("还没配好");
            tvAnswer.setText("先到大屏首页把语音识别和大模型的 API Key 填上，再来唤醒我。");
            ui.postDelayed(this::finish, 2600);
            return;
        }

        String pending = sPending;
        sPending = null;
        if (pending != null && pending.trim().length() >= 2) {
            tvUser.setText("「" + pending + "」");
            tvStatus.setText("正在处理…");
            ask(pending);
        } else {
            startListening();
        }
    }

    private String systemPrompt() {
        return "你是装在小米电视上的语音助手，名字叫小豆。"
                + "用户通过语音和你交互，所以回答必须口语化、简短，一般不超过 40 个字，不要用 markdown、不要列点。"
                + "当用户的要求需要在电视上实际执行动作时（打开应用、调音量、按遥控器、打开网页、调用接口、把文字输入到输入框），必须调用工具去做，做完用一句话告诉用户结果。"
                + "如果只是聊天或问知识，直接回答。"
                + "不确定应用叫什么名字时，先调用 list_apps 看一眼再打开。"
                + "用户说\"帮我调一下XX接口\"这类需求时，用 web_request 去请求。";
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        WakeService.pause();
        if (!listening) startListening();
    }

    // ---------------- 听 ----------------
    private void startListening() {
        if (destroyed) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 11);
            return;
        }
        tvStatus.setText("正在听…");
        tvAnswer.setText("");
        tvLog.setText("");
        dot.setAlpha(1f);

        audio = new AudioCapture();
        listening = true;
        audio.recordOnce(9000, new AudioCapture.Listener() {
            @Override
            public void onFrame(double rms, int level) {
                ui.post(() -> dot.setAlpha(0.35f + Math.min(0.65f, level / 60f)));
            }

            @Override
            public void onDone(byte[] pcm, boolean hasSpeech) {
                listening = false;
                ui.post(() -> dot.setAlpha(1f));
                if (!hasSpeech || pcm.length < AudioCapture.SAMPLE_RATE / 3) {
                    if (!destroyed) {
                        tvStatus.setText("没听到，再来一次");
                        ui.postDelayed(VoiceActivity.this::startListening, 900);
                    }
                    return;
                }
                ui.post(() -> tvStatus.setText("识别中…"));
                AsrClient.recognize(VoiceActivity.this, pcm, new AsrClient.Cb() {
                    @Override
                    public void onText(String text) {
                        if (text == null || text.trim().isEmpty()) {
                            ui.post(() -> {
                                tvStatus.setText("没听清");
                                ui.postDelayed(VoiceActivity.this::startListening, 700);
                            });
                            return;
                        }
                        String clean = stripWake(text);
                        ui.post(() -> {
                            tvUser.setText("「" + clean + "」");
                            tvStatus.setText("想想…");
                            ask(clean);
                        });
                    }

                    @Override
                    public void onFail(String err) {
                        ui.post(() -> {
                            tvStatus.setText("识别失败");
                            tvAnswer.setText(err);
                            ui.postDelayed(VoiceActivity.this::startListening, 2500);
                        });
                    }
                });
            }

            @Override
            public void onError(String msg) {
                listening = false;
                ui.post(() -> {
                    tvStatus.setText("麦克风不可用");
                    tvAnswer.setText(msg + "\n\n如果是电视没有内置麦克风，就需要靠遥控器语音键触发。");
                });
            }
        });
    }

    /** 用户可能顺口又带了唤醒词，去掉它 */
    private String stripWake(String text) {
        String t = text.trim();
        for (String w : Config.get(this, Config.K_WAKE_WORDS, Config.DEFAULT_WAKE).split("[,，]")) {
            w = w.trim();
            if (w.isEmpty()) continue;
            if (t.startsWith(w)) t = t.substring(w.length());
        }
        return t.replaceFirst("^[，,。.!！?？、]+", "").trim();
    }

    // ---------------- 想 + 做 ----------------
    private void ask(String text) {
        history.add(LlmClient.userMsg(text));
        callLlm(0);
    }

    private void callLlm(int depth) {
        if (destroyed) return;
        JSONArray msgs = new JSONArray(history);
        LlmClient.chat(this, msgs, ToolExecutor.toolSchema(), new LlmClient.Cb() {
            @Override
            public void onReply(String text, List<JSONObject> calls, JSONObject raw) {
                if (calls != null && !calls.isEmpty()) {
                    history.add(raw);
                    exec.execute(() -> {
                        for (JSONObject call : calls) {
                            String id = call.optString("id", "");
                            JSONObject fn = call.optJSONObject("function");
                            if (fn == null) continue;
                            String name = fn.optString("name");
                            JSONObject args;
                            try {
                                args = new JSONObject(fn.optString("arguments", "{}"));
                            } catch (Exception e) {
                                args = new JSONObject();
                            }
                            String result = ToolExecutor.execute(VoiceActivity.this, name, args,
                                    VoiceActivity.this);
                            try {
                                history.add(new JSONObject()
                                        .put("role", "tool")
                                        .put("tool_call_id", id)
                                        .put("content", result));
                            } catch (Exception ignored) {
                            }
                            final String log = "→ " + name + "：" + brief(result);
                            ui.post(() -> tvLog.setText(tvLog.getText() + "\n" + log));
                        }
                        ui.post(() -> {
                            if (depth < MAX_TOOL_ROUNDS) callLlm(depth + 1);
                            else finishReply("做完了");
                        });
                    });
                } else {
                    finishReply(text == null || text.isEmpty() ? "好了" : text);
                }
            }

            @Override
            public void onFail(String err) {
                ui.post(() -> {
                    tvStatus.setText("出错了");
                    tvAnswer.setText(err);
                    ui.postDelayed(VoiceActivity.this::startListening, 3000);
                });
            }
        });
    }

    private void finishReply(String text) {
        if (destroyed) return;
        tvStatus.setText("小豆");
        tvAnswer.setText(text);
        if (Config.getBool(this, Config.K_TTS, true)) {
            TtsSpeaker.get(this).speak(text);
        }
        ui.postDelayed(() -> {
            if (!destroyed) startListening();
        }, 1600);
    }

    private String brief(String s) {
        if (s == null) return "";
        s = s.replace("\n", " ");
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    // ---------------- 系统交互 ----------------
    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == 11) {
            if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) startListening();
            else {
                tvStatus.setText("没有麦克风权限");
                tvAnswer.setText("去 设置 → 应用 → 小豆助手 → 权限，把麦克风打开。");
            }
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override
    public void showCard(String title, String content) {
        ui.post(() -> {
            if (title != null && !title.isEmpty()) tvStatus.setText(title);
            if (content != null) tvAnswer.setText(content);
        });
    }

    @Override
    public void toast(String msg) {
        ui.post(() -> tvLog.setText(tvLog.getText() + "\n" + msg));
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        listening = false;
        if (audio != null) {
            audio.stop();
            audio.release();
        }
        TtsSpeaker.get(this).stop();
        exec.shutdownNow();
        WakeService.resume();
        super.onDestroy();
    }
}
