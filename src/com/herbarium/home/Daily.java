package com.herbarium.home;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.LauncherApps;
import android.content.pm.ShortcutInfo;
import android.graphics.Bitmap;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The apps used every day, brought into Herbarium's own pages, drawn in Herbarium's type:
 *   what's playing (any music or video app), with Pause, Previous and Next, on Home, the lock screen and the shade;
 *   each app's own shortcuts ("Directions home", "New chat"), in its chapter and on Home;
 *   live lines from ongoing notices (the next turn, a ride on its way, a timer) on Home;
 *   which apps are opened most, counted on the phone, to suggest for Home.
 * Each part can be turned off in Settings, Home and look. On a Caretaken phone each is off until a helper turns it on.
 * Nothing here shows an app Clausus is holding back.
 */
final class Daily {
    private Daily() {}

    static final String WIKIPEDIA = "org.wikipedia";
    static final String MUSIC = "music", SHORTCUTS = "shortcuts", LIVE = "live", REPLY = "reply";

    static boolean on(Context c, String part) { return Theme.prefs(c).getBoolean("daily." + part, !Care.on(c)); }
    static void set(Context c, String part, boolean on) { Theme.prefs(c).edit().putBoolean("daily." + part, on).apply(); }

    /** An app Clausus isn't holding back right now. */
    static boolean allowed(Context c, String pkg) {
        if (pkg == null) return false;
        if (State.locked(c) && State.packages(c).contains(pkg)) return false;
        return State.appAllowed(c, pkg);
    }

    // ================================================================ what's playing

    /** The player to show: one that is playing, else the last one paused with something loaded; null when there's none. */
    static MediaController player(Context c) {
        if (!Notes.enabled(c)) return null;
        try {
            MediaSessionManager m = c.getSystemService(MediaSessionManager.class);
            List<MediaController> all = m.getActiveSessions(new ComponentName(c, Notes.class));
            MediaController paused = null;
            for (MediaController mc : all) {
                if (!allowed(c, mc.getPackageName())) continue;
                PlaybackState st = mc.getPlaybackState(); MediaMetadata md = mc.getMetadata();
                if (md == null || title(md).isEmpty()) continue;
                if (st != null && (st.getState() == PlaybackState.STATE_PLAYING || st.getState() == PlaybackState.STATE_BUFFERING)) return mc;
                if (paused == null && st != null && st.getState() == PlaybackState.STATE_PAUSED) paused = mc;
            }
            return paused;
        } catch (Exception x) { Problems.note("Daily.player", x); return null; }
    }

    static String title(MediaMetadata md) {
        CharSequence s = md.getText(MediaMetadata.METADATA_KEY_TITLE);
        if (s == null) s = md.getText(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        return s == null ? "" : s.toString().trim();
    }
    static String artist(MediaMetadata md) {
        for (String k : new String[]{MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM_ARTIST, MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE}) {
            CharSequence s = md.getText(k); if (s != null && s.length() > 0) return s.toString().trim();
        }
        return "";
    }
    private static Bitmap art(MediaMetadata md) {
        for (String k : new String[]{MediaMetadata.METADATA_KEY_ART, MediaMetadata.METADATA_KEY_ALBUM_ART, MediaMetadata.METADATA_KEY_DISPLAY_ICON}) {
            Bitmap b = md.getBitmap(k); if (b != null) return b;
        }
        return null;
    }

    /**
     * A card that keeps itself up to date: the song and who sings it, Pause or Play, Previous and Next. It listens only
     * while it is on screen, and is empty (takes no room) when nothing is playing.
     */
    static final class Playing extends LinearLayout {
        private final Theme t;
        private final Handler ui = new Handler(Looper.getMainLooper());
        private MediaController mc;
        private final MediaController.Callback cb = new MediaController.Callback() {
            @Override public void onPlaybackStateChanged(PlaybackState s) { soon(); }
            @Override public void onMetadataChanged(MediaMetadata m) { soon(); }
            @Override public void onSessionDestroyed() { soon(); }
        };
        private final MediaSessionManager.OnActiveSessionsChangedListener sessions = l -> soon();
        private final Runnable redraw = this::render;
        /** False on the lock screen: the controls work, but nothing opens before the phone is unlocked. */
        boolean opens = true;

        Playing(Context c, Theme t) { super(c); this.t = t; setOrientation(VERTICAL); setVisibility(GONE); }

        private void soon() { ui.removeCallbacks(redraw); ui.postDelayed(redraw, 150); }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!on(getContext(), MUSIC) || !Notes.enabled(getContext())) return;
            try { getContext().getSystemService(MediaSessionManager.class).addOnActiveSessionsChangedListener(sessions, new ComponentName(getContext(), Notes.class), ui); }
            catch (Exception x) { Problems.note("Daily.Playing", x); }
            render();
        }
        @Override protected void onDetachedFromWindow() {
            ui.removeCallbacks(redraw);
            try { getContext().getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(sessions); } catch (Exception ignored) { /* never added */ }
            if (mc != null) { mc.unregisterCallback(cb); mc = null; }
            super.onDetachedFromWindow();
        }

        void render() {
            Context c = getContext();
            MediaController now = on(c, MUSIC) ? player(c) : null;
            if (mc != null && (now == null || !now.getSessionToken().equals(mc.getSessionToken()))) { mc.unregisterCallback(cb); mc = null; }
            if (now != null && mc == null) { mc = now; mc.registerCallback(cb, ui); }
            removeAllViews();
            if (now == null || now.getMetadata() == null) { setVisibility(GONE); return; }
            setVisibility(VISIBLE);
            MediaMetadata md = now.getMetadata(); PlaybackState st = now.getPlaybackState();
            boolean playing = st != null && (st.getState() == PlaybackState.STATE_PLAYING || st.getState() == PlaybackState.STATE_BUFFERING);
            long can = st == null ? 0 : st.getActions();
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(); g.setCornerRadius(t.sdp(16));
            g.setColor(t.night ? 0x332c3870 : 0x66f3ecda); g.setStroke(t.dp(1), 0x556e5d45); setBackground(g);
            setPadding(t.sdp(16), t.sdp(12), t.sdp(16), t.sdp(14));
            addView(Ui.caps(c, t, (playing ? "Playing" : "Paused") + "  ·  " + label(c, now.getPackageName()), 13, t.sepia));
            LinearLayout top = Ui.row(c);
            Bitmap a = t.large() ? null : art(md);
            if (a != null) {
                ImageView iv = new ImageView(c); iv.setImageBitmap(a); iv.setScaleType(ImageView.ScaleType.CENTER_CROP); iv.setClipToOutline(true);
                android.graphics.drawable.GradientDrawable r = new android.graphics.drawable.GradientDrawable(); r.setCornerRadius(t.dp(8)); iv.setBackground(r);
                LinearLayout.LayoutParams ip = Ui.lp(t.dp(56), t.dp(56)); ip.rightMargin = t.dp(14); top.addView(iv, ip);
            }
            LinearLayout words = Ui.column(c);
            words.addView(Ui.ellipsize(Ui.body(c, t, title(md), 21), 2));
            String who = artist(md);
            if (!who.isEmpty()) words.addView(Ui.ellipsize(Ui.text(c, t, who, 17, t.sepia, Theme.regular), 1), Ui.wide(t.dp(2)));
            top.addView(words, Ui.weight());
            top.setContentDescription(title(md) + (who.isEmpty() ? "" : ", " + who) + (opens ? ". Tap to open " + label(c, now.getPackageName()) + "." : ""));
            final MediaController m = now;
            if (opens) Steady.tap(top, t, v -> { if (!Notes.send(c, m.getSessionActivity())) open(c, m.getPackageName()); });
            addView(top, Ui.wide(t.sdp(6)));
            MediaController.TransportControls tc = now.getTransportControls();
            TextView pp = Ui.primary(c, t, playing ? "Pause" : "Play", v -> { if (playing) tc.pause(); else tc.play(); soon(); });
            TextView prev = (can & PlaybackState.ACTION_SKIP_TO_PREVIOUS) != 0 ? Ui.button(c, t, "Previous", v -> tc.skipToPrevious()) : null;
            TextView next = (can & PlaybackState.ACTION_SKIP_TO_NEXT) != 0 ? Ui.button(c, t, "Next", v -> tc.skipToNext()) : null;
            addView(pp, Ui.wide(t.sdp(10)));
            if (prev != null && next != null) addView(Ui.sideBySide(c, t, prev, next), Ui.wide(t.sdp(8)));
            else if (prev != null || next != null) addView(prev != null ? prev : next, Ui.wide(t.sdp(8)));
        }
    }

    static String label(Context c, String pkg) {
        try { android.content.pm.PackageManager pm = c.getPackageManager(); return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString(); }
        catch (Exception e) { return pkg; }
    }
    static void open(Context c, String pkg) {
        Intent i = c.getPackageManager().getLaunchIntentForPackage(pkg);
        if (i != null) try { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); } catch (Exception x) { Problems.note("Daily.open", x); }
    }

    // ================================================================ each app's own shortcuts

    /** A shortcut kept on Home is remembered as "s:" + package + "/" + its id. */
    static final String SHORTCUT = "s:";
    static String key(ShortcutInfo s) { return SHORTCUT + s.getPackage() + "/" + s.getId(); }
    static String pkgOf(String key) { return key.startsWith(SHORTCUT) ? key.substring(2, Math.max(2, key.indexOf('/'))) : key; }

    /** Only the phone's home screen may read other apps' shortcuts; true when Herbarium is it. */
    static boolean canShortcut(Context c) {
        try { LauncherApps la = c.getSystemService(LauncherApps.class); return la != null && la.hasShortcutHostPermission(); } catch (Exception e) { return false; }
    }

    /** An app's shortcuts, the ones it ships first, then its recent ones (a few, no doubles). Off the main thread. */
    static List<ShortcutInfo> shortcuts(Context c, String pkg, int most) {
        List<ShortcutInfo> out = new ArrayList<>();
        if (!canShortcut(c) || !allowed(c, pkg)) return out;
        try {
            LauncherApps la = c.getSystemService(LauncherApps.class);
            LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery().setPackage(pkg)
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST | LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
            List<ShortcutInfo> got = la.getShortcuts(q, Process.myUserHandle());
            if (got == null) return out;
            got.sort((a, b) -> a.isDeclaredInManifest() != b.isDeclaredInManifest() ? (a.isDeclaredInManifest() ? -1 : 1) : Integer.compare(a.getRank(), b.getRank()));
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (ShortcutInfo s : got) {
                if (!s.isEnabled() || s.getShortLabel() == null || !seen.add(s.getShortLabel().toString())) continue;
                out.add(s);
                if (out.size() >= most) break;
            }
        } catch (Exception x) { Problems.note("Daily.shortcuts", x); }
        return out;
    }

    /** The shortcuts kept on Home, found again by id ("s:pkg/id" → shortcut). Off the main thread. */
    static Map<String, ShortcutInfo> kept(Context c, List<String> keys) {
        Map<String, ShortcutInfo> out = new HashMap<>();
        if (!canShortcut(c)) return out;
        Map<String, List<String>> byPkg = new HashMap<>();
        for (String k : keys) if (k.startsWith(SHORTCUT) && k.indexOf('/') > 2) byPkg.computeIfAbsent(pkgOf(k), p -> new ArrayList<>()).add(k.substring(k.indexOf('/') + 1));
        LauncherApps la = c.getSystemService(LauncherApps.class);
        for (Map.Entry<String, List<String>> e : byPkg.entrySet()) {
            if (!allowed(c, e.getKey())) continue;
            try {
                LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery().setPackage(e.getKey()).setShortcutIds(e.getValue())
                        .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST | LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
                List<ShortcutInfo> got = la.getShortcuts(q, Process.myUserHandle());
                if (got != null) for (ShortcutInfo s : got) if (s.isEnabled()) out.put(key(s), s);
            } catch (Exception x) { Problems.note("Daily.kept", x); }
        }
        return out;
    }

    /** Pin the package's shortcuts that are kept on Home (the whole set for that app: pinning replaces it), unpinning the rest. */
    static void pin(Context c, String pkg, List<String> favourites) {
        if (!canShortcut(c)) return;
        List<String> ids = new ArrayList<>();
        for (String k : favourites) if (k.startsWith(SHORTCUT) && pkg.equals(pkgOf(k))) ids.add(k.substring(k.indexOf('/') + 1));
        try { c.getSystemService(LauncherApps.class).pinShortcuts(pkg, ids, Process.myUserHandle()); } catch (Exception x) { Problems.note("Daily.pin", x); }
    }

    static void start(Context c, ShortcutInfo s, android.view.View from) {
        try {
            android.os.Bundle opts = from != null && from.getWidth() > 0
                    ? android.app.ActivityOptions.makeClipRevealAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle() : null;
            c.getSystemService(LauncherApps.class).startShortcut(s.getPackage(), s.getId(), null, opts, Process.myUserHandle());
            counted(c, Apps.key(s.getPackage(), ""));
        } catch (Exception x) { Problems.note("Daily.start", x); open(c, s.getPackage()); }
    }

    /** "Maps: Home" for a shortcut on Home, where it stands without its app beside it. */
    static String homeLabel(Context c, ShortcutInfo s) {
        String l = s.getShortLabel() == null ? "" : s.getShortLabel().toString();
        String app = label(c, s.getPackage());
        return l.toLowerCase(java.util.Locale.ROOT).contains(app.toLowerCase(java.util.Locale.ROOT)) ? l : app + ": " + l;
    }

    // ================================================================ which apps are opened most

    /**
     * Each app has a score that grows by one each time it is opened from Herbarium and halves every week it isn't
     * (kept on the phone only, as "key=score@day" lines). Pure arithmetic below, checked in tests/Checks.java.
     */
    static double decayed(double score, long day, long today) { return score * Math.pow(.5, Math.max(0, today - day) / 7.0); }
    static double bump(double score, long day, long today) { return decayed(score, day, today) + 1; }

    static Map<String, double[]> parse(String s) {
        Map<String, double[]> out = new HashMap<>();
        for (String line : s.split("\n")) {
            int eq = line.lastIndexOf('='), at = line.lastIndexOf('@');
            if (eq <= 0 || at < eq) continue;
            try { out.put(line.substring(0, eq), new double[]{Double.parseDouble(line.substring(eq + 1, at)), Long.parseLong(line.substring(at + 1))}); }
            catch (NumberFormatException ignored) { /* a damaged line is dropped */ }
        }
        return out;
    }
    static String write(Map<String, double[]> m, long today) {
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, double[]> e : m.entrySet()) {
            if (decayed(e.getValue()[0], (long) e.getValue()[1], today) < .05) continue;      // long unused: forgotten
            b.append(e.getKey()).append('=').append(String.format(java.util.Locale.US, "%.3f", e.getValue()[0])).append('@').append((long) e.getValue()[1]).append('\n');
        }
        return b.toString();
    }
    /** The most used, best first, leaving out `skip`; only apps opened about three times lately or more. */
    static List<String> top(Map<String, double[]> m, long today, java.util.Collection<String> skip, int most) {
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, double[]> e : m.entrySet())
            if (!skip.contains(e.getKey()) && decayed(e.getValue()[0], (long) e.getValue()[1], today) >= 3) keys.add(e.getKey());
        keys.sort((a, b) -> Double.compare(decayed(m.get(b)[0], (long) m.get(b)[1], today), decayed(m.get(a)[0], (long) m.get(a)[1], today)));
        return keys.subList(0, Math.min(most, keys.size()));
    }

    static synchronized void counted(Context c, String key) {
        if (key.endsWith("/")) key = key.substring(0, key.length() - 1);
        long today = Engraving.dayNumber();
        Map<String, double[]> m = parse(Theme.prefs(c).getString("launches", ""));
        double[] was = m.get(key);
        m.put(key, new double[]{was == null ? 1 : bump(was[0], (long) was[1], today), today});
        Theme.prefs(c).edit().putString("launches", write(m, today)).apply();
    }

    static List<String> often(Context c, java.util.Collection<String> skip, int most) {
        return top(parse(Theme.prefs(c).getString("launches", "")), Engraving.dayNumber(), skip, most);
    }

    // ================================================================ live lines (ongoing notices worth a line on Home)

    /** A line on Home for as long as the notice lasts: "Maps · Turn left onto Highland Road". Keeps itself up to date. */
    static final class LiveLines extends LinearLayout {
        private final Theme t;
        private final BroadcastReceiver changed = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { render(); } };
        LiveLines(Context c, Theme t) { super(c); this.t = t; setOrientation(VERTICAL); setVisibility(GONE); }
        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            getContext().registerReceiver(changed, new IntentFilter(Notes.LIVE_CHANGED), Context.RECEIVER_NOT_EXPORTED);
            render();
        }
        @Override protected void onDetachedFromWindow() { try { getContext().unregisterReceiver(changed); } catch (Exception ignored) { /* not registered */ } super.onDetachedFromWindow(); }

        void render() {
            Context c = getContext();
            removeAllViews();
            List<Notes.Live> ls = on(c, LIVE) ? Notes.live() : new ArrayList<>();
            int shown = 0;
            for (Notes.Live l : ls) {
                if (!allowed(c, l.pkg) || shown >= 2) continue;
                LinearLayout r = Ui.column(c);
                android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(); g.setCornerRadius(t.sdp(14));
                g.setColor(t.night ? 0x332c3870 : 0x66f3ecda); g.setStroke(t.dp(1), (t.gold & 0x00ffffff) | 0x99000000); r.setBackground(g);
                r.setPadding(t.sdp(14), t.sdp(10), t.sdp(14), t.sdp(10));
                r.addView(Ui.caps(c, t, "Now  ·  " + l.app, 13, t.sepia));
                r.addView(Ui.ellipsize(Ui.body(c, t, l.line(), 19), 3), Ui.wide(t.dp(2)));
                r.setContentDescription(l.app + ": " + l.line() + ". Tap to open.");
                Steady.tap(r, t, v -> { if (!Notes.send(c, l.open)) open(c, l.pkg); });
                addView(r, Ui.wide(shown == 0 ? 0 : t.sdp(8)));
                shown++;
            }
            setVisibility(shown == 0 ? GONE : VISIBLE);
        }
    }

    /** Which ongoing notices become a live line: directions, rides, transit, timers and stopwatches. */
    static boolean liveWorthy(String pkg, String category) {
        if (android.app.Notification.CATEGORY_NAVIGATION.equals(category) || android.app.Notification.CATEGORY_STOPWATCH.equals(category)) return true;
        for (String p : LIVE_APPS) if (p.equals(pkg)) return true;
        return false;
    }
    private static final String[] LIVE_APPS = {"com.google.android.apps.maps", "com.waze", "me.lyft.android", "com.ubercab", "com.transloc.microtransit",
            "com.google.android.deskclock", "com.android.deskclock", "com.doordash.driverapp", "com.dd.doordash", "com.grubhub.android"};

    /** Opened from Activity code that needs one call: the card for what's playing, or null when it is turned off. */
    static Playing playing(Activity a, Theme t) { return on(a, MUSIC) ? new Playing(a, t) : null; }
}
