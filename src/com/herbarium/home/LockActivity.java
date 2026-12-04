package com.herbarium.home;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;
import java.util.Locale;

/**
 * Herbarium's face on the lock screen: the moon, the time, the day's summary, and one big "Open" button
 * (no swiping). Android's own PIN screen still follows if the phone has a PIN; no app may replace that.
 */
public class LockActivity extends Activity {
    private TextView time, date, headline, openButton, wxLine, sosButton;
    private View moonView;
    private LinearLayout calls;      // Caretaken mode: calls to return, first thing on picking up the phone
    private View readButton;
    private Theme th;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() { public void run() { update(); h.postDelayed(this, 10_000); } };
    private android.speech.tts.TextToSpeech tts;

    /** On whenever Herbarium is the home screen, unless switched off in Accessibility. */
    /** On once Herbarium is the home screen (until then the first Herbarium app shows its own lock screen). */
    static boolean wanted(Context c) { return Theme.prefs(c).getBoolean("lockFace", true) && Notes.isHome(c); }

    static void show(Context c) {
        KeyguardManager km = c.getSystemService(KeyguardManager.class);
        if (km == null || !km.isKeyguardLocked() || !wanted(c)) return;
        // a call (ringing, or held to the ear with the screen dark) always comes first: never cover it
        if (InCall.current() != null) { CallActivity.bringBack(c); return; }
        if (AlarmActivity.now != null) { AlarmActivity.show(c); return; }     // an alarm ringing comes first too
        try { c.startActivity(new Intent(c, LockActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION)); } catch (Exception x) { Problems.note("LockActivity.show", x); }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getAttributes().layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        Theme t = Theme.get(this);
        int W = getResources().getDisplayMetrics().widthPixels, H = getResources().getDisplayMetrics().heightPixels;
        LinearLayout col = Ui.column(this); col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(t.side(28), t.dp(70), t.side(28), t.dp(40));
        Bitmap paper = Paper.ready(this, W, H, t);
        col.setBackground(paper != null ? new BitmapDrawable(getResources(), paper) : Paper.quick(t));

        View moon = new View(this) { @Override protected void onDraw(Canvas c) { Paper.moon(c, getWidth() / 2f, getHeight() / 2f, Math.min(getWidth(), getHeight()) / 2f - t.dp(1), t); } };
        LinearLayout.LayoutParams mp = Ui.lp(t.sdp(30), t.sdp(30)); mp.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(moon, mp); moonView = moon;
        time = Ui.wholeWords(Ui.centered(Ui.text(this, t, "", 108, t.ink, Theme.regular)), 30); time.setLetterSpacing(-.02f); time.setMaxLines(1);   // the clock never wraps ("12:0 / 4")
        date = Ui.wholeWords(Ui.centered(Ui.text(this, t, "", 23, t.sepia, Theme.regular)), 14);
        TextView wx = Ui.centered(Ui.caps(this, t, Weather.line(this), 15, t.sepia));
        col.addView(time, Ui.wide(t.sdp(6))); col.addView(date, Ui.wide(t.sdp(4))); col.addView(wx, Ui.wide(t.sdp(10)));
        Daily.Playing playing = new Daily.Playing(this, t); playing.opens = false;
        col.addView(playing, Ui.wide(t.sdp(18)));        // what's playing, with Pause and Next, before unlocking (as Android's own lock screen has)
        headline = Ui.text(this, t, "", 21, t.ink, Theme.regular);
        col.addView(headline, Ui.wide(t.sdp(34)));
        calls = Ui.column(this); th = t;
        col.addView(calls, Ui.wide(t.sdp(18)));
        TextView read = Ui.button(this, t, "Read it to me", v -> new Thread(() -> {     // (the summary reads the call log and contacts: not on the screen's thread)
            String words = Summary.of(this).spoken(); runOnUiThread(() -> speak(words)); }, "lock-read").start());
        LinearLayout.LayoutParams rp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); rp.gravity = Gravity.CENTER_HORIZONTAL; rp.topMargin = t.sdp(12);
        if (Summary.canSpeak(this)) col.addView(read, rp);
        readButton = read;
        col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        TextView open = Ui.primary(this, t, "Open", v -> unlock());
        openButton = open;
        open.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, t.sp(22));
        LinearLayout.LayoutParams op = Ui.wide(); op.leftMargin = op.rightMargin = t.dp(30);
        // Open (and Emergency call) sit in a bar pinned to the bottom: always on screen, however big the text
        LinearLayout bar = Ui.column(this); bar.setGravity(Gravity.CENTER_HORIZONTAL);
        bar.setPadding(t.dp(28), t.sdp(10), t.dp(28), t.dp(24));
        if (Care.on(this)) {      // as Android's own lock screen does: an emergency call without unlocking
            TextView sos = Ui.button(this, t, t.large() ? "Emergency" : "Emergency call", v -> DialActivity.emergency(this));
            sosButton = sos;
            sos.setTextColor(t.night ? 0xffe8907a : 0xff9c3b2e);
            sos.setContentDescription("Emergency call"); Ui.wholeWords(sos, 12);
            if (t.large()) {          // one row, so the call to return keeps the screen
                open.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, t.btn(19)); sos.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, t.btn(19));
                LinearLayout row = Ui.row(this);
                LinearLayout.LayoutParams a = Ui.weight(); a.rightMargin = t.dp(8);
                // "Emergency" is the longer word: it gets the wider half, so the shared label size stays big
                a.weight = 1f; LinearLayout.LayoutParams sp = Ui.weight(); sp.weight = 1.5f;
                row.addView(open, a); row.addView(sos, sp);
                Ui.wholeWords(open, 12); Ui.sameSize(open, sos);      // Open and Emergency the same size, never one at half the other
                bar.addView(row, Ui.wide());
            } else {
                bar.addView(open, op);
                LinearLayout.LayoutParams ep = Ui.wide(t.sdp(12)); ep.leftMargin = ep.rightMargin = t.dp(60);
                bar.addView(sos, ep);
            }
        } else bar.addView(open, op);
        bar.setOnApplyWindowInsetsListener((v, in) -> {
            int nav = in.getInsets(WindowInsets.Type.navigationBars()).bottom;
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), nav + t.dp(16));
            return in;
        });
        col.setPadding(col.getPaddingLeft(), col.getPaddingTop(), col.getPaddingRight(), t.dp(8));
        // big text can make the face taller than the screen: it scrolls, so Call back and Open are always reachable
        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true); scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout root = Ui.column(this);
        root.setBackground(col.getBackground()); col.setBackground(null);
        scroll.addView(col, new android.widget.FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        root.addView(bar, Ui.wide());
        setContentView(root);
        wxLine = wx;
        warmVoice();
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) { c.hide(WindowInsets.Type.statusBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
        getWindow().setNavigationBarColor(t.paper2);
    }

    @Override protected void onResume() {
        super.onResume();
        if (InCall.current() != null) { CallActivity.bringBack(this); return; }   // a call came in under the lock screen
        if (AlarmActivity.now != null) { AlarmActivity.show(this); return; }      // so did an alarm
        h.post(tick); showCalls();
        try { getContentResolver().registerContentObserver(android.provider.CallLog.Calls.CONTENT_URI, true, callLog); } catch (Exception x) { Problems.note("LockActivity.onResume", x); }
    }

    /** A call answered or returned changes what's waiting: the lock screen updates at once. */
    private final android.database.ContentObserver callLog = new android.database.ContentObserver(new Handler(android.os.Looper.getMainLooper())) {
        @Override public void onChange(boolean self) { showCalls(); }
    };

    /** Caretaken mode: who's waiting for a call back, in the biggest letters on the screen; one tap unlocks and calls. */
    private void showCalls() {
        calls.removeAllViews();
        java.util.List<Missed.Call> w = Care.on(this) ? Missed.waiting(this) : new java.util.ArrayList<>();
        boolean any = !w.isEmpty();
        headline.setVisibility(any ? View.GONE : View.VISIBLE);           // room for what matters most
        if (readButton != null) readButton.setVisibility(any ? View.GONE : View.VISIBLE);
        time.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, th.sp(any ? (th.large() ? 40 : 64) : 108));
        // big text with a call to return: the time stays, the rest steps aside so "Call back" fits on the screen
        boolean room = any && th.large();
        if (wxLine != null) wxLine.setVisibility(room ? View.GONE : View.VISIBLE);
        if (date != null) date.setVisibility(room ? View.GONE : View.VISIBLE);
        if (moonView != null) moonView.setVisibility(room ? View.GONE : View.VISIBLE);
        // one gold button at a time: with a call to return, Open steps back to an outline
        if (openButton != null && openButton.getParent() instanceof ViewGroup && (openButton.getTag() == null || (boolean) openButton.getTag() != any)) {
            ViewGroup p = (ViewGroup) openButton.getParent(); int at = p.indexOfChild(openButton); ViewGroup.LayoutParams lp = openButton.getLayoutParams();
            TextView o = any ? Ui.button(this, th, "Open", v -> unlock()) : Ui.primary(this, th, "Open", v -> unlock());
            o.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, th.large() ? th.btn(19) : th.sp(22)); o.setTag(any);
            p.removeViewAt(at); p.addView(o, at, lp); openButton = o;
            if (sosButton != null && th.large()) { Ui.wholeWords(o, 12); Ui.sameSize(o, sosButton); }    // still the same size as Emergency
        }
        for (int i = 0; i < w.size() && i < (th.large() ? 1 : 2); i++) {     // big text: one at a time, so its button is on screen
            Missed.Call m = w.get(i);
            String who = Missed.first(m.name);
            TextView said = Ui.wholeWords(Ui.centered(Ui.text(this, th, m.name + " called you", th.large() ? 20 : 27, th.ink, Theme.semi)), 16);
            calls.addView(said, Ui.wide(i == 0 ? 0 : th.sdp(18)));
            // Caretaken mode: calling back needs no unlocking (the call screen shows over the lock, so Android's PIN
            // screen never appears); otherwise the phone is opened first, as usual
            TextView call = Ui.primary(this, th, "Call " + who + " back", v -> { if (Care.on(this)) Missed.callBack(this, m.number); else unlock(() -> Missed.callBack(this, m.number)); });
            call.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, th.btn(22));
            call.setMinHeight(Math.round(th.dp(88) * (1 + (th.scale - 1) * .35f)));
            call.setContentDescription("Call " + m.name + " back");
            LinearLayout.LayoutParams cp = Ui.wide(th.sdp(10)); cp.leftMargin = cp.rightMargin = th.dp(10);
            calls.addView(call, cp);
        }
        int shownCalls = Math.min(w.size(), th.large() ? 1 : 2);
        if (w.size() > shownCalls) calls.addView(Ui.centered(Ui.text(this, th, "and " + Summary.count(w.size() - shownCalls, "other call") + " to return", 18, th.sepia, Theme.italic)), Ui.wide(th.sdp(10)));
    }
    /** Unlocked some other way (fingerprint, face): step aside at once, not at the next tick. */
    private final android.content.BroadcastReceiver present = new android.content.BroadcastReceiver() {
        @Override public void onReceive(android.content.Context c, android.content.Intent i) { if (!getIntent().getBooleanExtra("preview", false)) finish(); }
    };
    @Override protected void onStart() { super.onStart(); try { registerReceiver(present, new android.content.IntentFilter(android.content.Intent.ACTION_USER_PRESENT)); } catch (Exception x) { Problems.note("LockActivity.showCalls", x); } }
    @Override protected void onStop() { try { unregisterReceiver(present); } catch (Exception ignored) { /* it was not registered */ } super.onStop(); }
    @Override protected void onPause() { h.removeCallbacks(tick); try { getContentResolver().unregisterContentObserver(callLog); } catch (Exception ignored) { /* it was not registered */ } super.onPause(); }
    @Override protected void onDestroy() { if (tts != null) tts.shutdown(); super.onDestroy(); }
    @Override public void onBackPressed() { /* stays until "Open" */ }

    private void update() {
        Calendar d = Calendar.getInstance();
        int hr = d.get(Calendar.HOUR) == 0 ? 12 : d.get(Calendar.HOUR);
        time.setText(hr + ":" + String.format(Locale.US, "%02d", d.get(Calendar.MINUTE)));
        String[] days = {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};
        String[] months = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"};
        // at big sizes the short form, as Home uses, so the date isn't pushed under Open ("Sunday 29 November")
        date.setText(th.large() ? days[d.get(Calendar.DAY_OF_WEEK) - 1] + " " + d.get(Calendar.DAY_OF_MONTH) + " " + months[d.get(Calendar.MONTH)]
                : days[d.get(Calendar.DAY_OF_WEEK) - 1] + ", the " + HomeActivity.ord(d.get(Calendar.DAY_OF_MONTH)) + " of " + months[d.get(Calendar.MONTH)]);
        if (Notes.enabled(this)) new Thread(() -> {       // reads the call log: off the main thread
            Summary sm = Summary.of(this);
            h.post(() -> { headline.setText(sm.styled(th)); headline.setGravity(sm.first.isEmpty() && sm.quieter.isEmpty() ? android.view.Gravity.CENTER_HORIZONTAL : android.view.Gravity.START); });
        }).start(); else headline.setText("");
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (km != null && !km.isKeyguardLocked() && !getIntent().getBooleanExtra("preview", false)) finish();     // unlocked some other way (fingerprint, say)
    }

    private void unlock() { unlock(null); }

    /** Open the phone (The phone asks for the fingerprint or PIN if there is one), then do `after`. */
    private void unlock(Runnable after) {
        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (km == null || !km.isKeyguardLocked()) { finish(); if (after != null) after.run(); return; }
        km.requestDismissKeyguard(this, new KeyguardManager.KeyguardDismissCallback() {
            @Override public void onDismissSucceeded() { finish(); if (after != null) after.run(); }
        });
    }

    private void speak(String text) {
        if (ttsReady) { tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "lock"); return; }
        ttsWaiting = text;                       // spoken the moment the voice is ready
        warmVoice();
    }

    private boolean ttsReady; private String ttsWaiting;

    /** Start the voice early (when the screen opens), so the first "Read it to me" speaks at once. */
    private void warmVoice() {
        if (tts != null || !Summary.canSpeak(this)) return;
        tts = new android.speech.tts.TextToSpeech(this, st -> {
            if (st != android.speech.tts.TextToSpeech.SUCCESS) return;
            tts.setSpeechRate(.9f); ttsReady = true;
            if (ttsWaiting != null) { tts.speak(ttsWaiting, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "lock"); ttsWaiting = null; }
        });
    }
}
