package com.xiaodou.tv;

/** 输入法把识别到的文字直接递回界面，不依赖输入框有没有焦点 */
public class VoiceRouter {
    public interface Sink { void onVoiceText(String text); }
    private static volatile Sink sink;
    public static void setSink(Sink s) { sink = s; }
    public static void clear(Sink s) { if (sink == s) sink = null; }
    public static void deliver(String text) {
        Sink s = sink;
        if (s != null && text != null && text.trim().length() > 0) s.onVoiceText(text);
    }
}
