package com.xiaodou.tv;

import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;

import java.util.ArrayList;
import java.util.List;

/**
 * 麦克风自检：逐个音源试一遍，量一下到底有没有声音进来。
 *
 * 电视上常见的情况是"权限给了、AudioRecord 也初始化成功，但读回来的全是 0"——
 * 因为遥控器的麦克风走的是系统私有通道，普通应用拿不到。只有量出来才知道。
 */
public class MicProbe {

    public static class Item {
        public String sourceName;
        public boolean inited;
        public double peak;
        public double rms;
        public long nonZero;
        public String err;
    }

    private static final int[] SOURCES = {
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION,
            MediaRecorder.AudioSource.CAMCORDER,
            MediaRecorder.AudioSource.DEFAULT
    };

    private static final String[] NAMES = {
            "VOICE_RECOGNITION",
            "MIC",
            "VOICE_COMMUNICATION",
            "CAMCORDER",
            "DEFAULT"
    };

    public static final int SAMPLE_RATE = 16000;

    /** 每个音源录 1.2 秒，返回量化结果 */
    public static List<Item> run() {
        List<Item> out = new ArrayList<>();
        for (int i = 0; i < SOURCES.length; i++) {
            Item it = new Item();
            it.sourceName = NAMES[i];
            AudioRecord r = null;
            try {
                int min = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) min = 4096;
                r = new AudioRecord(SOURCES[i], SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, min * 4);
                if (r.getState() != AudioRecord.STATE_INITIALIZED) {
                    it.inited = false;
                    it.err = "初始化失败";
                    out.add(it);
                    continue;
                }
                it.inited = true;
                r.startRecording();
                short[] buf = new short[1600];
                long deadline = System.currentTimeMillis() + 1200;
                long sum = 0, count = 0, nz = 0;
                int peak = 0;
                while (System.currentTimeMillis() < deadline) {
                    int n = r.read(buf, 0, buf.length);
                    if (n <= 0) continue;
                    for (int k = 0; k < n; k++) {
                        int v = Math.abs(buf[k]);
                        if (v > peak) peak = v;
                        if (v != 0) nz++;
                        sum += (long) v * v;
                        count++;
                    }
                }
                it.peak = peak;
                it.rms = count > 0 ? Math.sqrt((double) sum / count) : 0;
                it.nonZero = nz;
            } catch (Exception e) {
                it.err = e.getClass().getSimpleName() + " " + e.getMessage();
            } finally {
                try {
                    if (r != null) {
                        r.stop();
                        r.release();
                    }
                } catch (Exception ignored) {
                }
            }
            out.add(it);
        }
        return out;
    }

    public static String report(List<Item> list) {
        StringBuilder sb = new StringBuilder();
        boolean any = false;
        for (Item it : list) {
            sb.append(it.sourceName).append("\n");
            if (!it.inited) {
                sb.append("   打不开：").append(it.err == null ? "未知" : it.err).append("\n");
                continue;
            }
            sb.append("   峰值 ").append((int) it.peak)
                    .append(" / 均方根 ").append(String.format("%.1f", it.rms))
                    .append(" / 非零样本 ").append(it.nonZero).append("\n");
            if (it.peak > 200) any = true;
        }
        sb.append("\n结论：");
        if (any) {
            sb.append("有音源能收到声音，可以直接说话。");
        } else {
            sb.append("全部是静音。这符合预期：电视本身没有内置麦克风，遥控器的声音走系统通道，应用拿不到。")
                    .append("这就是按确认键说话它听不见的原因。");
        }
        return sb.toString();
    }
}
