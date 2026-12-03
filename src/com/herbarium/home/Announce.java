package com.herbarium.home;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.telecom.Call;

/**
 * Says who is calling, once, slowly, a moment after the ringing starts ("Sam is calling"). On the ring sound, so it
 * is as loud as the ring and as quiet when the ringer is off. Stopped by Answer, Not now, a volume button or the call
 * ending. A number with no name gets a short phrase, never the digits read out.
 * Setting "sayCaller": on by default in Caretaken mode, off otherwise.
 */
final class Announce {
    private Announce() {}

    private static Handler h;      // made on first use (the checks on the computer load this class without Android)
    private static Handler h() { if (h == null) h = new Handler(Looper.getMainLooper()); return h; }
    private static TextToSpeech tts;
    private static Runnable pending;

    static boolean on(Context c) { return Theme.prefs(c).getBoolean("sayCaller", Care.on(c)); }
    static void set(Context c, boolean on) { Theme.prefs(c).edit().putBoolean("sayCaller", on).apply(); }

    /** The words (checked in tests/Checks.java). `known` = the name came from the contacts or the call list. */
    static String phrase(String name, boolean known, boolean hidden) {
        if (hidden) return "A hidden number is calling.";
        if (!known || name == null || name.trim().isEmpty()) return "Someone is calling.";
        return name.trim() + " is calling.";
    }

    static void ringing(Context c, Call call) {
        if (!on(c) || call == null || InCall.state(call) != Call.STATE_RINGING) return;
        String number = call.getDetails().getHandle() == null ? "" : call.getDetails().getHandle().getSchemeSpecificPart();
        boolean hidden = number == null || number.isEmpty();
        String name = hidden ? null : CallActivity.who(c, call);
        boolean known = name != null && name.matches(".*[A-Za-z].*") && !name.equals("A hidden number");
        String words = phrase(name, known, hidden);
        Context app = c.getApplicationContext();
        stop();
        pending = () -> {
            pending = null;
            if (InCall.current() != call || InCall.state(call) != Call.STATE_RINGING) return;
            tts = new TextToSpeech(app, status -> {
                if (status != TextToSpeech.SUCCESS || tts == null) return;
                tts.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build());
                tts.setSpeechRate(.8f);
                if (InCall.current() == call && InCall.state(call) == Call.STATE_RINGING) tts.speak(words, TextToSpeech.QUEUE_FLUSH, null, "caller");
            });
        };
        h().postDelayed(pending, 1500);       // after the first ring, so the ring itself says "a call" first
    }

    /** Answer, Not now, a volume button, or the call ended: be quiet at once. */
    static void stop() {
        if (pending != null) { h().removeCallbacks(pending); pending = null; }
        TextToSpeech t = tts; tts = null;
        if (t != null) { try { t.stop(); t.shutdown(); } catch (Exception x) { Problems.note("Announce.stop", x); } }
    }
}
