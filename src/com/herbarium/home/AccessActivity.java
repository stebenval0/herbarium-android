package com.herbarium.home;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.DateFormat;
import java.util.Date;

/** Accessibility: text size, steadier taps, contrast, day/night, and who may ring the phone. */
public class AccessActivity extends Activity {
    private Theme t;
    private int scrollY;
    private Steady.Scroll scroll;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setDecorFitsSystemWindows(false);
        // paper right up to the top edge, as everywhere else (without this the camera cut-out band shows black)
        getWindow().getAttributes().layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        page = getIntent().getStringExtra("page");        // straight to one page (the screenshot checks, or a link from elsewhere)
        arranging = getIntent().getStringExtra("chapter"); straightToChapter = arranging != null;   // "Arrange this chapter" on Home
        // (built in onResume, which always follows: once, not twice)
    }
    @Override protected void onResume() { super.onResume(); if (scroll == null) build(); else rebuild(); }   // back from elsewhere: same place, nothing flashes

    /** "✓ App guard": the tick is held to its first word, so it never ends a line on its own. */
    private static String mark(boolean ok, String what) { return (ok ? "✓" : "✗") + "\u00a0\u00a0" + what; }

    /** After a switch or button changed something: the same page drawn again in place, in the same scroll and at the same
     *  place (no blank frame, no jump to the top). The old page holds its height until the new one has filled in. */
    private void rebuild() {
        scrollY = scroll == null ? 0 : scroll.getScrollY();
        holdHeight = content == null ? 0 : content.getHeight();
        build();
    }
    private LinearLayout content;      // the page now showing (inside `scroll`)
    private LinearLayout pending;      // a rebuilt "Home and look" waiting for its list before it replaces the old one
    private int holdHeight;            // how tall the page was before a rebuild, kept until it has filled in again

    private static boolean within(View v, View outer) {
        for (android.view.ViewParent p = v.getParent(); p != null; p = p.getParent()) if (p == outer) return true;
        return v == outer;
    }

    /** Let the page take its own height again (after a rebuild, once anything loaded on a thread is in). */
    private void release() {
        if (content == null || holdHeight == 0) return;
        holdHeight = 0; content.setMinimumHeight(0);
    }

    private void build() {
        t = Theme.get(this);
        SharedPreferences p = Theme.prefs(this);
        int W = getResources().getDisplayMetrics().widthPixels, H = getResources().getDisplayMetrics().heightPixels;
        boolean fresh = scroll == null;
        if (fresh) scroll = new Steady.Scroll(this, t);           // one scroll for the life of the screen: only its page changes
        Bitmap paper = Paper.ready(this, W, H, t);
        scroll.setBackground(paper != null ? new BitmapDrawable(getResources(), paper) : Paper.quick(t));
        LinearLayout col = Ui.column(this);
        col.setPadding(t.side(24), t.dp(48), t.side(24), t.dp(80));
        if (holdHeight > 0) col.setMinimumHeight(holdHeight);
        else if (!fresh) {        // a different page (not the same one again): it fades in rather than snapping
            col.setAlpha(0f); col.animate().alpha(1f).setDuration(Motion.ms(this, 160)).start();
        }
        // "Home and look" fills in from a thread: after a change there, the old page stays up until the new one is whole
        // (swapping at once showed one blank frame)
        if (holdHeight > 0 && LOOK.equals(page) && content != null) pending = col;
        else { pending = null; scroll.removeAllViews(); scroll.addView(col, Ui.wide()); }
        content = col;

        if (Care.settingsLocked(this)) { gate(col); finishBuild(); return; }
        col.addView(Ui.centered(Ui.caps(this, t, "Settings", 30, t.ink)));
        col.addView(Ui.centered(Ui.text(this, t, "✦ ✦ ✦", 14, t.gold, Theme.regular)), Ui.wide(t.sdp(6)));
        TextView back = Ui.button(this, t, "‹ Back", v -> onBackPressed());
        LinearLayout.LayoutParams bp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); bp.gravity = Gravity.CENTER_HORIZONTAL; bp.topMargin = t.sdp(10);
        col.addView(back, bp);

        // [onboarding] anything the phone still needs from setup, one tap away
        int unfinished = SetupActivity.unfinished(this);
        if (unfinished > 0) {
            TextView finish = Ui.primary(this, t, "Finish setting up (" + Summary.number(unfinished) + " left)", v -> startActivity(new Intent(this, SetupActivity.class).putExtra("list", true)));
            col.addView(finish, Ui.wide(t.sdp(16)));
        }

        // calls only: the phone keeps its own home screen, phone and texts apps; Herbarium only decides who may ring
        if (Care.callsOnly(this)) {
            col.addView(Ui.text(this, t, "This phone keeps its own start screen, phone and texts. Herbarium only decides who may ring, and keeps the ringer loud.", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(16)));
            callsSection(col, p);
            col.addView(Ui.heading(this, t, "For helpers"));
            pinSection(col);
            if (!getSystemService(android.app.NotificationManager.class).isNotificationPolicyAccessGranted())
                col.addView(Ui.button(this, t, "Let Herbarium keep the ringer on", v -> startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))), Ui.wide(t.sdp(10)));
            // the texts the phone's Messages app keeps out of sight (numbers not in the contacts)
            col.addView(Ui.heading(this, t, "Messages"));
            col.addView(Ui.text(this, t, "His Messages app shows only people in the contacts. Every text, including the hidden ones, can be read here.", 17, t.sepia, Theme.regular));
            if (checkSelfPermission(Manifest.permission.READ_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED)
                col.addView(Ui.button(this, t, "See all messages", v -> startActivity(new Intent(this, MessagesActivity.class).putExtra("helper", true))), Ui.wide(t.sdp(10)));
            else col.addView(Ui.button(this, t, "Let Herbarium read texts", v -> requestPermissions(new String[]{Manifest.permission.READ_SMS}, 6)), Ui.wide(t.sdp(10)));
            // the evening report to a helper
            col.addView(Ui.heading(this, t, "Report"));
            String to = Report.to(this);
            col.addView(Ui.text(this, t, to.isEmpty() ? "No report is sent. Type a number to get a text every Friday at 6 pm saying how many spam calls and texts were blocked."
                    : "Every Friday at 6 pm, " + to + " gets a text saying how many spam calls and texts were blocked that week (only when there were some). "
                    + "When a new number is saved in the contacts, " + to + " gets a text at once, to check it isn't a scam.", 17, t.sepia, Theme.regular));
            EditText rn = field("Number for the report", InputType.TYPE_CLASS_PHONE);
            rn.setText(to);
            col.addView(rn, Ui.wide(t.sdp(8)));
            col.addView(Ui.button(this, t, "Save the number", v -> { Report.setTo(this, rn.getText().toString()); rebuild(); }), Ui.wide(t.sdp(8)));
            herbariumSection(col);
            finishBuild();
            return;
        }

        if (page == null) { index(col); finishBuild(); return; }
        TextView title = Ui.centered(Ui.caps(this, t, page, 26, t.sage));
        col.addView(title, Ui.wide(t.sdp(18)));
        switch (page) {
            case TEXT: textPage(col, p); break;
            case LOOK: lookPage(col, p); break;
            case CALLS: callsSection(col, p); break;
            case MESSAGES: messagesPage(col, p); break;
            case PEOPLE: peoplePage(col); break;
            case CARE: carePage(col, p); break;
            case NOTES: notesPage(col, p); break;
            case PROTECTION: protectionPage(col, p); break;
            case COMPUTER: computerPage(col); break;
            default: herbariumSection(col);
        }
        finishBuild();
    }

    // ---------------- the pages (the first page is a short list of sentences, each opening one of these)

    static final String LOOK = "Home and look";
    static final String TEXT = "Text, touch and typing", CALLS = "Calls", MESSAGES = "Messages", PEOPLE = "People", CARE = "Caretaken",
            NOTES = "Notifications and lock screen", PROTECTION = "Protection", COMPUTER = "The computer", ABOUT = "Updates and help";
    private String page;

    @Override public void onBackPressed() {
        lastChange = null; moving = null;
        if (arranging != null && !straightToChapter) { arranging = null; scrollY = 0; holdHeight = 0; build(); }
        else if (page != null && !Care.callsOnly(this) && !straightToChapter) { page = null; scrollY = 0; holdHeight = 0; build(); }
        else super.onBackPressed();
    }

    private void open(String which) { page = which; scrollY = 0; holdHeight = 0; build(); }

    /** The first page: one row per part of the phone. Under each, how it stands now, or why it can't act yet. */
    private void index(LinearLayout col) {
        RoleManager rm = getSystemService(RoleManager.class);
        boolean contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        boolean dialer = rm != null && rm.isRoleHeld(RoleManager.ROLE_DIALER), screens = rm != null && rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING);
        row(col, TEXT, "Text at " + Math.round(t.scale * 100) + "%" + (t.steady ? ", steadier taps" : "") + (Keys.isDefault(this) ? ", Herbarium's keyboard" : "") + ".", null);
        int onHome = Apps.favourites(this).size();
        row(col, LOOK, (Apps.arranged(this) ? "Arranged your way" : "Chapters as Herbarium sorted them")
                + (onHome == 0 ? "" : onHome == 1 ? ", one app on Home" : ", " + Summary.number(onHome) + " apps on Home") + ".", null);
        if (Device.calls(this)) row(col, CALLS, dialer ? "Calls come in on Herbarium's screen; " + (Calls.screening(this) ? "only people you know ring." : "everyone rings.") : null,
                dialer || screens ? null : "Herbarium isn't handling calls yet. Open this to switch it on.");
        if (Device.texts(this)) row(col, MESSAGES, Texts.isDefault(this) ? "Herbarium keeps the texts, sorted." : null, Texts.isDefault(this) ? null : "Another app keeps the texts.");
        row(col, PEOPLE, contacts ? "Add someone, or change a name or number." : null, contacts ? null : "Herbarium can't see the contacts yet (Calls page).");
        row(col, CARE, Care.on(this) ? "On. " + (Care.hasPin(this) ? "Settings are kept for helpers." : "No helper PIN yet.") : "Off. For a phone someone else looks after.",
                Care.on(this) && !Care.hasPin(this) ? "Choose a helper PIN." : null);
        row(col, NOTES, Notes.enabled(this) ? "Herbarium holds the notifications and sums them up." : null, Notes.enabled(this) ? null : "Herbarium can't see notifications yet.");
        boolean guardOn = State.guardOn(this), adminOn = State.adminOn(this), vpnOk = android.net.VpnService.prepare(this) == null;
        row(col, PROTECTION, State.token(this).isEmpty() ? "Not paired with a computer." : (guardOn && adminOn && vpnOk ? "Guard, filter and lock are on." : null),
                !State.token(this).isEmpty() && !(guardOn && adminOn && vpnOk) ? "Part of the protection is off." : null);
        if (!Care.on(this)) {
            org.json.JSONObject pc = Link.computer(this);
            long seen = Link.lastSeen(this);
            row(col, COMPUTER, Link.paired(this) ? (seen == 0 ? "Paired; not in touch yet." : "In touch with " + (pc == null ? "the computer" : pc.optString("name", "the computer")) + " " + ago(seen) + ".") : null,
                    Link.paired(this) ? null : "Not paired. Plug the phone into the computer and run herbarium-link-pair there.");
        }
        int problems = Problems.count();
        row(col, ABOUT, "Version " + version() + (problems == 0 ? "." : ". " + Summary.capital(Summary.count(problems, "problem")) + " noticed."), null);
    }

    private static String ago(long at) {
        long m = (System.currentTimeMillis() - at) / 60000;
        return m < 1 ? "just now" : m < 60 ? m + " min ago" : m < 1440 ? (m / 60) + " h ago" : "days ago";
    }

    /** The computer this phone is linked with: how it stands, its remote mode, the clipboard, unpairing. */
    private void computerPage(LinearLayout col) {
        if (!Link.paired(this)) {
            col.addView(Ui.text(this, t, "The phone and the computer can work as one: the computer shows the phone's letters and calls to return, "
                    + "sends texts through the phone, and the two share a clipboard and files. To pair, plug the phone into the computer and run herbarium-link-pair there.", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(10)));
            return;
        }
        org.json.JSONObject pc = Link.computer(this);
        long seen = Link.lastSeen(this);
        String name = pc == null ? "the computer" : pc.optString("name", "the computer");
        col.addView(Ui.text(this, t, seen == 0 ? "Paired, but not in touch yet. The computer must be on and on the same Wi-Fi (or the phone plugged into it)."
                : "In touch with " + name + ", " + ago(seen) + ".", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(10)));
        TextView msg = Ui.text(this, t, "", 16, t.sage, Theme.regular);
        col.addView(Ui.primary(this, t, "Send the clipboard to the computer", v -> { msg.setText("Sending…"); Link.sendClipboard(this, () -> runOnUiThread(() -> msg.setText(Theme.prefs(this).getBoolean("linkLastOk", false) ? "Sent." : "The computer couldn't be reached."))); }), Ui.wide(t.sdp(12)));
        col.addView(msg, Ui.wide(t.sdp(4)));
        col.addView(Ui.text(this, t, "To send a picture or a file, share it and choose \u201cThe computer\u201d. It lands in Downloads, under From the phone.", 16, t.sepia, Theme.italic), Ui.wide(t.sdp(8)));
        boolean remote = pc != null && pc.optBoolean("remote");
        col.addView(Ui.toggle(this, t, "Remote mode", "Keeps the computer awake and reachable from Claude on the phone. " + (remote ? "On." : "Off."), remote,
                v -> { msg.setText("Asking the computer…"); Link.ask(this, remote ? "remote-off" : "remote-on", this::rebuild); }), Ui.wide(t.sdp(14)));
        col.addView(Ui.button(this, t, "Lock the computer", v -> { msg.setText("Asking the computer…"); Link.ask(this, "lock", () -> msg.setText("Asked.")); }), Ui.wide(t.sdp(10)));
        col.addView(Ui.confirming(this, t, "Unpair", "Stop working with the computer? Pairing again needs the cable.", "Stay paired", "Unpair", () -> { Link.unpair(this); rebuild(); }), Ui.wide(t.sdp(22)));
    }

    private String version() { try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { return "?"; } }

    /** One row of the first page: the name, and a line saying how it is (sepia) or what it needs (ochre). */
    private void row(LinearLayout col, String name, String state, String needs) {
        LinearLayout r = card();
        r.addView(Ui.wholeWords(Ui.text(this, t, name, 21, t.ink, Theme.semi), 14));
        String line = needs != null ? needs : state;
        if (line != null) r.addView(Ui.text(this, t, line, 16, needs != null ? t.ochre : t.sepia, Theme.regular), Ui.wide(t.sdp(4)));
        r.setContentDescription(name + (line == null ? "" : ". " + line));
        Steady.tap(r, t, v -> open(name));
        col.addView(r, Ui.wide(t.sdp(12)));
    }

    // ---------------- Home and look: the chapters arranged, apps kept on Home, the plates, the line under the clock, motion

    private String arranging;            // the chapter being arranged (null: the Home and look page itself)
    private boolean straightToChapter;   // opened from a chapter on Home: Back goes straight back there
    private String moving;               // the app whose "Move to…" list is open
    private String[] lastChange;         // {what happened, app key, chapter it came from or "" for hidden}: one step back, no timer

    private void lookPage(LinearLayout col, SharedPreferences p) {
        LinearLayout list = Ui.column(this);
        list.addView(Ui.text(this, t, "Looking at the apps…", 16, t.sepia, Theme.italic), Ui.wide(t.sdp(14)));
        final String which = arranging;
        new Thread(() -> {
            java.util.List<Apps.App> all = Apps.all(this);
            Apps.forgetGone(this, all);
            java.util.List<Apps.Chapter> chs = Apps.chapters(this, all);
            java.util.Map<String, android.content.pm.ShortcutInfo> kept = Daily.kept(this, Apps.favourites(this));
            java.util.Map<String, java.util.List<android.content.pm.ShortcutInfo>> shortcuts = new java.util.HashMap<>();
            if (which != null) for (Apps.Chapter c : chs) if (c.name.equals(which)) for (Apps.App a : c.apps)
                if (!Apps.SELF.equals(a.pkg)) { java.util.List<android.content.pm.ShortcutInfo> l = Daily.shortcuts(this, a.pkg, 4); if (!l.isEmpty()) shortcuts.put(a.key(), l); }
            runOnUiThread(() -> {
                if (isFinishing() || !LOOK.equals(page) || !java.util.Objects.equals(which, arranging)) return;
                list.removeAllViews();
                if (which != null) fillChapter(list, which, all, chs, shortcuts); else fillLook(list, p, all, chs, kept);
                if (pending != null && pending.getParent() == null && within(list, pending)) { scroll.removeAllViews(); scroll.addView(pending, Ui.wide()); pending = null; }
                else if (holdHeight == 0) { list.setAlpha(0f); list.animate().alpha(1f).setDuration(Motion.ms(this, 160)).start(); }   // first time: it fades in
                restoreScroll(true);
            });
        }, "look").start();
        if (arranging == null) { col.addView(list, Ui.wide()); return; }
        col.addView(Ui.centered(Ui.caps(this, t, arranging, 22, t.ink)), Ui.wide(t.sdp(4)));
        col.addView(list, Ui.wide());
    }

    private void fillLook(LinearLayout col, SharedPreferences p, java.util.List<Apps.App> all, java.util.List<Apps.Chapter> chs, java.util.Map<String, android.content.pm.ShortcutInfo> kept) {
        java.util.Map<String, Apps.App> byKey = new java.util.HashMap<>();
        for (Apps.App a : all) byKey.put(a.key(), a);
        if (Care.on(this)) col.addView(Ui.text(this, t, "Caretaken Home stays as it is. The chapters, plates and apps on Home are used if Caretaken is turned off; the line under the clock and calmer motion apply now.", 16, t.sepia, Theme.italic), Ui.wide(t.sdp(8)));

        col.addView(Ui.heading(this, t, "On Home"));
        java.util.List<String> favs = Apps.favourites(this);
        int shown = 0;
        for (String k : favs) {
            Apps.App a = byKey.get(k);
            android.content.pm.ShortcutInfo sc = kept.get(k);
            if (a == null && sc == null && !k.startsWith(Daily.SHORTCUT)) continue;
            shown++;
            LinearLayout r = card();
            String name = a != null ? a.label : sc != null ? Daily.homeLabel(this, sc) : Daily.label(this, Daily.pkgOf(k)) + ": a shortcut it no longer offers";   // (or Clausus is holding it back)
            r.addView(Ui.wholeWords(Ui.text(this, t, name, 20, t.ink, Theme.semi), 14));
            r.addView(Ui.button(this, t, "Take off Home", v -> { Apps.setFavourites(this, Apps.toggle(Apps.favourites(this), k, Apps.MOST_ON_HOME)); rebuild(); }), Ui.wide(t.sdp(8)));
            col.addView(r, Ui.wide(t.sdp(10)));
        }
        col.addView(Ui.text(this, t, shown == 0 ? "Up to four apps (or an app's own shortcut, like directions home) can sit under the clock, one tap each. Open a chapter below and choose \u201cKeep on Home\u201d."
                : "Up to four. To add one, open its chapter below and choose \u201cKeep on Home\u201d.", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(10)));
        // the apps opened most lately (counted on the phone, never sent anywhere)
        java.util.List<String> often = new java.util.ArrayList<>();
        for (String k : Daily.often(this, favs, 6)) if (byKey.containsKey(k) && often.size() < 3) often.add(k);
        if (!often.isEmpty() && favs.size() < Apps.MOST_ON_HOME) {
            col.addView(Ui.body(this, t, "Opened often lately", 20), Ui.wide(t.sdp(14)));
            for (String k : often) {
                Apps.App a = byKey.get(k);
                LinearLayout r = card();
                r.addView(Ui.wholeWords(Ui.text(this, t, a.label, 20, t.ink, Theme.semi), 14));
                r.addView(Ui.button(this, t, "Keep on Home", v -> { Apps.setFavourites(this, Apps.toggle(Apps.favourites(this), k, Apps.MOST_ON_HOME)); rebuild(); }), Ui.wide(t.sdp(8)));
                col.addView(r, Ui.wide(t.sdp(8)));
            }
        }

        col.addView(Ui.heading(this, t, "Chapters"));
        col.addView(Ui.text(this, t, "Open a chapter to move its apps to another one, hide them, or keep them on Home.", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(6)));
        for (Apps.Chapter c : chs) {
            LinearLayout r = card();
            r.addView(Ui.wholeWords(Ui.text(this, t, c.name, 21, t.ink, Theme.semi), 14));
            r.addView(Ui.text(this, t, Summary.capital(Summary.count(c.apps.size(), "app")), 16, t.sepia, Theme.regular), Ui.wide(t.sdp(4)));
            r.setContentDescription(c.name + ", " + c.apps.size() + " apps. Arrange.");
            Steady.tap(r, t, v -> { arranging = c.name; moving = null; lastChange = null; scrollY = 0; holdHeight = 0; build(); });
            col.addView(r, Ui.wide(t.sdp(10)));
        }

        java.util.List<String> hidden = new java.util.ArrayList<>(Apps.hidden(this));
        java.util.List<Apps.App> hiddenApps = new java.util.ArrayList<>();
        for (String k : hidden) if (byKey.containsKey(k)) hiddenApps.add(byKey.get(k));
        if (!hiddenApps.isEmpty()) {
            col.addView(Ui.heading(this, t, "Hidden"));
            col.addView(Ui.text(this, t, "Kept off the chapters. They are still on the phone, and \u201cFind an app\u201d still finds them.", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(6)));
            hiddenApps.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
            for (Apps.App a : hiddenApps) {
                LinearLayout r = card();
                r.addView(Ui.wholeWords(Ui.text(this, t, a.label, 20, t.ink, Theme.semi), 14));
                r.addView(Ui.button(this, t, "Show again", v -> { Apps.hide(this, a.key(), false); rebuild(); }), Ui.wide(t.sdp(8)));
                col.addView(r, Ui.wide(t.sdp(10)));
            }
        }

        col.addView(Ui.heading(this, t, "Plates"));
        boolean fixed = p.getBoolean("platesFixed", false);
        col.addView(Ui.text(this, t, fixed ? "Each chapter keeps the same flower and stars all year, so its picture is always the one you know."
                : "The flowers change with the seasons, and the stars with the days.", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(6)));
        col.addView(choices(new String[][]{{"seasons", "With the seasons"}, {"fixed", "Same all year"}}, fixed ? "fixed" : "seasons",
                o -> Engraving.fix(this, "fixed".equals(o))), Ui.wide(t.sdp(10)));

        col.addView(Ui.heading(this, t, "Under the clock"));
        java.util.Calendar d = java.util.Calendar.getInstance();
        String day = new java.text.DateFormatSymbols(java.util.Locale.US).getWeekdays()[d.get(java.util.Calendar.DAY_OF_WEEK)];
        boolean words = "words".equals(p.getString("dateLine", "date"));
        col.addView(Ui.text(this, t, words ? "The time in words, with the day: \u201c" + Clock.line(d.get(java.util.Calendar.HOUR_OF_DAY), d.get(java.util.Calendar.MINUTE), day) + "\u201d. When it won't fit on one line, it says less."
                : "The date: \u201c" + HomeActivity.longDate() + "\u201d.", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(6)));
        col.addView(choices(new String[][]{{"date", "The date"}, {"words", "The time in words"}}, words ? "words" : "date",
                o -> p.edit().putString("dateLine", o).apply()), Ui.wide(t.sdp(10)));

        col.addView(Ui.heading(this, t, "Your apps, in Herbarium"));
        col.addView(Ui.text(this, t, "The apps used every day, brought onto Herbarium's own pages. Apps Clausus is holding back never show."
                + (Care.on(this) ? " On a Caretaken phone each is off until a helper turns it on." : ""), 17, t.sepia, Theme.regular), Ui.wide(t.sdp(6)));
        boolean notes = Notes.enabled(this), home = Daily.canShortcut(this);
        Object[][] parts = {
                {Daily.MUSIC, "What's playing", "The song or programme playing in any app, with Pause and Next, on Home, the lock screen and the pull-down panel.", notes},
                {Daily.LIVE, "Live lines", "While directions, a ride or a timer is running, one line about it on Home.", notes},
                {Daily.SHORTCUTS, "Each app's shortcuts", "\u201cMore\u201d beside an app in its chapter: its own shortcuts, like directions home or a new chat.", home},
                {Daily.REPLY, "Answer messages here", "Reply to a message, or mark it read, from the summary without opening its app.", notes}};
        for (Object[] o : parts) {
            String part = (String) o[0]; boolean on = Daily.on(this, part), can = (Boolean) o[3];
            col.addView(Ui.toggle(this, t, (String) o[1], o[2] + (can ? "" : " (Needs " + (part.equals(Daily.SHORTCUTS) ? "Herbarium to be the phone's Home." : "Herbarium to read notifications: Notifications page.") + ")"), on,
                    v -> { Daily.set(this, part, !on); rebuild(); }), Ui.wide(t.sdp(10)));
        }

        col.addView(Ui.heading(this, t, "Motion"));
        boolean calm = Motion.calm(this);
        col.addView(Ui.toggle(this, t, "Calmer motion", "Pages and lists appear in place instead of sliding in.", calm,
                v -> { p.edit().putBoolean("calm", !calm).apply(); rebuild(); }));

        if (Apps.arranged(this)) {
            col.addView(Ui.heading(this, t, "Start again"));
            col.addView(Ui.confirming(this, t, "Put the chapters back as they were",
                    "Every app goes back to the chapter Herbarium chose, and hidden apps come back. The apps on Home stay.", "Keep my chapters", "Put them back",
                    () -> { Apps.reset(this); rebuild(); }), Ui.wide(t.sdp(10)));
        }
    }

    /** One chapter: for each app, Move to…, Hide, and Keep on Home. */
    private void fillChapter(LinearLayout col, String name, java.util.List<Apps.App> all, java.util.List<Apps.Chapter> chs, java.util.Map<String, java.util.List<android.content.pm.ShortcutInfo>> shortcuts) {
        if (lastChange != null) {           // one step back: what just happened, and the way to undo it
            LinearLayout r = card();
            r.addView(Ui.text(this, t, lastChange[0], 18, t.ink, Theme.regular));
            final String[] lc = lastChange;
            r.addView(Ui.button(this, t, "Undo", v -> {
                lastChange = null;
                if (lc[2].isEmpty()) { Apps.hide(this, lc[1], false); rebuild(); } else moveThen(lc[1], lc[2]);
            }), Ui.wide(t.sdp(8)));
            col.addView(r, Ui.wide(t.sdp(12)));
        }
        Apps.Chapter here = null;
        for (Apps.Chapter c : chs) if (c.name.equals(name)) here = c;
        if (here == null || here.apps.isEmpty()) {
            col.addView(Ui.text(this, t, "Nothing in this chapter now.", 18, t.sepia, Theme.regular), Ui.wide(t.sdp(14)));
            return;
        }
        java.util.List<String> favs = Apps.favourites(this);
        for (Apps.App a : here.apps) {
            String k = a.key();
            LinearLayout r = card();
            r.addView(Ui.wholeWords(Ui.text(this, t, a.label, 20, t.ink, Theme.semi), 14));
            TextView move = Ui.button(this, t, k.equals(moving) ? "Close the list" : "Move to\u2026", v -> { moving = k.equals(moving) ? null : k; rebuild(); });
            TextView hide = Ui.button(this, t, "Hide", v -> {
                Apps.hide(this, k, true); moving = null;
                lastChange = new String[]{a.label + " is hidden. \u201cFind an app\u201d still finds it.", k, ""}; rebuild();
            });
            r.addView(Ui.pair(this, t, move, hide), Ui.wide(t.sdp(8)));
            boolean on = favs.contains(k);
            if (on || favs.size() < Apps.MOST_ON_HOME)
                r.addView(Ui.button(this, t, on ? "Take off Home" : "Keep on Home", v -> { Apps.setFavourites(this, Apps.toggle(Apps.favourites(this), k, Apps.MOST_ON_HOME)); rebuild(); }), Ui.wide(t.sdp(8)));
            else r.addView(Ui.text(this, t, "Home has four apps already.", 15, t.sepia, Theme.italic), Ui.wide(t.sdp(8)));
            java.util.List<android.content.pm.ShortcutInfo> own = shortcuts.get(k);
            if (own != null) {           // the app's own shortcuts, each of which can be kept on Home instead of the app
                r.addView(Ui.text(this, t, "Its shortcuts:", 16, t.sepia, Theme.regular), Ui.wide(t.sdp(10)));
                for (android.content.pm.ShortcutInfo s : own) {
                    String sk = Daily.key(s); boolean kept = favs.contains(sk);
                    if (!kept && favs.size() >= Apps.MOST_ON_HOME) { r.addView(Ui.text(this, t, s.getShortLabel().toString(), 17, t.ink, Theme.regular), Ui.wide(t.sdp(4))); continue; }
                    TextView b = Ui.button(this, t, (kept ? "Take off Home: " : "Keep on Home: ") + s.getShortLabel(), v -> { Apps.setFavourites(this, Apps.toggle(Apps.favourites(this), sk, Apps.MOST_ON_HOME)); rebuild(); });
                    Ui.ellipsize(b, 2);
                    r.addView(b, Ui.wide(t.sdp(6)));
                }
            }
            if (k.equals(moving)) {
                r.addView(Ui.text(this, t, "Move " + a.label + " to:", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(12)));
                for (String to : Apps.NAMES) {
                    if (to.equals(name)) continue;
                    r.addView(Ui.button(this, t, to, v -> {
                        moving = null;
                        lastChange = new String[]{a.label + " is in " + to + " now.", k, name}; moveThen(k, to);
                    }), Ui.wide(t.sdp(6)));
                }
            }
            col.addView(r, Ui.wide(t.sdp(12)));
        }
    }

    /** Moving reads every app on the phone, so it happens off the screen's thread; then the page is drawn again. */
    private void moveThen(String key, String to) {
        new Thread(() -> { Apps.move(this, key, to); runOnUiThread(() -> { if (!isFinishing()) rebuild(); }); }, "move").start();
    }

    /** A row of choices, the chosen one filled; one under another at big sizes. */
    private LinearLayout choices(String[][] opts, String current, java.util.function.Consumer<String> pick) {
        LinearLayout row = Ui.row(this);
        for (String[] o : opts) {
            Steady.Action a = v -> { pick.accept(o[0]); rebuild(); };
            TextView b = current.equals(o[0]) ? Ui.primary(this, t, o[1], a) : Ui.button(this, t, o[1], a);
            if (t.large()) { row.addView(b, Ui.wide(row.getChildCount() == 0 ? 0 : t.sdp(8))); continue; }
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(13));          // as the day and night buttons, so two fit side by side
            LinearLayout.LayoutParams w = Ui.weight(); w.setMargins(t.dp(3), 0, t.dp(3), 0);
            row.addView(b, w);
        }
        if (t.large()) row.setOrientation(LinearLayout.VERTICAL);
        return row;
    }

    private void textPage(LinearLayout col, SharedPreferences p) {
        // ---------------- text size
        col.addView(Ui.heading(this, t, "Text size"));
        TextView sample = Ui.body(this, t, HomeActivity.longDate() + ". Everything on the phone grows or shrinks together.", 20);
        col.addView(sample, Ui.wide(t.sdp(6)));
        LinearLayout sizes = Ui.row(this);
        TextView smaller = Steady.repeatable(Ui.button(this, t, "A  smaller", v -> setScale(-.1f)));   // tapped several times on purpose
        TextView larger = Steady.repeatable(Ui.button(this, t, "A  larger", v -> setScale(+.1f)));
        smaller.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(15)); larger.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(20));
        TextView pct = Ui.centered(Ui.text(this, t, Math.round(t.scale * 100) + "%", 22, t.ink, Theme.semi)); pct.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lw = Ui.weight(); lw.rightMargin = t.dp(8);
        if (t.scale >= 1.3f) {
            sizes.setOrientation(LinearLayout.VERTICAL);
            sizes.addView(pct, Ui.wide()); sizes.addView(smaller, Ui.wide(t.dp(8))); sizes.addView(larger, Ui.wide(t.dp(8)));
        } else {
            sizes.addView(smaller, lw); sizes.addView(pct, Ui.lp(t.sdp(84), ViewGroup.LayoutParams.WRAP_CONTENT)); LinearLayout.LayoutParams rw = Ui.weight(); rw.leftMargin = t.dp(8); sizes.addView(larger, rw);
        }
        col.addView(sizes, Ui.wide(t.sdp(14)));

        // ---------------- touch and sight
        col.addView(Ui.heading(this, t, "Touch"));
        col.addView(Ui.toggle(this, t, "Steadier taps", "A tap still counts if your finger slides or rests a moment, and a quick accidental second tap is ignored.",
                t.steady, v -> { p.edit().putBoolean("steady", !t.steady).apply(); rebuild(); }));
        col.addView(Ui.heading(this, t, "Seeing"));
        col.addView(Ui.toggle(this, t, "Stronger contrast", "Darker ink by day, brighter ink by night.",
                t.contrast, v -> { p.edit().putBoolean("contrast", !t.contrast).apply(); rebuild(); }));
        col.addView(Ui.body(this, t, "Day and night", 20), Ui.wide(t.sdp(12)));
        LinearLayout looks = Ui.row(this);
        String look = p.getString("look", "auto");
        for (String[] o : new String[][]{{"auto", "With the sun"}, {"day", "Always day"}, {"night", "Always night"}}) {
            TextView b = look.equals(o[0]) ? Ui.primary(this, t, o[1], v -> { p.edit().putString("look", o[0]).apply(); rebuild(); })
                                           : Ui.button(this, t, o[1], v -> { p.edit().putString("look", o[0]).apply(); rebuild(); });
            if (t.large()) { looks.addView(b, Ui.wide(looks.getChildCount() == 0 ? 0 : t.sdp(8))); continue; }   // one under another, words whole
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(13));
            LinearLayout.LayoutParams w = Ui.weight(); w.setMargins(t.dp(3), 0, t.dp(3), 0);
            looks.addView(b, w);
        }
        if (t.large()) looks.setOrientation(LinearLayout.VERTICAL);
        col.addView(looks, Ui.wide(t.sdp(8)));

        col.addView(Ui.heading(this, t, "Keyboard"));
        boolean kbd = Keys.isDefault(this);
        col.addView(Ui.text(this, t, kbd ? "Herbarium's keyboard is in use: big keys that grow with the text, word suggestions, and voice typing (the round microphone key)."
                : "The phone is using another keyboard. Herbarium's has big keys that grow with the text, word suggestions, and voice typing.", 17, t.sepia, Theme.regular));
        if (!kbd) {
            TextView kmsg = Ui.text(this, t, "", 17, t.ochre, Theme.regular);
            col.addView(Ui.primary(this, t, "Use Herbarium's keyboard", v -> { String next = Keys.choose(this); if (next.isEmpty()) rebuild(); else kmsg.setText(next); }), Ui.wide(t.sdp(10)));
            col.addView(kmsg, Ui.wide(t.sdp(6)));
        }

    }

    private void carePage(LinearLayout col, SharedPreferences p) {
        col.addView(Ui.heading(this, t, "Caretaken"));
        col.addView(Ui.toggle(this, t, "Caretaken mode", "For a phone someone else looks after. Home shows only calling, messages and contacts; "
                        + "missed calls wait in big letters until they're returned; the ringer stays on; and the keyboard listens first.",
                Care.on(this), v -> {
                    if (Care.on(this)) {
                        // switching it off always takes the helper PIN, even while settings are open
                        if (Care.hasPin(this)) askPin("Type the helper PIN to switch Caretaken mode off.", () -> { Care.set(this, false); Care.apply(this); rebuild(); });
                        else { Care.set(this, false); Care.apply(this); rebuild(); }
                    } else {
                        // switching it on starts by choosing the helper PIN (without one, anyone could switch it off again)
                        if (Care.hasPin(this)) { Care.set(this, true); Care.apply(this); rebuild(); }
                        else choosePin(() -> { Care.set(this, true); Care.apply(this); rebuild(); });
                    }
                }));
        if (Care.on(this)) {
            if (Texts.isDefault(this)) col.addView(Ui.button(this, t, "See all messages, including held-back ones", v -> startActivity(new Intent(this, MessagesActivity.class).putExtra("helper", true))), Ui.wide(t.sdp(8)));
            col.addView(Ui.toggle(this, t, "Answer calls on the speaker", "Nobody has to hold the phone to their ear; it can rest on the table.",
                    Care.speakerCalls(this), v -> { Theme.prefs(this).edit().putBoolean("speakerCalls", !Care.speakerCalls(this)).apply(); rebuild(); }), Ui.wide(t.sdp(8)));
            pinSection(col);
            java.util.List<String> need = new java.util.ArrayList<>();
            for (String perm : Care.PERMISSIONS) if (checkSelfPermission(perm) != android.content.pm.PackageManager.PERMISSION_GRANTED) need.add(perm);
            if (!need.isEmpty()) col.addView(Ui.primary(this, t, "Let Herbarium see missed calls and call back", v -> {
                Guard.allow(this, "calls"); requestPermissions(need.toArray(new String[0]), 5); }), Ui.wide(t.sdp(10)));
            if (!getSystemService(android.app.NotificationManager.class).isNotificationPolicyAccessGranted())
                col.addView(Ui.button(this, t, "Let Herbarium keep the ringer on", v -> {
                    Guard.allow(this, "calls"); startActivity(new Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)); }), Ui.wide(t.sdp(10)));
        }

        practiceAndCheckIn(col);
    }

    private void notesPage(LinearLayout col, SharedPreferences p) {
        // ---------------- notifications
        col.addView(Ui.heading(this, t, "Notifications"));
        if (!Notes.enabled(this)) {
            col.addView(Ui.text(this, t, "Let Herbarium hold your notifications, so Home can sum them up in a few calm lines.", 17, t.sepia, Theme.regular));
            col.addView(Ui.primary(this, t, "Let Herbarium hold notifications", v -> Notes.askAccess(this)), Ui.wide(t.sdp(10)));
        }
        col.addView(Ui.toggle(this, t, "Keep notifications in Herbarium", "Takes them out of the phone's own list once Herbarium has them. Calls and music controls stay."
                        + (Notes.isHome(this) ? "" : " (Starts once Herbarium opens first.)"),
                p.getBoolean("tidyNotes", true), v -> { p.edit().putBoolean("tidyNotes", !Notes.tidy(this)).apply(); rebuild(); }));

        // ---------------- lock screen
        col.addView(Ui.heading(this, t, "Lock screen"));
        col.addView(Ui.toggle(this, t, "Herbarium on the lock screen", "The time, the day's summary and a big Open button, instead of the phone's plain one.",
                p.getBoolean("lockFace", true), v -> { p.edit().putBoolean("lockFace", !p.getBoolean("lockFace", true)).apply(); rebuild(); }));

        col.addView(Ui.toggle(this, t, "Herbarium's shade", "Pull down from the very top edge (or tap the time at the top of Home) for the day's notes and big controls."
                        + (Notes.isHome(this) ? "" : " (Starts once Herbarium opens first.)"),
                p.getBoolean("shade", true), v -> { p.edit().putBoolean("shade", !p.getBoolean("shade", true)).apply(); rebuild(); }));

    }

    private void protectionPage(LinearLayout col, SharedPreferences p) {
        // ---------------- Clausus
        col.addView(Ui.heading(this, t, "Clausus"));
        String cl;
        if (State.token(this).isEmpty()) cl = "Not paired with a computer yet. On the computer, plug the phone in and run: clausus phone pair";
        else {
            long heard = State.lastHeard(this), mins = (System.currentTimeMillis() - heard) / 60000;
            cl = (State.always(this) ? "On: " + State.lists(this) + " are blocked until it's switched off on the computer."
                    : State.locked(this) ? "Blocking " + State.lists(this) + " for another " + State.fmt(State.remaining(this)) + "."
                    : "Off: nothing is blocked.")
                    + "\n" + (heard == 0 ? "Waiting to hear from the computer." : "Last heard from the computer " + (mins < 1 ? "just now" : mins + " min ago") + ".");
        }
        col.addView(Ui.text(this, t, cl, 17, t.sepia, Theme.regular));
        TextView inviteMsg = Ui.text(this, t, "", 17, t.ochre, Theme.regular);
        col.addView(Ui.button(this, t, "Paste the invitation", v -> { if (!InviteActivity.fromClipboard(this)) inviteMsg.setText("There's no invitation copied yet. Copy it from the keeper's message first."); }), Ui.wide(t.sdp(10)));
        col.addView(inviteMsg, Ui.wide(t.sdp(6)));
        boolean guardOn = State.guardOn(this), adminOn = State.adminOn(this), vpnOk = android.net.VpnService.prepare(this) == null;
        col.addView(Ui.text(this, t, String.join(t.large() ? "\n" : "     ", mark(guardOn, "App guard"), mark(adminOn, "Can't be uninstalled"), mark(vpnOk, "Website filter")), 16, guardOn && adminOn && vpnOk ? t.sage : t.ochre, Theme.regular), Ui.wide(t.sdp(8)));

    }

    private void messagesPage(LinearLayout col, SharedPreferences p) {
        RoleManager rm = getSystemService(RoleManager.class);

        // ---------------- texts
        col.addView(Ui.heading(this, t, "Messages"));
        if (Texts.isDefault(this)) {
            col.addView(Ui.text(this, t, Care.on(this) ? "Herbarium keeps the texts. Only people you know are shown; links are taken out, and codes, offers and strangers are kept for helpers."
                    : "Herbarium keeps the texts, sorted into people, codes, updates, unknown numbers and offers.", 17, t.sepia, Theme.regular));
            col.addView(Ui.button(this, t, "Open Messages", v -> startActivity(new Intent(this, MessagesActivity.class))), Ui.wide(t.sdp(10)));
        } else if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS)) {
            col.addView(Ui.text(this, t, "Herbarium can be the phone's texting app: calm, sorted, with big letters and voice replies.", 17, t.sepia, Theme.regular));
            col.addView(Ui.primary(this, t, "Use Herbarium for texts", v -> { Guard.allow(this, "texts"); startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_SMS), 4); }), Ui.wide(t.sdp(10)));
        }

    }

    /** People: add someone, or change a name or number. Saved in the phone's own contacts, never deleted from here. */
    private void peoplePage(LinearLayout col) {
        boolean read = checkSelfPermission(Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        boolean write = checkSelfPermission(Manifest.permission.WRITE_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (!read || !write) {
            col.addView(Ui.text(this, t, "Herbarium needs to see and change the contacts to keep this list.", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(10)));
            col.addView(Ui.primary(this, t, "Let Herbarium keep the contacts", v -> requestPermissions(new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.WRITE_CONTACTS}, 7)), Ui.wide(t.sdp(10)));
            return;
        }
        col.addView(personForm(null), Ui.wide(t.sdp(14)));
        LinearLayout list = Ui.column(this);
        list.addView(Ui.text(this, t, "Reading the contacts…", 16, t.sepia, Theme.italic), Ui.wide(t.sdp(14)));
        col.addView(list, Ui.wide());
        new Thread(() -> {
            java.util.List<People.Person> all = People.all(this);
            runOnUiThread(() -> { if (!isFinishing() && PEOPLE.equals(page)) fillPeople(list, all); });
        }).start();
    }

    private void fillPeople(LinearLayout col, java.util.List<People.Person> all) {
        col.removeAllViews();
        col.addView(Ui.heading(this, t, all.isEmpty() ? "Nobody saved yet" : "Saved"));
        for (People.Person who : all) {
            LinearLayout r = card();
            r.addView(Ui.wholeWords(Ui.text(this, t, (who.favourite ? "★ " : "") + who.name, 19, t.ink, Theme.semi), 14));
            r.addView(Ui.text(this, t, who.number, 16, t.sepia, Theme.regular), Ui.wide(t.dp(2)));
            LinearLayout slot = Ui.column(this);
            TextView change = Ui.button(this, t, "Change", v -> { slot.removeAllViews(); slot.addView(personForm(who), Ui.wide(t.sdp(10))); v.setVisibility(View.GONE); });
            r.addView(change, Ui.wide(t.sdp(8)));
            r.addView(slot, Ui.wide());
            col.addView(r, Ui.wide(t.sdp(8)));
        }
    }

    /** The form for a new person (who == null) or for changing someone saved. */
    private LinearLayout personForm(People.Person who) {
        LinearLayout f = card();
        f.addView(Ui.caps(this, t, who == null ? "Add a person" : "Change " + Missed.first(who.name), 15, t.sage));
        EditText name = field("Name", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText number = field("Phone number", InputType.TYPE_CLASS_PHONE);
        if (who != null) { name.setText(who.name); number.setText(who.number); }
        f.addView(name, Ui.wide(t.sdp(8))); f.addView(number, Ui.wide(t.sdp(8)));
        boolean[] fav = {who != null && who.favourite};
        LinearLayout[] favRow = new LinearLayout[1];
        Runnable[] drawFav = new Runnable[1];
        LinearLayout favSlot = Ui.column(this);
        drawFav[0] = () -> { favSlot.removeAllViews(); favSlot.addView(Ui.toggle(this, t, "A favourite", "Favourites are on Home, one tap to call.", fav[0], v -> { fav[0] = !fav[0]; drawFav[0].run(); })); };
        drawFav[0].run();
        f.addView(favSlot, Ui.wide(t.sdp(8)));
        TextView msg = Ui.text(this, t, "", 16, t.ochre, Theme.regular);
        f.addView(msg, Ui.wide(t.sdp(4)));
        f.addView(Ui.primary(this, t, who == null ? "Save this person" : "Save the change", v -> {
            String err = who == null ? People.add(this, name.getText().toString(), number.getText().toString(), fav[0])
                                     : People.change(this, who, name.getText().toString(), number.getText().toString(), fav[0]);
            if (err.isEmpty()) rebuild(); else msg.setText(err);
        }), Ui.wide(t.sdp(10)));
        return f;
    }

    /** Caretaken extras for helpers: practise again with the person, and the daily check-in. */
    private void practiceAndCheckIn(LinearLayout col) {
        if (!Care.on(this)) return;
        col.addView(Ui.heading(this, t, "Practice"));
        col.addView(Ui.text(this, t, "The three practice pages from setup: a pretend call, a pretend missed call, and a spoken reply. Best done together.", 17, t.sepia, Theme.regular));
        col.addView(Ui.button(this, t, "Practise together", v -> startActivity(new Intent(this, SetupActivity.class).putExtra("practice", true))), Ui.wide(t.sdp(10)));

        col.addView(Ui.heading(this, t, "Daily check-in"));
        String to = Report.to(this);
        boolean on = CheckIn.on(this);
        int h = CheckIn.hour(this);
        String at = h == 12 ? "noon" : (h > 12 ? (h - 12) + " pm" : h + " am");
        col.addView(Ui.text(this, t, to.isEmpty()
                ? "Needs a helper's number first (Report, under Calls only, or set it here once the check-in is on)."
                : "Each day at " + at + ", Home asks \u201cHow are you today?\u201d with three answers: I'm well, Not so good, Please call me, and Not today. "
                  + "The answer is texted to " + to + ". The card always says it goes to the helper. With no answer by 6 pm, " + to + " gets \u201cno answer today\u201d.",
                17, t.sepia, Theme.regular));
        if (to.isEmpty()) {
            EditText rn = field("Helper's number", InputType.TYPE_CLASS_PHONE);
            col.addView(rn, Ui.wide(t.sdp(8)));
            col.addView(Ui.text(this, t, "This number also gets the Friday report of blocked spam, and a text whenever a new contact is saved.", 16, t.sepia, Theme.italic), Ui.wide(t.sdp(6)));
            col.addView(Ui.button(this, t, "Save the number", v -> { Report.setTo(this, rn.getText().toString()); rebuild(); }), Ui.wide(t.sdp(8)));
            return;
        }
        col.addView(Ui.toggle(this, t, "Ask every day", on ? "On, at " + at + "." : "Off.", on, v -> {
            if (checkSelfPermission(Manifest.permission.SEND_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{Manifest.permission.SEND_SMS}, 8);
            CheckIn.set(this, !on, h); rebuild();
        }), Ui.wide(t.sdp(8)));
        if (on) {
            TextView earlier = Steady.repeatable(Ui.button(this, t, "Earlier", v -> { CheckIn.set(this, true, Math.max(7, h - 1)); rebuild(); }));
            TextView later = Steady.repeatable(Ui.button(this, t, "Later", v -> { CheckIn.set(this, true, Math.min(17, h + 1)); rebuild(); }));
            col.addView(Ui.sideBySide(this, t, earlier, later), Ui.wide(t.sdp(8)));
        }
    }

    /** The helper PIN: only someone who knows it can open these settings (or Android's) while they are kept for helpers. */
    private void pinSection(LinearLayout col) {
        col.addView(Ui.body(this, t, "Helper PIN", 20), Ui.wide(t.sdp(14)));
        if (!Care.hasPin(this)) col.addView(Ui.text(this, t, "Set a PIN so only helpers can change settings. Without one, anyone can.", 17, t.ochre, Theme.regular), Ui.wide(t.sdp(4)));
        else col.addView(Ui.text(this, t, "Set. Settings ask for it, and close again 10 minutes after it's entered.", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(4)));
        EditText pin1 = field(Care.hasPin(this) ? "New PIN (4 to 8 digits)" : "PIN (4 to 8 digits)", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        EditText pin2 = field("The same PIN again", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        col.addView(pin1, Ui.wide(t.sdp(8))); col.addView(pin2, Ui.wide(t.sdp(8)));
        col.addView(Ui.primary(this, t, Care.hasPin(this) ? "Change the PIN" : "Set the PIN", v -> {
            String a = pin1.getText().toString(), b = pin2.getText().toString();
            if (!a.matches("[0-9]{4,8}")) { pin1.setError("4 to 8 digits"); return; }
            if (!a.equals(b)) { pin2.setError("These don't match"); return; }
            Care.setPin(this, a); rebuild();
        }), Ui.wide(t.sdp(10)));
        if (Care.hasPin(this)) col.addView(Ui.button(this, t, "Lock settings now", v -> { Care.helperOut(this); finish(); }), Ui.wide(t.sdp(10)));
    }

    private void callsSection(LinearLayout col, SharedPreferences p) {
        // ---------------- calls
        col.addView(Ui.heading(this, t, "Calls"));
        boolean care = Care.on(this);
        col.addView(Ui.text(this, t, "Only people you know can ring. Everyone saved in your contacts rings through, and so does anyone on the list below. "
                + (care ? "Other numbers are quietly turned away." : "Other numbers are quietly declined; they appear under “Recently declined”, where you can let them through."), 17, t.sepia, Theme.regular));
        RoleManager rm = getSystemService(RoleManager.class);
        boolean held = rm != null && (rm.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) || rm.isRoleHeld(RoleManager.ROLE_DIALER));
        boolean contacts = checkSelfPermission(Manifest.permission.READ_CONTACTS) == android.content.pm.PackageManager.PERMISSION_GRANTED;
        // calls in Herbarium: its own dial pad and call screen (big Answer, big Hang up), and it screens every call
        boolean dialer = rm != null && rm.isRoleHeld(RoleManager.ROLE_DIALER);
        if (!dialer && !Care.callsOnly(this) && rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            col.addView(Ui.primary(this, t, "Use Herbarium for calls", v -> { Guard.allow(this, "calls"); startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), 3); }), Ui.wide(t.sdp(14)));
            col.addView(Ui.text(this, t, "Calls then come in on Herbarium's own screen, with big Answer and Hang up buttons.", 16, t.sepia, Theme.regular), Ui.wide(t.sdp(4)));
        } else if (dialer) col.addView(Ui.text(this, t, "Calls come in on Herbarium's own screen.", 17, t.sage, Theme.regular), Ui.wide(t.sdp(8)));
        if (!held && !dialer && rm != null && rm.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING)) {
            col.addView(Ui.primary(this, t, "Let Herbarium screen calls", v -> startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING), 1)), Ui.wide(t.sdp(14)));
        }
        if (!contacts) col.addView(Ui.primary(this, t, "Let Herbarium see contacts", v -> requestPermissions(Care.CALL_RULES, 2)), Ui.wide(t.sdp(10)));
        if (contacts && held && Care.callsOnly(this)) col.addView(Ui.text(this, t, "✓\u00a0\u00a0Guarding calls", 17, t.sage, Theme.regular), Ui.wide(t.sdp(8)));
        col.addView(Ui.toggle(this, t, "Screen calls", held ? "On: only contacts and the list ring." : "Herbarium isn't screening calls yet. Tap the gold button above.",
                Calls.screening(this) && held, v -> { p.edit().putBoolean("screenCalls", !Calls.screening(this)).apply(); rebuild(); }), Ui.wide(t.sdp(8)));
        col.addView(Ui.toggle(this, t, "Let urgent callers through", "If the same number calls twice within 3 minutes, the second call rings.",
                Calls.repeatRule(this), v -> { p.edit().putBoolean("repeatCalls", !Calls.repeatRule(this)).apply(); rebuild(); }));
        if (dialer) col.addView(Ui.toggle(this, t, "Say who is calling", "A moment after it starts ringing, the phone says the name once, slowly. A volume button stops it.",
                Announce.on(this), v -> { Announce.set(this, !Announce.on(this)); rebuild(); }), Ui.wide(t.sdp(8)));

        col.addView(Ui.body(this, t, "Also allowed", 20), Ui.wide(t.sdp(16)));
        JSONArray allowed = Calls.list(this, "allowed");
        if (allowed.length() == 0) col.addView(Ui.text(this, t, "Nobody yet, besides your contacts.", 17, t.sepia, Theme.italic), Ui.wide(t.sdp(4)));
        for (int i = 0; i < allowed.length(); i++) {
            JSONObject o = allowed.optJSONObject(i);
            col.addView(personRow(o.optString("name"), o.optString("number"), "Remove", v -> { Calls.remove(this, o.optString("number")); rebuild(); }), Ui.wide(t.sdp(6)));
        }

        LinearLayout add = card();
        add.addView(Ui.caps(this, t, "Add a number", 15, t.sage));
        EditText name = field(t.large() ? "Name" : "Who is it? (e.g. Pharmacy)", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        EditText number = field(t.large() ? "Number" : "Their number", InputType.TYPE_CLASS_PHONE);
        add.addView(name, Ui.wide(t.sdp(8))); add.addView(number, Ui.wide(t.sdp(8)));
        add.addView(Ui.primary(this, t, "Add to the list", v -> {
            if (Calls.norm(number.getText().toString()).length() < 3) { number.setError("Type the phone number"); return; }
            Calls.allow(this, name.getText().toString(), number.getText().toString()); rebuild();
        }), Ui.wide(t.sdp(12)));
        col.addView(add, Ui.wide(t.sdp(14)));

        // declined calls are still kept, but never shown in Caretaken mode: a list of strangers only confuses
        JSONArray dec = care ? new JSONArray() : Calls.list(this, "declined");
        if (!care) col.addView(Ui.body(this, t, "Recently declined", 20), Ui.wide(t.sdp(20)));
        if (!care && dec.length() == 0) col.addView(Ui.text(this, t, "No calls have been declined.", 17, t.sepia, Theme.italic), Ui.wide(t.sdp(4)));
        DateFormat df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        for (int i = 0; i < dec.length() && i < 12; i++) {
            JSONObject o = dec.optJSONObject(i); String num = o.optString("number");
            boolean hidden = Calls.norm(num).isEmpty();
            String f = hidden ? null : android.telephony.PhoneNumberUtils.formatNumber(num, "US");
            col.addView(personRow(hidden ? "A hidden number" : f != null ? f : num, df.format(new Date(o.optLong("at"))), hidden ? null : "Allow",
                    v -> { Calls.allow(this, "", num); rebuild(); }), Ui.wide(t.sdp(6)));
        }
    }

    /** Hand the problem list to Android's share sheet as text (the newest 60 KB). Nothing goes anywhere unless the person picks where. */
    private void shareProblems() {
        java.io.File f = Problems.file();
        if (f == null || !f.exists()) return;
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
            long from = Math.max(0, r.length() - 60 * 1024); r.seek(from);
            byte[] b = new byte[(int) (r.length() - from)]; r.readFully(b);
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "Herbarium problems").putExtra(Intent.EXTRA_TEXT, new String(b, java.nio.charset.StandardCharsets.UTF_8));
            startActivity(Intent.createChooser(send, "Share the list of problems"));
        } catch (Exception e) { Problems.note("AccessActivity.shareProblems", e); }
    }

    private void herbariumSection(LinearLayout col) {
        // ---------------- Herbarium itself: version and updates
        col.addView(Ui.heading(this, t, "Herbarium"));
        String ver; try { ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName; } catch (Exception e) { ver = "?"; }
        col.addView(Ui.text(this, t, "Version " + ver, 17, t.sepia, Theme.regular));
        // problems Herbarium wrote down (Problems.java): only for passing to whoever looks after the phone, never sent by itself
        int problems = Problems.count();
        col.addView(Ui.text(this, t, problems == 0 ? "No problems noticed." : "Problems noticed: " + Summary.number(problems) + ".", 17, t.sepia, Theme.regular), Ui.wide(t.sdp(6)));
        if (problems > 0) col.addView(Ui.button(this, t, "Share the list of problems", v -> shareProblems()), Ui.wide(t.sdp(8)));
        TextView upd = Ui.text(this, t, "", 17, t.sage, Theme.regular);
        LinearLayout updBox = Ui.column(this);
        col.addView(upd, Ui.wide(t.sdp(6))); col.addView(updBox, Ui.wide());
        Runnable[] check = new Runnable[1];
        check[0] = () -> new Thread(() -> {
            org.json.JSONObject rel = Updater.available(this, true);
            runOnUiThread(() -> {
                updBox.removeAllViews();
                if (rel == null) { upd.setText("This is the newest Herbarium."); return; }
                upd.setText("Herbarium " + rel.optString("version") + " is ready." + (rel.optString("notes").isEmpty() ? "" : " " + rel.optString("notes")));
                updBox.addView(Ui.primary(this, t, "Update Herbarium", v -> {
                    upd.setText("Fetching the update…");
                    new Thread(() -> { String err = Updater.install(this, rel); runOnUiThread(() -> upd.setText(err.isEmpty() ? "The phone will ask you to confirm." : "Couldn't update: " + err)); }).start();
                }), Ui.wide(t.sdp(10)));
            });
        }).start();
        col.addView(Ui.button(this, t, "Check for an update", v -> { upd.setText("Looking…"); check[0].run(); }), Ui.wide(t.sdp(10)));
    }

    private void finishBuild() {
        if (scroll.getParent() == null) setContentView(scroll);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) { c.hide(WindowInsets.Type.statusBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
        getWindow().setNavigationBarColor(t.paper2);
        restoreScroll(!LOOK.equals(page));
    }

    /** Back to where the page was, before it is drawn (a post() let one frame show it at the top). */
    private void restoreScroll(boolean thenRelease) {
        final int y = scrollY; final View page = content;
        scroll.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                scroll.getViewTreeObserver().removeOnPreDrawListener(this);
                if (page == content) scroll.scrollTo(0, y);
                if (thenRelease && page == content) scroll.post(() -> release());
                return true;
            }
        });
    }

    private void setScale(float d) {
        float s = Theme.step(t.scale, d > 0 ? 1 : -1);
        Theme.prefs(this).edit().putFloat("scale", s).apply();
        rebuild();
    }

    private LinearLayout card() {
        LinearLayout l = Ui.column(this);
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(t.sdp(16)); g.setColor(t.night ? 0x332c3870 : 0x66f3ecda); g.setStroke(t.dp(1), 0x556e5d45);
        l.setBackground(g); l.setPadding(t.sdp(16), t.sdp(14), t.sdp(16), t.sdp(16));
        return l;
    }

    /** A small card over the page asking for the helper PIN; `ok` runs only if it's right. */
    private void askPin(String why, Runnable ok) { pinCard(why, false, ok); }

    /** Choose a helper PIN (typed twice); `ok` runs once it's set. */
    private void choosePin(Runnable ok) { pinCard("First, choose a helper PIN (4 to 8 digits). Only someone who knows it can change settings or switch Caretaken mode off.", true, ok); }

    private void pinCard(String why, boolean choosing, Runnable ok) {
        LinearLayout box = Ui.column(this);
        box.setPadding(t.dp(20), t.dp(16), t.dp(20), t.dp(8));
        box.addView(Ui.text(this, t, why, 18, t.ink, Theme.regular));
        EditText a = field(choosing ? "New PIN" : "Helper PIN", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        box.addView(a, Ui.wide(t.sdp(12)));
        EditText b = choosing ? field("The same PIN again", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_VARIATION_PASSWORD) : null;
        if (b != null) box.addView(b, Ui.wide(t.sdp(8)));
        TextView msg = Ui.text(this, t, "", 16, t.ochre, Theme.regular);
        box.addView(msg, Ui.wide(t.sdp(6)));
        android.app.AlertDialog d = new android.app.AlertDialog.Builder(this).setView(box).create();
        TextView go = Ui.primary(this, t, choosing ? "Set the PIN" : "Switch it off", v -> {
            String x = a.getText().toString();
            if (choosing) {
                if (!x.matches("[0-9]{4,8}")) { msg.setText("Use 4 to 8 digits."); return; }
                if (!x.equals(b.getText().toString())) { msg.setText("The two don't match."); return; }
                Care.setPin(this, x); d.dismiss(); ok.run();
            } else {
                long wait = Care.pinWait(this);
                if (wait > 0) { msg.setText("Wait " + wait + " seconds, then try again."); return; }
                if (Care.tryPin(this, x)) { d.dismiss(); ok.run(); }
                else { a.setText(""); long w2 = Care.pinWait(this); msg.setText(w2 > 0 ? "That isn't it. Wait " + w2 + " seconds." : "That isn't it."); }
            }
        });
        TextView cancel = Ui.button(this, t, "Cancel", v -> d.dismiss());
        box.addView(Ui.pair(this, t, go, cancel), Ui.wide(t.sdp(12)));
        d.show();
        if (d.getWindow() != null) {
            GradientDrawable g = new GradientDrawable(); g.setCornerRadius(t.dp(22)); g.setColor(t.paperHi);
            d.getWindow().setBackgroundDrawable(g);
        }
        a.requestFocus();
    }

    /** Caretaken mode with a helper PIN: a calm PIN pad instead of the settings. */
    private void gate(LinearLayout col) {
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.addView(Ui.centered(Ui.caps(this, t, "For helpers", 28, t.ink)));
        col.addView(Ui.centered(Ui.text(this, t, "✦ ✦ ✦", 14, t.gold, Theme.regular)), Ui.wide(t.sdp(6)));
        col.addView(Ui.centered(Ui.body(this, t, "These settings are for the people who look after this phone. Type the helper PIN.", 19)), Ui.wide(t.sdp(14)));
        StringBuilder typed = new StringBuilder();
        TextView dots = Ui.centered(Ui.text(this, t, "", 34, t.ink, Theme.regular)); dots.setLetterSpacing(.3f); dots.setMinHeight(t.sdp(48));
        TextView msg = Ui.centered(Ui.text(this, t, "", 17, t.ochre, Theme.regular));
        col.addView(dots, Ui.wide(t.sdp(16))); col.addView(msg, Ui.wide(t.sdp(4)));
        Runnable show = () -> { StringBuilder d = new StringBuilder(); for (int i = 0; i < typed.length(); i++) d.append("●"); dots.setText(d); };
        android.widget.GridLayout pad = new android.widget.GridLayout(this); pad.setColumnCount(3);
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "⌫", "0", "Open"};
        int cell = Math.min((getResources().getDisplayMetrics().widthPixels - t.dp(84)) / 3,      // the page margins and the keys' own
                Math.round(t.dp(96) * (1 + (t.scale - 1) * .3f)));
        for (String k : keys) {
            TextView b = k.equals("Open") ? Ui.wholeWords(Ui.primary(this, t, "Open", null), 12) : Ui.button(this, t, k, null);
            if (!k.equals("Open")) { b.setText(k); b.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(k.length() == 1 ? 28 : 20)); }
            b.setContentDescription(k.equals("⌫") ? "Delete" : k);
            Steady.tap(b, t, v -> {
                if (k.equals("⌫")) { if (typed.length() > 0) typed.setLength(typed.length() - 1); }
                else if (k.equals("Open")) {
                    long wait = Care.pinWait(this);
                    if (wait > 0) { msg.setText("Wait " + wait + " seconds, then try again."); return; }
                    if (Care.tryPin(this, typed.toString())) { rebuild(); return; }
                    typed.setLength(0);
                    long w2 = Care.pinWait(this);
                    msg.setText(w2 > 0 ? "That isn't it. Wait " + w2 + " seconds, then try again." : "That isn't it. Try again.");
                }
                else if (typed.length() < 8) typed.append(k);
                show.run();
            });
            android.widget.GridLayout.LayoutParams lp = new android.widget.GridLayout.LayoutParams(); lp.width = cell; lp.height = Math.round(cell * .78f);
            lp.setMargins(t.dp(5), t.dp(5), t.dp(5), t.dp(5));
            pad.addView(b, lp);
        }
        LinearLayout.LayoutParams pp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); pp.gravity = Gravity.CENTER_HORIZONTAL; pp.topMargin = t.sdp(14);
        col.addView(pad, pp);
        TextView back = Ui.button(this, t, "Back", v -> finish());
        col.addView(back, Ui.wide(t.sdp(22)));
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setHintTextColor(t.sepia); e.setTextColor(t.ink); e.setTypeface(Theme.regular);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.sp(20)); e.setSingleLine(true); e.setInputType(type);
        // (setSingleLine and setInputType both reset these, so they come last)
        if ((type & InputType.TYPE_MASK_VARIATION) == InputType.TYPE_NUMBER_VARIATION_PASSWORD) e.setTransformationMethod(android.text.method.PasswordTransformationMethod.getInstance());
        e.setTypeface(Theme.regular);
        e.setMinHeight(t.target(56)); e.setPadding(t.sdp(12), 0, t.sdp(12), 0);
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(t.sdp(12)); g.setStroke(t.dp(1.2f), t.sepia); g.setColor(t.night ? 0x661e2650 : 0x99f3ecda);
        e.setBackground(g);
        return e;
    }

    private View personRow(String title, String detail, String action, Steady.Action a) {
        LinearLayout r = Ui.row(this); r.setMinimumHeight(t.target(64));
        LinearLayout w = Ui.column(this);
        w.addView(Ui.body(this, t, title == null || title.isEmpty() ? detail : title, 20));
        if (title != null && !title.isEmpty() && detail != null) w.addView(Ui.text(this, t, detail, 16, t.sepia, Theme.regular), Ui.wide(t.sdp(2)));
        r.addView(w, Ui.weight());
        if (action != null) { TextView b = Ui.button(this, t, action, a); b.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(14)); LinearLayout.LayoutParams lp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); lp.leftMargin = t.dp(10); r.addView(b, lp); }
        return r;
    }

    @Override protected void onActivityResult(int req, int res, Intent data) { rebuild(); }
    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) { rebuild(); }
}
