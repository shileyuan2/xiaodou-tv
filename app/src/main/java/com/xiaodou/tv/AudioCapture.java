package com.xiaodou.tv;

import android.annotation.SuppressLint;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.os.Build;

import java.io.ByteArrayOutputStream;

/**
 * 录音封装：固定 16kHz / 单声道 / 16bit，带简单的能量端点检测。
 * 电视上麦克风可能被系统语音服务占用，这里按多个音源逐个降级重试。
 */
public class AudioCapture {

    public static final int SAMPLE_RATE = 16000;
    private static final int[] SOURCES = new int[]{
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.DEFAULT
    };

    private AudioRecord record;
    private int bufferSize;
    private volatile boolean running;

    public interface Listener {
        /** 采集到一帧，可用于电平显示 */
        void onFrame(double rms, int level);

        void onDone(byte[] pcm, boolean hasSpeech);

        void onError(String msg);
    }

    @SuppressLint("MissingPermission")
    public boolean start() {
        for (int src : SOURCES) {
            try {
                int min = AudioRecord.getMinBufferSize(SAMPLE_RATE,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
                if (min <= 0) min = 4096;
                bufferSize = Math.max(min * 2, 8192);
                AudioRecord r;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    r = new AudioRecord.Builder()
                            .setAudioSource(src)
                            .setAudioFormat(new AudioFormat.Builder()
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setSampleRate(SAMPLE_RATE)
                                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                                    .build())
                            .setBufferSizeInBytes(bufferSize)
                            .build();
                } else {
                    r = new AudioRecord(src, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, bufferSize);
                }
                if (r.getState() == AudioRecord.STATE_INITIALIZED) {
                    record = r;
                    record.startRecording();
                    return true;
                }
                r.release();
            } catch (Exception ignored) {
            }
        }
        return false;
    }

    /**
     * 开始一轮采集，遇到静音自动结束。
     * @param maxMs 最长录制时长
     */
    public void recordOnce(final int maxMs, final Listener l) {
        if (record == null) {
            if (!start()) {
                l.onError("麦克风打不开，可能被系统语音占用");
                return;
            }
        }
        running = true;
        new Thread(() -> {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[1600]; // 50ms
            long startAt = System.currentTimeMillis();
            long lastVoiceAt = 0;
            boolean speechStarted = false;
            int silenceFrame = 0;

            try {
                while (running) {
                    int n = record.read(buf, 0, buf.length);
                    if (n <= 0) break;
                    double rms = WavUtil.rms(buf, 0, n);
                    int level = (int) Math.min(100, rms / 60);
                    if (l != null) l.onFrame(rms, level);

                    long now = System.currentTimeMillis();
                    if (rms > 350) {
                        speechStarted = true;
                        lastVoiceAt = now;
                        silenceFrame = 0;
                    } else if (speechStarted) {
                        silenceFrame++;
                    }

                    // 讲话开始后才存数据，节省内存；但保留开头一点余量
                    if (speechStarted) bos.write(buf, 0, n);

                    if (speechStarted && silenceFrame * 50 > 1100) break;
                    if (now - startAt > maxMs) break;
                    if (!speechStarted && now - startAt > 4000) break; // 4 秒没人说话就退出
                    if (speechStarted && now - lastVoiceAt > 3000) break;
                }
            } catch (Exception e) {
                if (l != null) l.onError("录音异常: " + e.getMessage());
            } finally {
                byte[] pcm = bos.toByteArray();
                if (l != null) l.onDone(pcm, speechStarted && pcm.length > SAMPLE_RATE);
            }
        }, "audio-capture").start();
    }

    public void stop() {
        running = false;
    }

    public void release() {
        running = false;
        try {
            if (record != null) {
                if (record.getRecordingState() == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop();
                }
                record.release();
            }
        } catch (Exception ignored) {
        }
        record = null;
    }

    public boolean isReady() {
        return record != null;
    }
}
