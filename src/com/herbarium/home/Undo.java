package com.herbarium.home;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * One step back after "Done" or "Not now" on Caretaken Home. The card shrinks to one line, the name and an Undo
 * button, and stays until the person does something else (leaves Home, or puts another card away). No timer.
 *
 * Both kinds of card are put away by writing a key into a JSON object kept in prefs: "missedAside" (number → when)
 * and "msgsDone" (thread → newest date). Undo puts back exactly what was there before, or takes the key out.
 */
final class Undo {
    private Undo() {}

    static final String CALLS = "missedAside", TEXTS = "msgsDone";

    static final class Last {
        final String pref, key, label; final Long prev;
        Last(String pref, String key, Long prev, String label) { this.pref = pref; this.key = key; this.prev = prev; this.label = label; }
    }

    /** What the last Done or Not now on Home put away; null when there is nothing to undo. */
    static Last last;

    /** Remember the value under `key` before a card is put away. Call it just before Missed.aside or HomePages.putAway. */
    static void before(Context c, String pref, String key, String label) {
        last = new Last(pref, key, get(Theme.prefs(c).getString(pref, "{}"), key), label);
    }

    /** The person did something else: the chance to undo is gone. */
    static void forget() { last = null; }

    /** Put the card back. */
    static void undo(Context c) {
        Last l = last; last = null;
        if (l == null) return;
        Theme.prefs(c).edit().putString(l.pref, restore(Theme.prefs(c).getString(l.pref, "{}"), l.key, l.prev)).apply();
        if (CALLS.equals(l.pref)) Missed.notifyWaiting(c);
        c.sendBroadcast(new Intent(Missed.CHANGED).setPackage(c.getPackageName()));
    }

    // ---- reading and writing the JSON kept in prefs

    static Long get(String json, String key) {
        try { JSONObject o = new JSONObject(json); return o.has(key) ? o.getLong(key) : null; } catch (Exception e) { return null; }
    }

    static String restore(String json, String key, Long prev) {
        java.util.Map<String, Long> m = new java.util.HashMap<>();
        try { JSONObject o = new JSONObject(json); for (java.util.Iterator<String> k = o.keys(); k.hasNext(); ) { String n = k.next(); m.put(n, o.getLong(n)); } }
        catch (Exception x) { Problems.note("Undo.restore", x); }
        return new JSONObject(restore(m, key, prev)).toString();
    }

    /** The rule itself (checked in tests/Checks.java): the key gets its old value back, or goes if it had none. */
    static java.util.Map<String, Long> restore(java.util.Map<String, Long> m, String key, Long prev) {
        if (prev == null) m.remove(key); else m.put(key, prev);
        return m;
    }

    // ---- the one line on Home

    /** "Done with Sam's call.  [Undo]", or null when there is nothing to undo. */
    static View bar(Activity a, Theme t, Runnable refresh) {
        Last l = last;
        if (l == null) return null;
        LinearLayout r = Ui.row(a);
        r.setPadding(t.dp(16), t.dp(6), t.dp(8), t.dp(6));
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(t.dp(14));
        g.setColor(0); g.setStroke(t.dp(1), (t.sepia & 0x00ffffff) | 0x66000000);
        r.setBackground(g);
        TextView said = Ui.text(a, t, "Done with " + l.label + ".", 17, t.sepia, Theme.italic);
        said.setMaxLines(2); Ui.wholeWords(said, 12);
        r.addView(said, Ui.weight());
        TextView back = Ui.button(a, t, "Undo", v -> { undo(a); refresh.run(); });
        back.setContentDescription("Undo: bring back " + l.label);
        Ui.wholeWords(back, 12);
        LinearLayout.LayoutParams bp = Ui.lp(android.view.ViewGroup.LayoutParams.WRAP_CONTENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.leftMargin = t.dp(10);
        r.addView(back, bp);
        return r;
    }
}
