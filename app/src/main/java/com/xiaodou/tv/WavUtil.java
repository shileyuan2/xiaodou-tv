package com.xiaodou.tv;

import java.io.ByteArrayOutputStream;

/** 给裸 PCM 数据套一个标准 WAV 头，便于各识别接口直接吃。 */
public class WavUtil {

    public static byte[] wrapPcm16(byte[] pcm, int sampleRate, int channels) {
        int byteRate = sampleRate * channels * 2;
        int dataLen = pcm.length;
        ByteArrayOutputStream out = new ByteArrayOutputStream(44 + dataLen);
        out.write(new byte[]{'R', 'I', 'F', 'F'}, 0, 4);
        writeIntLE(out, 36 + dataLen);
        out.write(new byte[]{'W', 'A', 'V', 'E', 'f', 'm', 't', ' '}, 0, 8);
        writeIntLE(out, 16);
        writeShortLE(out, (short) 1);
        writeShortLE(out, (short) channels);
        writeIntLE(out, sampleRate);
        writeIntLE(out, byteRate);
        writeShortLE(out, (short) (channels * 2));
        writeShortLE(out, (short) 16);
        out.write(new byte[]{'d', 'a', 't', 'a'}, 0, 4);
        writeIntLE(out, dataLen);
        out.write(pcm, 0, pcm.length);
        return out.toByteArray();
    }

    private static void writeIntLE(ByteArrayOutputStream o, int v) {
        o.write(v & 0xff);
        o.write((v >>> 8) & 0xff);
        o.write((v >>> 16) & 0xff);
        o.write((v >>> 24) & 0xff);
    }

    private static void writeShortLE(ByteArrayOutputStream o, short v) {
        o.write(v & 0xff);
        o.write((v >>> 8) & 0xff);
    }

    /** 计算一帧 PCM16 的 RMS 能量，用于静音检测 */
    public static double rms(byte[] buf, int offset, int len) {
        if (len <= 1) return 0;
        long sum = 0;
        int n = len / 2;
        for (int i = 0; i < n; i++) {
            int lo = buf[offset + i * 2] & 0xff;
            int hi = buf[offset + i * 2 + 1];
            short s = (short) ((hi << 8) | lo);
            sum += (long) s * s;
        }
        return Math.sqrt((double) sum / Math.max(1, n));
    }
}
