package com.xiaodou.tv;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;

/**
 * 决定性测试：电视到底能不能自己录音，录到了能不能被 DeepSeek 识别成文字。
 * 能 → 就具备了"真正替换小爱"的全部条件（唤醒词 + 识别 + 回答 + 播报）。
 */
public class MicAsrTest {

    public interface Cb {
        void onReport(String text);
    }

    private static final int RATE = 16000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static void run(Context ctx, int seconds, Cb cb) {
        new Thread(() -> {
            StringBuilder sb = new StringBuilder();
            AudioRecord rec = null;
            int src = MediaRecorder.AudioSource.MIC;
            try {
                int min = AudioRecord.getMinBufferSize(RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                int bufSize = Math.max(min, RATE * 2);
                rec = new AudioRecord(src, RATE, AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT, bufSize);
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) {
                    finish(cb, "麦克风打不开：系统没把这个录音权限给应用。\n这条路上只能靠输入法。");
                    return;
                }
                rec.startRecording();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                long end = System.currentTimeMillis() + seconds * 1000L;
                int peak = 0;
                while (System.currentTimeMillis() < end) {
                    int n = rec.read(buf, 0, buf.length);
                    if (n <= 0) break;
                    bos.write(buf, 0, n);
                    for (int i = 0; i + 1 < n; i += 2) {
                        int v = Math.abs((short) ((buf[i] & 0xFF) | (buf[i + 1] << 8)));
                        if (v > peak) peak = v;
                    }
                }
                rec.stop();
                byte[] pcm = bos.toByteArray();
                sb.append("录音时长：").append(pcm.length / (RATE * 2)).append(" 秒\n");
                sb.append("峰值：").append(peak).append(peak > 300 ? "（有声音）" : "（几乎静音）").append("\n\n");
                if (peak <= 300) {
                    sb.append("结论：能开麦但收不到声音。\n");
                    sb.append("可能是电视把麦克风独占给语音助手了，或者这个音源被静音。\n");
                    finish(cb, sb.toString());
                    return;
                }
                sb.append("正在交给 DeepSeek 识别…\n");
                MAIN.post(() -> cb.onReport(sb.toString()));
                AsrClient.recognize(ctx, pcm, new AsrClient.Cb() {
                    public void onText(String text) {
                        finish(cb, sb.toString() + "\n✅ 识别成功，内容是：\n「" + text + "」\n\n"
                                + "结论：电视麦克风可用、识别可用 —— 可以做真正的替换方案（喊小焦同学就唤醒）。");
                    }

                    public void onFail(String err) {
                        finish(cb, sb.toString() + "\n❌ 识别失败：" + err);
                    }
                });
            } catch (Throwable t) {
                finish(cb, "出错：" + t);
            } finally {
                try {
                    if (rec != null) rec.release();
                } catch (Exception ignore) {
                }
            }
        }, "mic-asr-test").start();
    }

    private static void finish(Cb cb, String s) {
        MAIN.post(() -> cb.onReport(s));
    }
}
