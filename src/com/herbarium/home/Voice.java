package com.herbarium.home;

import android.content.Context;
import android.speech.tts.TextToSpeech;

/** The reading voice, for one screen: started early so the first "Read it to me" speaks at once. */
final class Voice {
    private TextToSpeech tts;
    private boolean ready;
    private String waiting;
    private final Context c;

    Voice(Context c) { this.c = c; }

    void warm() {
        if (tts != null || !Summary.canSpeak(c)) return;
        tts = new TextToSpeech(c, st -> {
            if (st != TextToSpeech.SUCCESS) return;
            tts.setSpeechRate(.9f); ready = true;
            if (waiting != null) { tts.speak(waiting, TextToSpeech.QUEUE_FLUSH, null, "read"); waiting = null; }
        });
    }

    void say(String text) {
        if (ready) { tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "read"); return; }
        waiting = text; warm();
    }

    void close() { if (tts != null) { try { tts.stop(); tts.shutdown(); } catch (Exception x) { Problems.note("Voice.close", x); } tts = null; ready = false; } }
}
