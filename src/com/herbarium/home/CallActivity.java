package com.herbarium.home;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.telecom.Call;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * The call screen, in Herbarium. A call coming in: who it is, in the biggest letters, then Answer and Not now
 * (plain taps; no swiping). On a call: who, how long, Speaker, Mute, Keypad, and Hang up. Shows over the lock screen,
 * and the screen goes dark against the ear so a cheek can't press anything.
 */
public class CallActivity extends Activity {
    private Theme t;
    private LinearLayout col;
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable tick = new Runnable() { public void run() { render(); h.postDelayed(this, 1000); } };
    private PowerManager.WakeLock ear;
    private boolean keypad;
    private String digits = "";
    private int lastState = -1; private boolean lastSpeaker, lastMuted, lastKeypad;

    /** Put the call screen in front again (the lock screen hands over to it). */
    static void bringBack(Context c) {
        try { c.startActivity(new android.content.Intent(c, CallActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)); }
        catch (Exception x) { Problems.note("CallActivity.bringBack", x); }
    }

    /** The caller's name (contacts or Herbarium's list), else their number written out, else "Someone". */
    static String who(Context c, Call call) {
        Call.Details d = call.getDetails();
        String name = d.getContactDisplayName();
        if (name != null && !name.trim().isEmpty()) return name.trim();
        String n = d.getHandle() == null ? "" : d.getHandle().getSchemeSpecificPart();
        if (n == null || n.isEmpty()) return "A hidden number";
        return Missed.name(c, n, d.getCallerDisplayName());
    }

    // a volume button while it rings stops the spoken name too (Guard does this when it is on; this covers when it isn't)
    @Override public boolean onKeyDown(int code, android.view.KeyEvent e) {
        if (code == android.view.KeyEvent.KEYCODE_VOLUME_UP || code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN) Announce.stop();
        return super.onKeyDown(code, e);
    }

    static final float CALL_CEILING = 1.5f;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setShowWhenLocked(true); setTurnScreenOn(true);
        InCall.screenAlive = true;
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getAttributes().layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        // Hang up must always be whole on the screen: above 1.5x the call screen's buttons ran off the bottom (testers, 2026-12-03),
        // so this one screen stops growing there; its words are few and already large
        t = Theme.get(this); if (t.scale > CALL_CEILING) t = t.withScale(this, CALL_CEILING);
        col = Ui.column(this);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(t.side(24), t.dp(70), t.side(24), t.dp(44));
        col.setBackground(Paper.quick(t));
        android.graphics.Bitmap paper = Paper.ready(this, getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels, t);
        if (paper != null) col.setBackground(new android.graphics.drawable.BitmapDrawable(getResources(), paper));
        // keep the buttons clear of Android's navigation bar, whatever its size
        col.setOnApplyWindowInsetsListener((v, in) -> {
            int nav = in.getInsets(WindowInsets.Type.navigationBars()).bottom;
            v.setPadding(t.side(24), t.dp(70), t.side(24), nav + t.dp(24));
            return in;
        });
        setContentView(col);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) { c.hide(WindowInsets.Type.statusBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
        getWindow().setNavigationBarColor(t.paper2);
        PowerManager pm = getSystemService(PowerManager.class);
        if (pm != null && pm.isWakeLockLevelSupported(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK))
            ear = pm.newWakeLock(PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK, "herbarium:call");
    }

    @Override protected void onResume() {
        super.onResume(); InCall.screenShown = true;
        WindowInsetsController wc = getWindow().getInsetsController();      // Android's status bar stays away during a call
        if (wc != null) { wc.hide(WindowInsets.Type.statusBars()); wc.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); } InCall.onChange = this::render; lastState = -2; h.post(tick);
        android.app.NotificationManager nm = getSystemService(android.app.NotificationManager.class);   // the pop-up isn't needed now
        Call call = InCall.current(); if (nm != null && call != null && InCall.me != null) InCall.me.refresh();
    }
    @Override protected void onDestroy() { InCall.screenAlive = false; super.onDestroy(); }
    @Override protected void onPause() { InCall.screenShown = false; h.removeCallbacks(tick); if (InCall.onChange != null) InCall.onChange = null; earOff(); super.onPause(); }
    @Override public void onBackPressed() {
        if (afterShown) { afterName = null; LockActivity.show(this); finish(); overridePendingTransition(0, 0); return; }   // Back on the page after a call: done with it
        /* the call screen stays until the call ends; Home is still a press away */ moveTaskToBack(true);
    }

    private void earOn() { if (ear != null && !ear.isHeld()) ear.acquire(3 * 60 * 60_000L); }
    private void earOff() { if (ear != null && ear.isHeld()) ear.release(); }

    private void render() {
        Call call = InCall.current();
        if (call == null) {
            earOff();
            // a call that was talked on gets a page that stays until the person is done with it (the owner, 2026-11-30:
            // "I want a screen to stay up until I tell it to go away"); one that never connected just goes, as before
            if (afterName != null && (afterTalked > 0 || afterOutgoing)) { showAfter(); return; }
            // the call is over: if the phone is still locked, Herbarium's lock screen comes back, not Android's
            LockActivity.show(this);
            finish(); overridePendingTransition(0, 0);
            return;
        }
        afterShown = false;
        int st = InCall.state(call);
        boolean spk = InCall.speaker(), mute = InCall.muted();
        // the screen only needs rebuilding when something changes (the timer updates in place)
        if (st == lastState && spk == lastSpeaker && mute == lastMuted && keypad == lastKeypad) { updateTimer(call); return; }
        lastState = st; lastSpeaker = spk; lastMuted = mute; lastKeypad = keypad;
        col.removeAllViews();
        String name = who(this, call);
        boolean incoming = st == Call.STATE_RINGING;
        // remembered for the page after the call
        afterName = name;
        try { android.net.Uri hd = call.getDetails().getHandle(); afterNumber = hd == null ? "" : hd.getSchemeSpecificPart(); } catch (Exception x) { afterNumber = ""; }
        afterOutgoing = call.getDetails().getCallDirection() == Call.Details.DIRECTION_OUTGOING;
        long connected = call.getDetails().getConnectTimeMillis();
        afterTalked = connected > 0 ? System.currentTimeMillis() - connected : 0;
        if (st == Call.STATE_ACTIVE) earOn(); else earOff();   // even on the speaker: a cheek must never press Hang up

        TextView status = Ui.centered(Ui.text(this, t, statusLine(call, st), 20, t.sepia, Theme.regular));
        status.setTag("status");
        TextView big = Ui.wholeWords(Ui.centered(Ui.text(this, t, name, 44, t.ink, Theme.semi)), 20);
        big.setMaxLines(3);
        col.addView(Ui.centered(Ui.text(this, t, incoming ? "Calling you" : "", 20, t.sage, Theme.regular)));
        col.addView(big, Ui.wide(t.sdp(8)));
        col.addView(status, Ui.wide(t.sdp(8)));
        col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));

        if (incoming) {
            TextView answer = Ui.primary(this, t, "Answer", v -> InCall.answer(call));
            answer.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(26));
            answer.setMinHeight(Math.round(t.dp(104) * grow()));
            GradientDrawable g = new GradientDrawable(); g.setCornerRadius(t.sdp(20)); g.setColor(t.night ? 0xff6fae86 : 0xff3f7a55);
            answer.setBackground(g); answer.setTextColor(0xfff6f1e2);
            answer.setContentDescription("Answer the call from " + name);
            col.addView(answer, Ui.wide());
            TextView no = Ui.button(this, t, "Not now", v -> InCall.decline(call));
            no.setMinHeight(Math.round(t.dp(72) * grow()));
            no.setContentDescription("Don't answer");
            col.addView(no, Ui.wide(t.sdp(16)));
            return;
        }

        if (st == Call.STATE_SELECT_PHONE_ACCOUNT) {      // two SIMs and "ask every time": the person picks one here
            java.util.List<android.telecom.PhoneAccountHandle> sims = sims(call);
            android.telecom.TelecomManager tm = getSystemService(android.telecom.TelecomManager.class);
            for (android.telecom.PhoneAccountHandle h : sims) {
                CharSequence label = null;
                try { label = tm.getPhoneAccount(h).getLabel(); } catch (Exception x) { Problems.note("CallActivity.render", x); }
                col.addView(Ui.primary(this, t, "Call with " + (label == null ? "this SIM" : label), v -> call.phoneAccountSelected(h, false)), Ui.wide(t.sdp(10)));
            }
        }
        if (st == Call.STATE_HOLDING) col.addView(Ui.primary(this, t, "Take off hold", v -> call.unhold()), Ui.wide(t.sdp(10)));
        if (keypad) col.addView(keypadView(call), Ui.wide(t.sdp(8)));
        else {
            TextView speaker = toggle("Speaker", spk, v -> InCall.speakerOn(!InCall.speaker()));
            TextView muteB = toggle("Mute", mute, v -> InCall.muteOn(!InCall.muted()));
            col.addView(t.large() ? stack(speaker, muteB) : Ui.pair(this, t, speaker, muteB), Ui.wide());
            // quieter and louder, with how loud it is now (the phone's own side buttons do the same)
            android.media.AudioManager am = getSystemService(android.media.AudioManager.class);
            TextView level = Ui.centered(Ui.text(this, t, loudness(am), 17, t.sepia, Theme.regular));
            TextView softer = Ui.button(this, t, "Quieter", v -> { VolumeCard.step(this, am, false); level.setText(loudness(am)); });
            TextView louder = Ui.button(this, t, "Louder", v -> { VolumeCard.step(this, am, true); level.setText(loudness(am)); });
            Steady.repeatable(softer); Steady.repeatable(louder);
            softer.setContentDescription("Make the other person quieter"); louder.setContentDescription("Make the other person louder");
            col.addView(Ui.sideBySide(this, t, softer, louder), Ui.wide(t.sdp(12)));
            col.addView(level, Ui.wide(t.dp(4)));
            TextView kp = Ui.button(this, t, "Keypad", v -> { keypad = true; render(); });
            kp.setContentDescription("Show the number keys, for menus that say press 1");
            col.addView(kp, Ui.wide(t.sdp(12)));
        }
        TextView end = Ui.primary(this, t, st == Call.STATE_DIALING || st == Call.STATE_CONNECTING ? "Stop calling" : "Hang up", v -> InCall.hangUp(call));
        end.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(24));
        end.setMinHeight(Math.round(t.dp(96) * grow()));
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(t.sdp(20)); g.setColor(t.night ? 0xffc96a55 : 0xff9c3b2e);
        end.setBackground(g); end.setTextColor(0xfff6f1e2);
        col.addView(end, Ui.wide(t.sdp(20)));
    }

    @SuppressWarnings("deprecation")
    private static java.util.List<android.telecom.PhoneAccountHandle> sims(Call call) {
        for (android.os.Bundle b : new android.os.Bundle[]{call.getDetails().getIntentExtras(), call.getDetails().getExtras()}) {
            if (b == null) continue;
            java.util.ArrayList<android.telecom.PhoneAccountHandle> l = b.getParcelableArrayList(Call.AVAILABLE_PHONE_ACCOUNTS);
            if (l != null && !l.isEmpty()) return l;
        }
        return new java.util.ArrayList<>();
    }

    /** "Loudness 4 of 7", from the call's own volume. */
    private static String loudness(android.media.AudioManager am) {
        if (am == null) return "";
        int s = android.media.AudioManager.STREAM_VOICE_CALL;
        return "Loudness " + am.getStreamVolume(s) + " of " + am.getStreamMaxVolume(s);
    }

    private float grow() { return 1 + (t.scale - 1) * .35f; }

    private LinearLayout stack(View a, View b) { LinearLayout l = Ui.column(this); l.addView(a, Ui.wide()); l.addView(b, Ui.wide(t.dp(10))); return l; }

    /** A big button that's filled when on ("Speaker" on = filled sage). */
    private TextView toggle(String label, boolean on, Steady.Action a) {
        TextView b = Ui.button(this, t, label, a);
        b.setMinHeight(Math.round(t.dp(80) * grow()));
        if (on) {
            GradientDrawable g = new GradientDrawable(); g.setCornerRadius(t.sdp(14)); g.setColor(t.sage);
            b.setBackground(g); b.setTextColor(t.night ? 0xff1e2650 : 0xfff3ecda);
        }
        b.setContentDescription(label + (on ? ", on" : ", off"));
        return b;
    }

    private String statusLine(Call call, int st) {
        switch (st) {
            case Call.STATE_RINGING: return "";
            case Call.STATE_DIALING: case Call.STATE_CONNECTING: case Call.STATE_NEW: case Call.STATE_SELECT_PHONE_ACCOUNT: return "Calling…";
            case Call.STATE_HOLDING: return "On hold";
            case Call.STATE_DISCONNECTING: case Call.STATE_DISCONNECTED: return "Call ended";
            case Call.STATE_ACTIVE: return elapsed(call);
            default: return "";
        }
    }

    private static String elapsed(Call call) {
        long start = call.getDetails().getConnectTimeMillis();
        if (start <= 0) return "";
        long s = Math.max(0, (System.currentTimeMillis() - start) / 1000);
        long m = s / 60;
        return m == 0 ? (s == 1 ? "1 second" : s + " seconds") : m == 1 ? "1 minute" : m + " minutes";
    }

    // ------------------------------------------------------------------ after the call
    private String afterName, afterNumber = ""; private boolean afterOutgoing, afterShown; private long afterTalked;

    /** "Talked for 4 minutes", in words. Pure, for tests/Checks.java. */
    static String talked(long ms) {
        long s = Math.max(0, ms / 1000), m = Math.round(s / 60.0);
        if (s < 60) return s <= 1 ? "Talked for a moment" : "Talked for " + s + " seconds";   // (never "1 seconds")
        return m == 1 ? "Talked for 1 minute" : "Talked for " + m + " minutes";
    }

    /** The page after a call: who it was, how long, Call again and Home. It stays until one of them is pressed. */
    private void showAfter() {
        if (afterShown) return;
        afterShown = true; lastState = -1;
        col.removeAllViews();
        col.addView(Ui.centered(Ui.text(this, t, "Call ended", 20, t.sage, Theme.regular)));
        TextView big = Ui.wholeWords(Ui.centered(Ui.text(this, t, afterName, 44, t.ink, Theme.semi)), 20);
        big.setMaxLines(3);
        col.addView(big, Ui.wide(t.sdp(8)));
        col.addView(Ui.centered(Ui.text(this, t, afterTalked > 0 ? talked(afterTalked) : "No answer", 20, t.sepia, Theme.regular)), Ui.wide(t.sdp(8)));
        col.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        if (!afterNumber.isEmpty()) {
            TextView again = Ui.primary(this, t, "Call again", v -> { String n = afterNumber; afterName = null; Missed.callBack(this, n); });
            again.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(24));
            again.setMinHeight(Math.round(t.dp(96) * grow()));
            again.setContentDescription("Call " + afterName + " again");
            col.addView(again, Ui.wide());
        }
        TextView home = Ui.button(this, t, "Home", v -> { afterName = null; LockActivity.show(this); finish(); overridePendingTransition(0, 0); });
        home.setMinHeight(Math.round(t.dp(80) * grow()));
        col.addView(home, Ui.wide(t.sdp(16)));
    }

    private void updateTimer(Call call) {
        View v = col.findViewWithTag("status");
        if (v instanceof TextView && InCall.state(call) == Call.STATE_ACTIVE) ((TextView) v).setText(elapsed(call));
        long start = call.getDetails().getConnectTimeMillis();
        if (start > 0) afterTalked = System.currentTimeMillis() - start;
    }

    /** Big number keys for "press 1 for…", with what's been pressed above them. */
    private View keypadView(Call call) {
        LinearLayout box = Ui.column(this);
        TextView shown = Ui.centered(Ui.text(this, t, digits, 30, t.ink, Theme.regular));
        shown.setMinHeight(t.sdp(40));
        box.addView(shown, Ui.wide());
        android.widget.GridLayout g = new android.widget.GridLayout(this); g.setColumnCount(3);
        int cell = Math.min((getResources().getDisplayMetrics().widthPixels - t.dp(70)) / 3, Math.round(t.dp(100) * grow()));
        for (String k : new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"}) {
            TextView b = Ui.button(this, t, k, v -> {
                call.playDtmfTone(k.charAt(0)); h.postDelayed(call::stopDtmfTone, 200);
                digits += k; shown.setText(digits);
            });
            Steady.repeatable(b);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(28));
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams(); lp.width = cell; lp.height = Math.round(cell * .72f);
            lp.setMargins(t.dp(5), t.dp(5), t.dp(5), t.dp(5));
            g.addView(b, lp);
        }
        LinearLayout.LayoutParams gp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); gp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(g, gp);
        TextView hide = Ui.button(this, t, "Hide the keypad", v -> { keypad = false; render(); });
        box.addView(hide, Ui.wide(t.sdp(10)));
        return box;
    }
}
