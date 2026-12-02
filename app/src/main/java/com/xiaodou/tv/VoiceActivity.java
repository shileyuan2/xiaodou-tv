package com.xiaodou.tv;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.speech.RecognizerIntent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 小焦同学 —— 唯一的界面。
 *
 * 打开就等着你按遥控器确认键说话，说完自动断句、识别、问大模型、必要的话动手做事，然后念出来。
 * 不抢麦、不监听、不后台常驻：只在你按下的这几秒里录音。
 */
public class VoiceActivity extends Activity implements ToolExecutor.Ui {

    private static final int IDLE = 0, LISTENING = 1, WORKING = 2;

    private TextView tvStatus, tvUser, tvAnswer, tvLog;
    private EditText etInput;
    private android.widget.ScrollView svAnswer;
    private final android.os.Handler autoSend = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable autoSendTask;
    private boolean suppressAuto = false;
    private View dot;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService exec = Executors.newSingleThreadExecutor();
    private final List<JSONObject> history = new ArrayList<>();
    private AudioCapture audio;

    private int state = IDLE;
    private boolean destroyed = false;

    private static final int MAX_TOOL_ROUNDS = 4;
    private static final int REQ_SPEECH = 101;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        setContentView(R.layout.activity_voice);

        tvStatus = findViewById(R.id.tvStatus);
        tvUser = findViewById(R.id.tvUser);
        tvAnswer = findViewById(R.id.tvAnswer);
        tvLog = findViewById(R.id.tvLog);
        svAnswer = (android.widget.ScrollView) findViewById(R.id.svAnswer);
        etInput = findViewById(R.id.etInput);
        findViewById(R.id.btnSend).setOnClickListener(v -> send());
        findViewById(R.id.btnVoice).setOnClickListener(v -> startSpeech());
        applyImePolicy();
        etInput.setOnLongClickListener(v -> {
            etInput.setShowSoftInputOnFocus(true);
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(etInput, android.view.inputmethod.InputMethodManager.SHOW_FORCED);
            return true;
        });
        // 键盘必须留着：这台电视的语音键只有键盘在场时才走输入法
        etInput.addTextChangedListener(new android.text.TextWatcher() {
            public void afterTextChanged(android.text.Editable e) {
                if (suppressAuto) return;
                if (autoSendTask != null) autoSend.removeCallbacks(autoSendTask);
                final String now = e.toString().trim();
                if (now.isEmpty()) return;
                autoSendTask = () -> send();
                autoSend.postDelayed(autoSendTask, 1200);
            }
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
        });
        etInput.setOnKeyListener((v, key, ev) -> {
            if (ev.getAction() == KeyEvent.ACTION_DOWN) {
                if (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER
                        || key == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                    send();
                    return true;
                }
            }
            return false;
        });
        dot = findViewById(R.id.dot);

        routerSink = text -> {
            if (destroyed || isFinishing()) return;
            suppressAuto = true;
            etInput.setText(text);
            suppressAuto = false;
            tvStatus.setText("收到语音，正在问…");
            if (autoSendTask != null) autoSend.removeCallbacks(autoSendTask);
            autoSendTask = () -> send();
            autoSend.postDelayed(autoSendTask, 400);
        };
        VoiceRouter.setSink(routerSink);

        history.add(LlmClient.systemMsg(systemPrompt()));
        try {
            List<JSONObject> old = HistoryStore.load(this);
            if (!old.isEmpty()) {
                history.addAll(old);
                App.log(this, "已恢复历史对话 " + old.size() + " 条");
            }
        } catch (Throwable t) {
            App.log(this, "恢复历史失败: " + t);
        }

        if (!Config.llmReady(this) || !Config.asrReady(this)) {
            state = IDLE;
            tvStatus.setText("还没填 Key");
            tvAnswer.setText("先按遥控器的「菜单键」进设置，把 DeepSeek 的 Key 填上。\n填好回来，按确认键就能说话。");
            return;
        }
        armIme();
        int rounds = 0;
        for (JSONObject m : history) {
            if ("user".equals(m.optString("role"))) rounds++;
        }
        idle(rounds > 0
                ? "（还记得之前聊的 " + rounds + " 轮）\n直接按遥控器语音键说话 · 不用先按确认"
                : "直接按遥控器语音键说话 · 不用先按确认");
    }

    private String systemPrompt() {
        return "你是装在小米电视上的语音助手，名字叫小焦。"
                + "用户通过语音和你交互，回答必须口语化、简短，一般不超过 40 个字，不要用 markdown、不要列点。"
                + "当用户的要求需要在电视上实际执行动作时（打开应用、调音量、按遥控器、打开网页、调用接口、把文字输入到输入框），必须调用工具去做，做完用一句话告诉用户结果。"
                + "如果只是聊天或问知识，直接回答。"
                + "不确定应用叫什么名字时，先调用 list_apps 看一眼再打开。"
                + "用户说\"帮我调一下XX接口\"这类需求时，用 web_request 去请求。";
    }

    /** 当前默认输入法是谁——决定语音键被谁接走 */
    private String currentImeName() {
        try {
            String id = android.provider.Settings.Secure.getString(
                    getContentResolver(), android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            if (id == null) return "没有输入法";
            if (id.startsWith(getPackageName())) return "小焦输入法 ✓";
            return "系统输入法";
        } catch (Throwable t) {
            return "输入法未知";
        }
    }

    private void idle(String hint) {
        state = IDLE;
        tvStatus.setText(currentQuote());
        if (hint != null) tvAnswer.setText(hint);
        dot.setAlpha(0.45f);
        ui.postDelayed(this::armIme, 200);
    }

    /**
     * 键盘策略
     * auto（默认）：输入类型设成"不收键盘"，键盘不会被唤起，但输入连接仍在，语音键的字照样能进来
     * block：连输入法都关掉（会让小爱抢语音，一般别用）
     * always：允许键盘
     */
    /** 让输入法待命：语音键这时会走输入法，而不是被小爱接走 */
    private void armIme() {
        if (etInput == null) return;
        etInput.setFocusable(true);
        etInput.setFocusableInTouchMode(true);
        etInput.requestFocus();
        if (android.os.Build.VERSION.SDK_INT >= 21) etInput.setShowSoftInputOnFocus(true);
        etInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        etInput.postDelayed(() -> {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(etInput, android.view.inputmethod.InputMethodManager.SHOW_FORCED);
            }
        }, 300);
    }

    /**
     * 静默重新武装：让输入连接一直挂在我们身上（语音键才会走输入法），
     * 但不把键盘显示出来。
     */
    private void armImeQuiet() {
        if (etInput == null || !Config.getBool(this, Config.K_AUTO_ARM, true)) return;
        etInput.setFocusable(true);
        etInput.setFocusableInTouchMode(true);
        if (!etInput.hasFocus()) etInput.requestFocus();
        if (android.os.Build.VERSION.SDK_INT >= 21) etInput.setShowSoftInputOnFocus(true);
        etInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(etInput, android.view.inputmethod.InputMethodManager.SHOW_FORCED);
            }
        } catch (Exception ignore) {
        }
    }

    /** 每隔一会儿静默重挂一次，保证随时按语音键都能进字 */
    private final Runnable keepArmed = new Runnable() {
        @Override
        public void run() {
            if (destroyed) return;
            keepKeyboard();
            ui.postDelayed(this, 1200);
        }
    };

    /** 硬保证：焦点在输入框、键盘在场。语音键只在键盘在场时才有人接 */
    private void keepKeyboard() {
        if (etInput == null || !hasWindowFocus()) return;
        if (!etInput.hasFocus()) {
            etInput.requestFocus();
        }
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.showSoftInput(etInput, android.view.inputmethod.InputMethodManager.SHOW_FORCED);
            }
        } catch (Throwable ignore) {
        }
    }

    private void applyImePolicy() {
        if (etInput == null) return;
        if (android.os.Build.VERSION.SDK_INT >= 21) etInput.setShowSoftInputOnFocus(true);
        etInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
    }

    /** 把输入框里的文字交给 DeepSeek */
    private void send() {
        if (etInput == null) return;
        String t = etInput.getText().toString().trim();
        if (t.isEmpty()) {
            idle("输入框是空的：按「🎤 语音输入」说话，或直接打字");
            return;
        }
        if (autoSendTask != null) autoSend.removeCallbacks(autoSendTask);
        etInput.postDelayed(() -> {
            try {
                etInput.selectAll();   // 全选：下一句语音提交时会整体替换，既不清空也不打断输入法
            } catch (Throwable ignore) {
            }
        }, 200);
        tvStatus.setText("正在问 DeepSeek…");
        if (!Config.llmReady(this)) {
            tvStatus.setText("没有 Key");
            tvAnswer.setText("还没填 DeepSeek 的 Key。\n按菜单键 → 接口设置 → 把 Key 填上再来。");
            TtsSpeaker.get(this).speak("还没有填 Key，按菜单键去设置里填一下。");
            state = IDLE;
            return;
        }
        state = WORKING;
        ask(t);
    }

    // ---------------- 听 ----------------
    /** 优先用系统语音识别：电视的遥控器麦克风归系统管，让它认完把文字交给我们 */
    private void startSpeech() {
        if (destroyed) return;
        if (Config.getBool(this, Config.K_FORCE_RECORD, false)) {
            startListening();
            return;
        }
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN");
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "直接说话，不用再按语音键");
        i.putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1);
        try {
            state = WORKING;
            tvStatus.setText("直接对着遥控器说话 · 别再按语音键");
            tvAnswer.setText("");
            tvUser.setText("");
            tvLog.setText("");
            startActivityForResult(i, REQ_SPEECH);
        } catch (ActivityNotFoundException e) {
            tvStatus.setText("这台电视没有系统语音识别，改用应用内录音");
            state = IDLE;
            ui.postDelayed(this::startListening, 600);
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SPEECH) return;
        String text = null;
        if (res == RESULT_OK && data != null) {
            ArrayList<String> list = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
            if (list != null && !list.isEmpty()) text = list.get(0);
        }
        if (text == null || text.trim().isEmpty()) {
            state = IDLE;
            tvStatus.setText("这次没接到文字");
            tvAnswer.setText("没拿到识别结果。\n\n再来一次，注意顺序：\n按确认键 → 屏幕弹出语音界面 → 直接对着遥控器说话 → 说完停一下\n中间不要再按语音键，那会让小爱把话接走。");
            return;
        }
        final String clean = text.trim();
        state = IDLE;
        applyImePolicy();
        try {
            android.view.inputmethod.InputMethodManager imm2 =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm2 != null) imm2.hideSoftInputFromWindow(etInput.getWindowToken(), 0);
        } catch (Exception ignore) {
        }
        tvStatus.setText("已转成文字");
        if (tvUser != null) tvUser.setText("");
        if (etInput != null) etInput.setText(clean);
    }

    private void startListening() {
        if (destroyed) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 11);
            return;
        }
        if (state != IDLE) return;

        state = LISTENING;
        tvStatus.setText("正在听…（说完停一下，或再按一次确认键）");
        tvUser.setText("");
        tvAnswer.setText("");
        tvLog.setText("");
        dot.setAlpha(1f);

        audio = new AudioCapture();
        audio.recordOnce(12000, new AudioCapture.Listener() {
            @Override
            public void onFrame(double rms, int level) {
                ui.post(() -> dot.setAlpha(0.35f + Math.min(0.65f, level / 60f)));
            }

            @Override
            public void onDone(byte[] pcm, boolean hasSpeech) {
                ui.post(() -> dot.setAlpha(0.45f));
                if (!hasSpeech || pcm.length < AudioCapture.SAMPLE_RATE / 3) {
                    if (!destroyed) idle("没听到声音，再按一次试试");
                    return;
                }
                state = WORKING;
                tvStatus.setText("识别中…");
                AsrClient.recognize(VoiceActivity.this, pcm, new AsrClient.Cb() {
                    @Override
                    public void onText(String text) {
                        if (text == null || text.trim().isEmpty()) {
                            ui.post(() -> idle("没听清，再说一次"));
                            return;
                        }
                        String clean = text.trim();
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
                            state = IDLE;
                        });
                    }
                });
            }

            @Override
            public void onError(String msg) {
                ui.post(() -> {
                    state = IDLE;
                    tvStatus.setText("麦克风不可用");
                    tvAnswer.setText(msg + "\n\n这台电视没有内置麦克风，应用内录音拿不到声音是正常的。\n按确认键走系统识别，用遥控器说话就行。");
                });
            }
        });
    }

    private void stopListening() {
        if (audio != null) audio.stop();
    }

    // ---------------- 想 + 做 ----------------
    private void ask(String text) {
        history.add(LlmClient.userMsg(text));
        HistoryStore.save(this, history);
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
                            String result;
                            try {
                                result = ToolExecutor.execute(VoiceActivity.this, name, args,
                                        VoiceActivity.this);
                            } catch (Throwable t) {
                                result = "工具执行失败: " + t.getClass().getSimpleName();
                            }
                            if (result == null) result = "";
                            if (id == null || id.isEmpty()) continue;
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
                    tvAnswer.setText(err + "\n\n按确认键可以重新说一次。");
                    TtsSpeaker.get(VoiceActivity.this).speak("出错了。");
                    state = IDLE;
                });
            }
        });
    }

    private void finishReply(String text) {
        if (destroyed) return;
        try {
            history.add(new JSONObject().put("role", "assistant").put("content", text));
            HistoryStore.save(this, history);
        } catch (Throwable ignore) {
        }
        state = IDLE;
        curQuote = Quotes.random(this, curQuote);
        tvStatus.setText(curQuote);
        tvAnswer.setText(text);
        if (svAnswer != null) svAnswer.post(() -> svAnswer.fullScroll(android.view.View.FOCUS_DOWN));
        dot.setAlpha(0.45f);
        if (tvStatus != null) tvStatus.setText(currentQuote());
        if (Config.getBool(this, Config.K_TTS, true)) {
            TtsSpeaker.get(this).speak(text);
        }
    }

    private String brief(String s) {
        if (s == null) return "";
        s = s.replace("\n", " ");
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    @Override
    protected void onResume() {
        super.onResume();
        ui.removeCallbacks(keepArmed);
        ui.postDelayed(keepArmed, 300);
        if (!greeted && Config.llmReady(this)) {
            greeted = true;
            ui.postDelayed(this::greet, 900);
        }
    }

    /** 一打开就先自己开口，喊一声招呼 */
    private void greet() {
        if (destroyed || isFinishing()) return;
        if (tvUser != null) tvUser.setText("");
        // 问候语是打进安装包里的本地音频：不联网、不花钱、开口即响
        try {
            greeter = android.media.MediaPlayer.create(this, R.raw.greeting);
            if (greeter != null) {
                greeter.setOnCompletionListener(mp -> {
                    try { mp.release(); } catch (Throwable ignored) {}
                    if (greeter == mp) greeter = null;
                });
                greeter.start();
                return;
            }
        } catch (Throwable t) {
            App.log(this, "问候语音频播放失败: " + t);
        }
        TtsSpeaker.get(this).speak("嘿，你好，我是小焦同学");
    }

    private void stopGreeting() {
        if (greeter != null) {
            try { greeter.stop(); greeter.release(); } catch (Throwable ignored) {}
            greeter = null;
        }
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(keepArmed);
        stopGreeting();
        HistoryStore.save(this, history);
        super.onPause();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) armIme();
    }

    private VoiceRouter.Sink routerSink;
    private boolean greeted;
    private android.media.MediaPlayer greeter;
    private String curQuote;

    private String currentQuote() {
        if (curQuote == null || curQuote.isEmpty()) curQuote = Quotes.next(this);
        return curQuote;
    }

    // ---------------- 遥控器 ----------------
    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_SPACE:
                if (etInput != null && etInput.getText().toString().trim().length() > 0) send();
                else if (state == IDLE) startSpeech();
                else if (state == LISTENING) stopListening();
                return true;
            case KeyEvent.KEYCODE_VOICE_ASSIST:
            case KeyEvent.KEYCODE_ASSIST:
            case KeyEvent.KEYCODE_SEARCH:
                if (state == IDLE) startSpeech();
                return true;
            case KeyEvent.KEYCODE_MENU:
            case KeyEvent.KEYCODE_SETTINGS:
                Intent mi = new Intent(this, MainActivity.class);
                mi.putExtra("from_menu", true);
                startActivity(mi);
                return true;
            case KeyEvent.KEYCODE_BACK:
            case KeyEvent.KEYCODE_ESCAPE:
                finish();
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        super.onRequestPermissionsResult(code, p, r);
        if (code == 11) {
            if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) startListening();
            else {
                tvStatus.setText("没有麦克风权限");
                tvAnswer.setText("去 设置 → 应用 → 小焦同学 → 权限，把麦克风打开。");
            }
        }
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
        ui.removeCallbacks(keepArmed);
        VoiceRouter.clear(routerSink);
        destroyed = true;
        if (audio != null) {
            audio.stop();
            audio.release();
        }
        TtsSpeaker.get(this).stop();
        exec.shutdownNow();
        super.onDestroy();
    }
}
