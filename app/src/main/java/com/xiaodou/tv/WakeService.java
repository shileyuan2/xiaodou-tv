package com.xiaodou.tv;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * 常驻待命服务 —— 整个方案的心脏。
 *
 * 干三件事：
 * 1) 一直占着麦克风（这同时让小爱"抢不到麦"，事实上压住它）
 * 2) 在本地做能量检测，只有真有人说话才把音频送去识别，避免一直烧流量
 * 3) 识别出唤醒词"小豆同学"就拉起对话界面，并把后半句直接当指令执行
 */
public class WakeService extends Service {

    public static volatile boolean RUNNING = false;
    public static volatile boolean PAUSED = false;

    private static WakeService INSTANCE;

    private AudioRecord record;
    private Thread loop;
    private volatile boolean running;
    private volatile boolean busy; // 正在识别中，暂停采集
    private PowerManager.WakeLock wakeLock;
    private AudioManager audioManager;
    private int baseline = 0;

    public static void start(Context c) {
        try {
            Intent i = new Intent(c, WakeService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                c.startForegroundService(i);
            } else {
                c.startService(i);
            }
        } catch (Exception ignored) {
        }
    }

    public static void stop(Context c) {
        try {
            c.stopService(new Intent(c, WakeService.class));
        } catch (Exception ignored) {
        }
    }

    public static void pause() {
        PAUSED = true;
    }

    public static void resume() {
        PAUSED = false;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        INSTANCE = this;
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        startForegroundSafe();
        acquireWake();
    }

    private void acquireWake() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "xiaodou:wake");
            wakeLock.acquire();
        } catch (Exception ignored) {
        }
    }

    private void startForegroundSafe() {
        String ch = "xiaodou_fore";
        try {
            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                nm.createNotificationChannel(new NotificationChannel(ch, "小豆待命",
                        NotificationManager.IMPORTANCE_MIN));
            }
            Intent i = new Intent(this, VoiceActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(this, 7, i, flags);
            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(this, ch) : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.ic_btn_speak_now)
                    .setContentTitle("小豆同学 正在待命")
                    .setContentText("说\"小豆同学\"即可唤醒")
                    .setOngoing(true)
                    .setContentIntent(pi);
            startForeground(7, b.build());
        } catch (Exception ignored) {
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!running) {
            running = true;
            RUNNING = true;
            startForegroundSafe();
            startListen();
        }
        return START_STICKY;
    }

    // ---------------- 采集 + 唤醒 ----------------
    private void startListen() {
        loop = new Thread(this::listenLoop, "wake-listen");
        loop.start();
    }

    private AudioRecord buildRecord() {
        int[] sources = {MediaRecorder.AudioSource.VOICE_RECOGNITION,
                MediaRecorder.AudioSource.MIC, MediaRecorder.AudioSource.DEFAULT};
        for (int src : sources) {
            try {
                int min = AudioRecord.getMinBufferSize(AudioCapture.SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) min = 4096;
                AudioRecord r = new AudioRecord(src, AudioCapture.SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4);
                if (r.getState() == AudioRecord.STATE_INITIALIZED) {
                    r.startRecording();
                    return r;
                }
                r.release();
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private void listenLoop() {
        record = buildRecord();
        if (record == null) {
            RUNNING = false;
            return;
        }

        byte[] frame = new byte[1600]; // 50ms @16k 16bit mono
        ByteArrayOutputStream seg = new ByteArrayOutputStream();
        List<byte[]> preRoll = new ArrayList<>(); // 语音开始前的一小段
        boolean speaking = false;
        int silenceFrames = 0;
        int quietFrames = 0;
        long lastCheck = 0;

        while (running) {
            if (PAUSED) {
                try {
                    Thread.sleep(120);
                } catch (InterruptedException ignored) {
                }
                continue;
            }

            int n;
            try {
                n = record.read(frame, 0, frame.length);
            } catch (Exception e) {
                break;
            }
            if (n <= 0) continue;

            double rms = WavUtil.rms(frame, 0, n);

            // 前 2 秒做环境噪声校准，电视出声时阈值自然抬高，减少误唤醒
            if (baseline == 0 && System.currentTimeMillis() - lastCheck > 0) {
                baseline = (int) Math.max(120, rms);
            }
            int threshold = Math.max(420, baseline * 2);

            if (!speaking) {
                if (rms > threshold) {
                    speaking = true;
                    silenceFrames = 0;
                    seg.reset();
                    for (byte[] p : preRoll) seg.write(p, 0, p.length);
                    preRoll.clear();
                    seg.write(frame, 0, n);
                } else {
                    preRoll.add(java.util.Arrays.copyOf(frame, n));
                    if (preRoll.size() > 8) preRoll.remove(0); // 保留 400ms
                    if (rms > baseline) baseline = (int) (baseline * 0.98 + rms * 0.02);
                    quietFrames++;
                    if (quietFrames > 40) { // 每 2 秒重新校准一次
                        baseline = (int) Math.max(120, rms);
                        quietFrames = 0;
                    }
                }
            } else {
                seg.write(frame, 0, n);
                if (rms > threshold) {
                    silenceFrames = 0;
                } else {
                    silenceFrames++;
                }
                // 静音 700ms 或单句超过 9 秒就断句
                if (silenceFrames * 50 >= 700 || seg.size() > AudioCapture.SAMPLE_RATE * 2 * 9) {
                    speaking = false;
                    byte[] pcm = seg.toByteArray();
                    seg.reset();
                    if (pcm.length > AudioCapture.SAMPLE_RATE / 2) {
                        handleSegment(pcm);
                    }
                }
            }
        }
        release();
    }

    /** 一段音频结束：识别 → 判断唤醒词 → 交给对话引擎 */
    private void handleSegment(byte[] pcm) {
        if (busy) return;
        if (!Config.asrReady(this)) return;
        busy = true;
        AsrClient.recognize(this, pcm, new AsrClient.Cb() {
            @Override
            public void onText(String text) {
                busy = false;
                onHeard(text, pcm);
            }

            @Override
            public void onFail(String err) {
                busy = false;
            }
        });
    }

    private void onHeard(String text, byte[] pcm) {
        if (text == null || text.trim().isEmpty()) return;
        String norm = text.replace(" ", "").replace("，", "").replace("。", "");
        String wakeWords = Config.get(this, Config.K_WAKE_WORDS, Config.DEFAULT_WAKE);
        String hit = null;
        for (String w : wakeWords.split("[,，]")) {
            if (w.trim().isEmpty()) continue;
            if (norm.contains(w.trim())) {
                hit = w.trim();
                break;
            }
        }
        if (hit == null) return;

        int idx = norm.indexOf(hit);
        String rest = norm.substring(idx + hit.length());
        rest = rest.replaceFirst("^[，,。.!！?？、]+", "").trim();

        // 唤醒即免按键：如果一句话里带完整指令，直接办，不用再问
        String pending = rest.length() >= 2 ? text : "";
        VoiceActivity.startWith(INSTANCE, pending);
        // 给界面让出麦克风
        PAUSED = true;
    }

    private void release() {
        try {
            if (record != null) {
                record.stop();
                record.release();
            }
        } catch (Exception ignored) {
        }
        record = null;
    }

    @Override
    public void onDestroy() {
        running = false;
        RUNNING = false;
        release();
        try {
            if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
