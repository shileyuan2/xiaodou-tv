package com.xiaodou.tv;

import android.content.Context;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/** 语音播报。电视没装中文 TTS 引擎时自动静默，不影响文字展示。 */
public class TtsSpeaker {

    private static TtsSpeaker inst;
    private TextToSpeech tts;
    private boolean ready;

    public static TtsSpeaker get(Context c) {
        if (inst == null) inst = new TtsSpeaker(c.getApplicationContext());
        return inst;
    }

    private TtsSpeaker(Context c) {
        try {
            tts = new TextToSpeech(c, status -> {
                if (status == TextToSpeech.SUCCESS) {
                    int r = tts.setLanguage(Locale.CHINA);
                    ready = r != TextToSpeech.LANG_MISSING_DATA && r != TextToSpeech.LANG_NOT_SUPPORTED;
                }
            });
        } catch (Exception ignored) {
        }
    }

    public boolean isReady() {
        return ready;
    }

    public void speak(String text) {
        if (!ready || tts == null || text == null || text.trim().isEmpty()) return;
        try {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "xd" + System.currentTimeMillis());
        } catch (Exception ignored) {
        }
    }

    public void stop() {
        try {
            if (tts != null) tts.stop();
        } catch (Exception ignored) {
        }
    }

    public void shutdown() {
        try {
            if (tts != null) {
                tts.stop();
                tts.shutdown();
            }
        } catch (Exception ignored) {
        }
        tts = null;
        ready = false;
        inst = null;
    }
}
