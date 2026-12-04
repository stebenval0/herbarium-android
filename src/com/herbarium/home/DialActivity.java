package com.herbarium.home;

import android.app.Activity;
import android.net.Uri;
import android.os.Bundle;
import android.telecom.TelecomManager;
import android.telephony.PhoneNumberUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Herbarium's dial pad: opens for "Phone", and whenever anything asks to dial a number (tel: links, call-backs
 * without permission). Big keys, the number written out large, and one big Call button.
 */
public class DialActivity extends Activity {
    private Theme t;
    private final StringBuilder number = new StringBuilder();
    private TextView shown, msg, who;
    private final java.util.concurrent.ExecutorService lookups = java.util.concurrent.Executors.newSingleThreadExecutor();
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private int asked;     // which typed number the latest lookup is for (older answers are dropped)

    @Override protected void onDestroy() { lookups.shutdownNow(); super.onDestroy(); }

    /** The saved name for the number typed so far, looked up off the main thread. */
    private void lookUp(String n) {
        int mine = ++asked;
        if (n.replaceAll("[^0-9]", "").length() < 3) { who.setVisibility(android.view.View.GONE); return; }
        lookups.execute(() -> {
            String name = null;
            if (checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                Uri u = Uri.withAppendedPath(android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(n));
                try (android.database.Cursor c = getContentResolver().query(u, new String[]{android.provider.ContactsContract.PhoneLookup.DISPLAY_NAME}, null, null, null)) {
                    if (c != null && c.moveToFirst()) name = c.getString(0);
                } catch (Exception x) { Problems.note("DialActivity.lookUp", x); }
            }
            String found = name;
            ui.post(() -> {
                if (mine != asked || isFinishing()) return;
                who.setText(found == null ? "" : found);
                who.setVisibility(found == null || found.trim().isEmpty() ? android.view.View.GONE : android.view.View.VISIBLE);
            });
        });
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getAttributes().layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        t = Theme.get(this);
        if (getIntent().getBooleanExtra("emergency", false)) setShowWhenLocked(true);    // reachable from the lock screen, number already typed
        Uri data = getIntent().getData();
        if (data != null && "tel".equals(data.getScheme())) number.append(data.getSchemeSpecificPart().replaceAll("[^0-9+*#]", ""));

        Steady.Scroll sc = new Steady.Scroll(this, t);
        android.graphics.Bitmap paper = Paper.ready(this, getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels, t);
        sc.setBackground(paper != null ? new android.graphics.drawable.BitmapDrawable(getResources(), paper) : Paper.quick(t));
        LinearLayout col = Ui.column(this); col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(t.side(22), t.dp(54), t.side(22), t.dp(40));
        sc.addView(col, Ui.wide());

        if (!t.large()) col.addView(Ui.centered(Ui.caps(this, t, "Phone", 26, t.ink)));   // big text: room for the keys and Call instead
        shown = Ui.centered(Ui.text(this, t, "", 36, t.ink, Theme.regular));
        shown.setMinHeight(t.dp(56)); shown.setMaxLines(1);   // (not setSingleLine: that stops the text from shrinking to fit)
        shown.setAutoSizeTextTypeUniformWithConfiguration(16, Math.round(t.sp(36)), 1, TypedValue.COMPLEX_UNIT_SP);
        col.addView(shown, Ui.wide(t.dp(14)));
        // whose number it is, when it's someone saved (nothing for unknown numbers, and no offer to save them)
        who = Ui.centered(Ui.text(this, t, "", 20, t.sage, Theme.italic));
        who.setMaxLines(1); who.setEllipsize(android.text.TextUtils.TruncateAt.END); who.setVisibility(android.view.View.GONE);
        col.addView(who, Ui.wide());
        msg = Ui.centered(Ui.text(this, t, "", 16, t.ochre, Theme.regular));
        col.addView(msg, Ui.wide());

        android.widget.GridLayout g = new android.widget.GridLayout(this); g.setColumnCount(3);
        float grow = 1 + (t.scale - 1) * .3f;
        // three keys and their margins always fit the width (the screen's padding is 22 dp each side, each key 5 dp each side)
        int cell = Math.min((getResources().getDisplayMetrics().widthPixels - t.dp(44) - t.dp(30)) / 3, Math.round(t.dp(100) * grow));
        for (String k : new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9", "*", "0", "#"}) {
            TextView key = Ui.button(this, t, k, v -> { if (number.length() < 20) number.append(k); show(); });
            Steady.repeatable(key);
            key.setPadding(0, 0, 0, 0); key.setMinHeight(0); key.setMinimumHeight(0);
            key.setTextSize(TypedValue.COMPLEX_UNIT_PX, Math.min(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, t.btn(30), getResources().getDisplayMetrics()), cell * .74f * .6f));
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams(); lp.width = cell; lp.height = Math.round(cell * .74f);
            lp.setMargins(t.dp(5), t.dp(5), t.dp(5), t.dp(5));
            g.addView(key, lp);
        }
        LinearLayout.LayoutParams gp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); gp.gravity = Gravity.CENTER_HORIZONTAL; gp.topMargin = t.dp(10);
        col.addView(g, gp);

        TextView call = Ui.primary(this, t, "Call", v -> call());
        call.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(24));
        call.setMinHeight(Math.round(t.dp(92) * (1 + (t.scale - 1) * .35f)));
        col.addView(call, Ui.wide(t.sdp(16)));
        // Call is drawn as an outline until there is a number to call, filled once there is (a tap anyway still explains)
        callButton = call; callFilled = call.getBackground(); callFilledColor = call.getCurrentTextColor();
        TextView outline = Ui.button(this, t, "Call", v -> {}); callOutline = outline.getBackground(); callOutlineColor = outline.getCurrentTextColor();
        TextView del = Ui.button(this, t, "Delete", v -> { if (number.length() > 0) number.setLength(number.length() - 1); show(); });
        Steady.repeatable(del);
        TextView back = Ui.button(this, t, "‹ Back", v -> finish());
        col.addView(Ui.pair(this, t, del, back), Ui.wide(t.sdp(12)));
        if (!getIntent().getBooleanExtra("emergency", false))
            col.addView(Ui.button(this, t, "Voicemail", v -> { voicemail(this); finish(); }), Ui.wide(t.sdp(12)));

        setContentView(sc);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) { c.hide(WindowInsets.Type.statusBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
        getWindow().setNavigationBarColor(t.paper2);
        show();
    }

    private void show() {
        String n = number.toString();
        String pretty = n.length() >= 7 && n.matches("[0-9+]+") ? PhoneNumberUtils.formatNumber(n, "US") : n;
        shown.setText(n.isEmpty() ? "Type a number" : pretty == null ? n : pretty);
        shown.setTextColor(n.isEmpty() ? t.sepia : t.ink);
        shown.setContentDescription(n.isEmpty() ? "No number yet" : "Number: " + n.replaceAll("(.)", "$1 "));
        msg.setText(""); msg.setVisibility(android.view.View.GONE);
        if (callButton != null) {
            boolean ready = !n.isEmpty();
            callButton.setBackground(ready ? callFilled : callOutline);
            callButton.setTextColor(ready ? callFilledColor : callOutlineColor);
            callButton.setContentDescription(ready ? "Call " + n.replaceAll("(.)", "$1 ") : "Call: type a number first");
            // in an emergency the button says which number it rings
            callButton.setText(getIntent().getBooleanExtra("emergency", false) && ready && n.length() <= 4 ? "Call " + n : "Call");
        }
        lookUp(n);
    }
    private TextView callButton; private android.graphics.drawable.Drawable callFilled, callOutline; private int callFilledColor, callOutlineColor;

    /** Opened over the lock screen for an emergency and left without calling: Herbarium's lock face comes back, never Android's. */
    @Override public void finish() {
        super.finish();
        if (getIntent().getBooleanExtra("emergency", false)) LockActivity.show(this);
    }

    /** The local emergency number. */
    static String emergencyNumber(android.content.Context c) {
        android.telephony.TelephonyManager tm = c.getSystemService(android.telephony.TelephonyManager.class);
        String iso = tm == null ? "" : tm.getNetworkCountryIso();
        if (iso == null || iso.isEmpty()) iso = java.util.Locale.getDefault().getCountry();
        iso = iso.toLowerCase(java.util.Locale.ROOT);
        return iso.equals("us") || iso.equals("ca") || iso.isEmpty() ? "911" : iso.equals("gb") ? "999" : iso.equals("au") ? "000" : "112";
    }

    /** The dial pad with the emergency number typed in: one more tap (Call) rings it, so a pocket can't. */
    static void emergency(android.content.Context c) {
        try { c.startActivity(new android.content.Intent(c, DialActivity.class).setData(Uri.fromParts("tel", emergencyNumber(c), null)).putExtra("emergency", true).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); }
        catch (Exception x) { Problems.note("DialActivity.emergency", x); }
    }

    /** Ring the voicemail box. */
    static void voicemail(android.content.Context c) {
        try { c.getSystemService(TelecomManager.class).placeCall(Uri.fromParts("voicemail", "", null), new Bundle()); }
        catch (Exception e) { try { c.startActivity(new android.content.Intent(android.content.Intent.ACTION_CALL, Uri.fromParts("voicemail", "", null)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception x) { Problems.note("DialActivity.voicemail", x); } }
    }

    private void call() {
        String n = number.toString();
        if (n.isEmpty()) { msg.setText("Type the number first."); msg.setVisibility(android.view.View.VISIBLE); return; }
        // opened over the lock screen for an emergency: only emergency numbers, until the phone is opened
        android.app.KeyguardManager km = getSystemService(android.app.KeyguardManager.class);
        android.telephony.TelephonyManager tel = getSystemService(android.telephony.TelephonyManager.class);
        boolean emergency = false;
        try { emergency = tel != null && tel.isEmergencyNumber(n); } catch (Exception x) { Problems.note("DialActivity.call", x); }
        if (getIntent().getBooleanExtra("emergency", false) && km != null && km.isKeyguardLocked() && !emergency) {
            msg.setVisibility(android.view.View.VISIBLE); msg.setText("Open the phone first to call this number."); return;
        }
        try {
            getSystemService(TelecomManager.class).placeCall(Uri.fromParts("tel", n, null), new Bundle());
            finish();
        } catch (SecurityException e) {
            msg.setVisibility(android.view.View.VISIBLE); msg.setText("Herbarium may not place calls yet (Settings → Calls).");
        }
    }
}
