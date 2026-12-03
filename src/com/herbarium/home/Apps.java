package com.herbarium.home;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.provider.Telephony;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The apps on the phone, sorted into Herbarium's chapters (the arches on the home screen). */
final class Apps {
    private Apps() {}

    static final class App {
        final String pkg, act, label;
        App(String p, String a, String l) { pkg = p; act = a; label = l; }
        String letter() { String s = label.replaceAll("[^A-Za-z0-9]", ""); return s.isEmpty() ? "·" : s.substring(0, 1).toUpperCase(); }
        /** What a layout remembers it by: the package, or for Herbarium's own (Messages, Acta Diurna…) the screen too. */
        String key() { return Apps.key(pkg, act); }
    }
    static final String SELF = "com.herbarium.home";
    static String key(String pkg, String act) { return SELF.equals(pkg) ? pkg + "/" + act : pkg; }

    static final class Chapter {
        final String name; final List<App> apps = new ArrayList<>();
        Chapter(String n) { name = n; }
    }

    /** Plain names: what's in each chapter, said the ordinary way (the old garden names map onto these). */
    private static final Map<String, String> OLD_NAMES = new java.util.HashMap<>();
    static {
        String[][] pairs = {{"Day-to-day", "Every day"}, {"Banking", "Money"}, {"Voyages", "Travel"}, {"Library", "Reading & TV"}, {"Study", "Work & study"},
                {"Hearth", "House"}, {"Market", "Shopping"}, {"Wellbeing", "Health"}, {"Aux", "Other"}};
        for (String[] p : pairs) OLD_NAMES.put(p[0], p[1]);
    }
    static final String[] NAMES = {"Phone", "Every day", "Money", "Travel", "Reading & TV", "Work & study", "Camera", "House", "Shopping", "Health", "Other"};

    /** The layout from the first Herbarium phone; used when the phone has most of these apps. */
    private static final Object[][] MINE = {
            {"Phone", new String[]{"com.android.contacts", "com.discord", "com.google.android.gm", "com.google.android.apps.messaging", "com.microsoft.office.outlook", "com.android.dialer", "com.google.android.dialer", "com.google.android.contacts"}},
            {"Every day", new String[]{"com.google.android.apps.youtube.music", "com.thetileapp.tile", "com.costarastrology", "com.google.android.apps.maps", "com.anthropic.claude", "org.wikipedia"}},
            {"Money", new String[]{"com.konylabs.capitalone", "com.squareup.cash", "com.discoverfinancial.mobile", "gov.la.omv.lawallet", "com.venmo", "com.google.android.apps.walletnfcrel", "com.vzw.hss.myverizon"}},
            {"Travel", new String[]{"com.airbnb.android", "me.lyft.android", "com.transloc.microtransit"}},
            {"Reading & TV", new String[]{"net.activote.app", "com.amazon.kindle", "com.overdrive.mobile.android.libby", "com.nytimes.android", "com.google.android.apps.nbu.files"}},
            {"Work & study", new String[]{"com.google.android.calendar", "com.desmos.calculator", "com.google.android.apps.docs.editors.docs", "com.google.android.apps.docs", "com.dropbox.android", "com.google.android.keep", "md.obsidian", "com.google.android.apps.docs.editors.sheets", "com.microsoft.teams", "org.readera", "com.ratta.supernote", "com.azure.authenticator", "us.zoom.videomeetings"}},
            {"Camera", new String[]{"com.photo.android.camera", "com.google.android.apps.photos", "com.google.ar.lens"}},
            {"House", new String[]{"com.zehnder.entergy", "com.amazon.storm.lightning.client.aosp", "org.kde.kdeconnect_tp", "com.life360.android.safetymapd", "com.google.android.apps.tycho"}},
            {"Shopping", new String[]{"com.amazon.mShop.android.shopping", "com.dominospizza", "com.yum.pizzahut", "com.walmart.android"}},
            {"Health", new String[]{"com.cvs.launchers.cvs", "epic.mychart.android"}},
            {"Other", new String[]{"com.google.android.calculator", "com.google.android.deskclock", "com.android.vending", "com.android.settings", "com.google.android.apps.accessibility.voiceaccess", "com.yahoo.mobile.client.android.mail"}},
    };
    private static final Set<String> HIDDEN = new HashSet<>(Arrays.asList("com.esc.browser.dev", "org.fdroid.fdroid", "com.google.android.apps.adm",
            "org.mozilla.firefox", "com.google.android.googlequicksearchbox", "com.google.android.apps.chromecast.app", "com.google.android.videos",
            "com.yamaha.av.musiccastcontroller", "com.nimblerx", "com.podcast.podcasts", "com.shift.devicemanager", "com.herbarium.phone", "com.herbarium.clausus"));

    static List<App> all(Context c) {
        PackageManager pm = c.getPackageManager();
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        List<App> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // when Herbarium is the phone's texting or calling app, its own Messages and Phone stand in for the old ones
        Set<String> replaced = new HashSet<>();
        if (Texts.isDefault(c)) {
            out.add(new App(c.getPackageName(), MessagesActivity.class.getName(), "Messages"));
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("smsto:1")), 0)) replaced.add(r.activityInfo.packageName);
        }
        if (c.getPackageName().equals(defaultDialer(c))) {
            out.add(new App(c.getPackageName(), DialActivity.class.getName(), "Phone"));
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_DIAL), 0)) replaced.add(r.activityInfo.packageName);
        }
        out.add(new App(c.getPackageName(), ActaActivity.class.getName(), "Acta Diurna"));
        if (Daily.allowed(c, Daily.WIKIPEDIA))      // (not while Clausus is holding the Wikipedia app back)
            out.add(new App(c.getPackageName(), EncyclopediaActivity.class.getName(), "Encyclopedia"));   // Wikipedia's articles, read in Herbarium     // the day's papers, read in Herbarium
        if (android.os.Build.VERSION.SDK_INT >= 31) out.add(new App(c.getPackageName(), TvActivity.class.getName(), "Television"));   // (its Bluetooth permissions are Android 12+)   // Bluetooth: works when the Wi-Fi doesn't
        replaced.remove(c.getPackageName());
        replaced.remove("com.google.android.contacts"); replaced.remove("com.android.contacts");   // Contacts also dials; keep it
        for (ResolveInfo r : pm.queryIntentActivities(main, 0)) {
            String pkg = r.activityInfo.packageName;
            if (pkg.equals(c.getPackageName()) || replaced.contains(pkg) || !seen.add(pkg)) continue;
            out.add(new App(pkg, r.activityInfo.name, String.valueOf(r.loadLabel(pm))));
        }
        Collator col = Collator.getInstance();
        out.sort((a, b) -> col.compare(a.label, b.label));
        return out;
    }

    /** Chapters: the person's own layout if saved, else the first phone's layout, else sorted by kind of app. Hidden apps left out. */
    static List<Chapter> chapters(Context c, List<App> apps) { return chapters(c, apps, hidden(c)); }

    /** The same, with `hidden` left out (none, when the whole layout is about to be saved, hidden apps included). */
    static List<Chapter> chapters(Context c, List<App> apps, Set<String> hidden) {
        Map<String, App> byKey = new HashMap<>();
        List<String> keys = new ArrayList<>();
        for (App a : apps) { byKey.put(a.key(), a); keys.add(a.key()); }
        Map<String, String> place = saved(c);
        if (place.isEmpty()) {
            int known = 0;
            for (Object[] ch : MINE) for (String p : (String[]) ch[1]) if (byKey.containsKey(p)) known++;
            if (known >= 10) for (Object[] ch : MINE) for (String p : (String[]) ch[1]) place.put(p, (String) ch[0]);
        }
        String dialer = defaultDialer(c), sms = Telephony.Sms.getDefaultSmsPackage(c);
        Map<String, String> fallback = new HashMap<>();
        for (App a : apps) if (!place.containsKey(a.key()))
            fallback.put(a.key(), TvActivity.class.getName().equals(a.act) || ActaActivity.class.getName().equals(a.act) || EncyclopediaActivity.class.getName().equals(a.act) ? "Reading & TV" : guess(c, a, dialer, sms));
        List<Chapter> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : layout(keys, place, hidden, HIDDEN, fallback).entrySet()) {
            Chapter ch = new Chapter(e.getKey());
            for (String k : e.getValue()) ch.apps.add(byKey.get(k));
            out.add(ch);
        }
        return out;
    }

    /**
     * Which chapter each app goes in (pure; checked in tests/Checks.java). `keys` in the order shown; `place` the saved
     * layout (key → chapter, old names allowed); `hidden` the person's hidden apps; `builtin` Herbarium's own short list
     * of apps kept off Home unless placed; `fallback` where an unplaced app goes. Chapters in the usual order, empty ones left out.
     */
    static LinkedHashMap<String, List<String>> layout(List<String> keys, Map<String, String> place, Set<String> hidden, Set<String> builtin, Map<String, String> fallback) {
        LinkedHashMap<String, List<String>> chs = new LinkedHashMap<>();
        for (String n : NAMES) chs.put(n, new ArrayList<>());
        for (String k : keys) {
            if (hidden.contains(k)) continue;
            String ch = place.get(k);
            if (ch == null && builtin.contains(k)) continue;
            ch = ch == null ? fallback.getOrDefault(k, "Other") : plainName(ch);
            List<String> target = chs.get(ch);
            if (target == null) { target = new ArrayList<>(); chs.put(ch, target); }
            target.add(k);
        }
        chs.values().removeIf(List::isEmpty);
        return chs;
    }

    /** A chapter's plain name (layouts saved before the plain names used the old garden ones). */
    static String plainName(String ch) { return OLD_NAMES.getOrDefault(ch, ch); }

    /** The whole layout as it stands, ready to save: every app shown, plus what was saved for apps not on the phone now. */
    static Map<String, String> snapshot(Map<String, List<String>> layout, Map<String, String> saved) {
        Map<String, String> out = new HashMap<>();
        for (Map.Entry<String, String> e : saved.entrySet()) out.put(e.getKey(), plainName(e.getValue()));
        for (Map.Entry<String, List<String>> e : layout.entrySet()) for (String k : e.getValue()) out.put(k, e.getKey());
        return out;
    }

    /** Home's favourites with one app put on (up to `max`) or taken off (pure). */
    static List<String> toggle(List<String> favs, String key, int max) {
        List<String> out = new ArrayList<>(favs);
        if (!out.remove(key) && out.size() < max) out.add(key);
        return out;
    }

    // ---------------- the person's own arrangement (Settings, Home and look), kept in prefs

    static final int MOST_ON_HOME = 4;
    /** Counts changes, so Home knows to sort the apps again when it comes back. */
    static volatile int changes;

    static Map<String, String> saved(Context c) {
        Map<String, String> place = new HashMap<>();
        String saved = Theme.prefs(c).getString("chapters", "");
        if (saved.isEmpty()) return place;
        try {
            JSONObject o = new JSONObject(saved);
            for (java.util.Iterator<String> it = o.keys(); it.hasNext(); ) {
                String ch = it.next(); JSONArray arr = o.getJSONArray(ch);
                for (int i = 0; i < arr.length(); i++) place.put(arr.getString(i), plainName(ch));
            }
        } catch (Exception x) { Problems.note("Apps.saved", x); }
        return place;
    }

    /** Apps the person has hidden, or kept on Home, that are no longer on the phone: forgotten (from Settings, with every app read). */
    static void forgetGone(Context c, List<App> all) {
        Set<String> there = new HashSet<>(), pkgs = new HashSet<>();
        for (App a : all) { there.add(a.key()); pkgs.add(a.pkg); }
        for (String k : favourites(c)) if (k.startsWith(Daily.SHORTCUT) && pkgs.contains(Daily.pkgOf(k))) there.add(k);   // an app's shortcut: kept while the app is
        List<String> favs = favourites(c); Set<String> hid = hidden(c);
        if (favs.removeIf(k -> !there.contains(k))) setFavourites(c, favs);
        if (hid.removeIf(k -> !there.contains(k))) { Theme.prefs(c).edit().putStringSet("hiddenApps", hid).apply(); changes++; }
    }

    /** Whether the chapters differ from how Herbarium sorted them. */
    static boolean arranged(Context c) { return Theme.prefs(c).contains("chapters") || !hidden(c).isEmpty(); }

    static Set<String> hidden(Context c) { return new HashSet<>(Theme.prefs(c).getStringSet("hiddenApps", new HashSet<>())); }

    static List<String> favourites(Context c) {
        List<String> out = new ArrayList<>();
        for (String k : Theme.prefs(c).getString("homeApps", "").split("\n")) if (!k.isEmpty()) out.add(k);
        return out;
    }

    static void setFavourites(Context c, List<String> keys) {
        List<String> before = favourites(c);
        Theme.prefs(c).edit().putString("homeApps", String.join("\n", keys)).apply(); changes++;
        Set<String> pkgs = new HashSet<>();                 // shortcuts kept on Home are pinned, so a recent one doesn't rotate away
        for (List<String> l : java.util.Arrays.asList(before, keys)) for (String k : l) if (k.startsWith(Daily.SHORTCUT)) pkgs.add(Daily.pkgOf(k));
        if (!pkgs.isEmpty()) { Context app = c.getApplicationContext(); new Thread(() -> { for (String p : pkgs) Daily.pin(app, p, keys); }, "pin").start(); }
    }

    /** Put an app in another chapter. The first change writes down the whole layout, so nothing else moves. */
    static void move(Context c, String key, String chapter) {
        List<App> all = all(c);
        Map<String, List<String>> now = new LinkedHashMap<>();
        // hidden apps too, so that shown again, each goes back where it was
        for (Chapter ch : chapters(c, all, new HashSet<>())) { List<String> ks = new ArrayList<>(); for (App a : ch.apps) ks.add(a.key()); now.put(ch.name, ks); }
        Map<String, String> place = snapshot(now, saved(c));
        place.put(key, chapter);
        Map<String, JSONArray> by = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : place.entrySet()) by.computeIfAbsent(e.getValue(), k -> new JSONArray()).put(e.getKey());
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, JSONArray> e : by.entrySet()) o.put(e.getKey(), e.getValue());
            Theme.prefs(c).edit().putString("chapters", o.toString()).apply(); changes++;
        } catch (Exception x) { Problems.note("Apps.move", x); }
    }

    static void hide(Context c, String key, boolean hide) {
        Set<String> h = hidden(c);
        if (hide) h.add(key); else h.remove(key);
        Theme.prefs(c).edit().putStringSet("hiddenApps", h).apply(); changes++;
    }

    /** Back to the layout Herbarium chose: no saved chapters, nothing hidden (the apps on Home stay). */
    static void reset(Context c) { Theme.prefs(c).edit().remove("chapters").remove("hiddenApps").apply(); changes++; }

    /** Each chapter keeps its own plate wherever it sits (its place in the usual order; another name, a steady number). */
    static int plateIndex(String name) {
        for (int i = 0; i < NAMES.length; i++) if (NAMES[i].equals(name)) return i;
        return NAMES.length + Math.floorMod(name.hashCode(), 7);
    }

    /** The phone's own apps for calling, messages and contacts (Caretaken mode shows only these). */
    static String dialer(Context c) { String d = defaultDialer(c); return d == null ? "" : d; }
    static String messages(Context c) {
        if (Texts.isDefault(c)) return c.getPackageName();
        String s = android.provider.Telephony.Sms.getDefaultSmsPackage(c); return s == null ? "" : s;
    }
    static String contacts(Context c) {
        android.content.pm.ResolveInfo r = c.getPackageManager().resolveActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS), 0);
        return r == null || r.activityInfo == null ? "" : r.activityInfo.packageName;
    }

    private static String defaultDialer(Context c) {
        try { android.telecom.TelecomManager tm = c.getSystemService(android.telecom.TelecomManager.class); return tm == null ? null : tm.getDefaultDialerPackage(); }
        catch (Exception e) { return null; }
    }

    /** Where an app goes when nobody has placed it: by what kind of app it says it is. */
    private static String guess(Context c, App a, String dialer, String sms) {
        String p = a.pkg;
        if (p.equals(dialer) || p.equals(sms) || p.contains("contacts") || p.contains("dialer") || p.contains("messaging") || p.endsWith(".mms")) return "Phone";
        if (p.contains("camera") || p.contains("gallery") || p.contains("photos")) return "Camera";
        if (p.contains("bank") || p.contains("wallet") || p.contains("pay")) return "Money";
        try {
            ApplicationInfo ai = c.getPackageManager().getApplicationInfo(p, 0);
            switch (ai.category) {
                case ApplicationInfo.CATEGORY_SOCIAL: return "Phone";
                case ApplicationInfo.CATEGORY_MAPS: return "Travel";
                case ApplicationInfo.CATEGORY_NEWS: case ApplicationInfo.CATEGORY_AUDIO: case ApplicationInfo.CATEGORY_VIDEO: return "Reading & TV";
                case ApplicationInfo.CATEGORY_PRODUCTIVITY: return "Work & study";
                case ApplicationInfo.CATEGORY_IMAGE: return "Camera";
                case ApplicationInfo.CATEGORY_ACCESSIBILITY: return "Health";
                default: break;
            }
        } catch (Exception x) { Problems.note("Apps.guess", x); }
        return "Other";
    }

    static void launch(Context c, App a) { launch(c, a, null); }

    /** Open an app; from a row on screen, it grows out of that row (as Android's own launchers do). */
    static void launch(Context c, App a, android.view.View from) {
        Daily.counted(c, a.key());          // which apps are used most (kept on the phone, for "Often opened")
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(a.pkg, a.act).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        android.os.Bundle opts = null;
        if (from != null && from.getWidth() > 0)
            opts = android.app.ActivityOptions.makeClipRevealAnimation(from, 0, 0, from.getWidth(), from.getHeight()).toBundle();
        try { c.startActivity(i, opts); }
        catch (Exception e) {
            Intent l = c.getPackageManager().getLaunchIntentForPackage(a.pkg);
            if (l != null) c.startActivity(l.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
    }
}
