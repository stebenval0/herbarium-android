package com.herbarium.home;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * Updates from the download link: once a day Herbarium reads latest.json
 * ({"code": 3, "version": "2.1", "apk": "https://…/Herbarium-2.1.apk", "sha256": "…", "notes": "…"}),
 * and if it's newer, the Accessibility page offers "Update Herbarium". The download must match its fingerprint.
 */
final class Updater {
    private Updater() {}
    static final String DEFAULT_URL = "https://github.com/stebenval0/herbarium-android/releases/latest/download/latest.json";

    /** While Herbarium installs its own update, Clausus lets Android's installer screens through (see Guard). */
    static void openWindow(Context c) { Guard.allow(c, "update"); }

    static String url(Context c) { return Theme.prefs(c).getString("updateUrl", DEFAULT_URL); }

    static long myCode(Context c) {
        try { PackageInfo p = c.getPackageManager().getPackageInfo(c.getPackageName(), 0); return p.getLongVersionCode(); } catch (Exception e) { return 0; }
    }

    /** The newer release on offer, or null. Checks at most once a day unless forced (background thread). */
    static JSONObject available(Context c, boolean force) {
        try {
            long last = Theme.prefs(c).getLong("updateChecked", 0);
            if (force || System.currentTimeMillis() - last > 86_400_000L) {
                JSONObject j = new JSONObject(new String(fetch(url(c)), "UTF-8"));
                Theme.prefs(c).edit().putString("updateInfo", j.toString()).putLong("updateChecked", System.currentTimeMillis()).apply();
            }
            JSONObject j = new JSONObject(Theme.prefs(c).getString("updateInfo", "{}"));
            return j.optLong("code") > myCode(c) && j.optString("apk").startsWith("https://") ? j : null;
        } catch (Exception e) { return null; }
    }

    /** Once a day (from Guard, when the screen comes on): a quiet notice if a newer Herbarium is out. Never installs by itself. */
    private static final int NOTICE = 7301;       // (7201 is the call notice)
    static void dailyCheck(Context c) {
        new Thread(() -> {
            JSONObject rel = available(c, false);
            android.app.NotificationManager nm = c.getSystemService(android.app.NotificationManager.class);
            if (nm == null) return;
            if (rel == null) { nm.cancel(NOTICE); return; }
            long code = rel.optLong("code");
            if (Theme.prefs(c).getLong("updateNotified", 0) == code) return;      // once per version, not every time the screen comes on
            Theme.prefs(c).edit().putLong("updateNotified", code).apply();
            if (nm.getNotificationChannel("updates") == null)
                nm.createNotificationChannel(new android.app.NotificationChannel("updates", "Herbarium updates", android.app.NotificationManager.IMPORTANCE_LOW));
            android.app.PendingIntent open = android.app.PendingIntent.getActivity(c, NOTICE, new android.content.Intent(c, AccessActivity.class).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK), android.app.PendingIntent.FLAG_IMMUTABLE);
            nm.notify(NOTICE, new android.app.Notification.Builder(c, "updates").setSmallIcon(android.R.drawable.stat_sys_download_done)
                    .setContentTitle("Herbarium " + rel.optString("version", "update") + " is ready")
                    .setContentText(Care.on(c) ? "For helpers: Settings → Check for an update" : "Settings → Check for an update")
                    .setContentIntent(open).setAutoCancel(true).build());
        }).start();
    }

    /**
     * Download to a file in the cache in 64 KB pieces, check the fingerprint as it arrives, then stream the file into
     * Android's installer. The APK is never held in memory, so a big update can't run a budget phone out of heap.
     * Returns "" or what went wrong.
     */
    static String install(Context c, JSONObject rel) {
        File apk = new File(c.getCacheDir(), "update.apk");
        try {
            String sha = download(rel.getString("apk"), apk);
            if (!sha.equalsIgnoreCase(rel.optString("sha256"))) return "the download didn't match its fingerprint";
            openWindow(c);
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(c.getPackageName());
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id); InputStream in = new FileInputStream(apk)) {
                try (OutputStream o = s.openWrite("herbarium.apk", 0, apk.length())) {
                    byte[] buf = new byte[65536]; int n; while ((n = in.read(buf)) > 0) o.write(buf, 0, n); s.fsync(o);
                }
                Intent done = new Intent(c, UpdateResult.class);
                PendingIntent p = PendingIntent.getBroadcast(c, id, done, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                s.commit(p.getIntentSender());
            }
            return "";
        } catch (Exception e) { return String.valueOf(e.getMessage()); }
        finally { apk.delete(); }
    }

    /**
     * Reinstall Herbarium over itself through Android's installer (the same version). Android 13+ restricts some switches
     * (accessibility, notification access) for apps that arrived as a downloaded file; an app installed through the
     * installer isn't treated that way. The phone asks the person to confirm once. Returns "" or what went wrong.
     */
    static String reinstallSelf(Context c) {
        try {
            File apk = new File(c.getApplicationInfo().sourceDir);
            PackageInstaller pi = c.getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(c.getPackageName());
            if (android.os.Build.VERSION.SDK_INT >= 33) sp.setPackageSource(PackageInstaller.PACKAGE_SOURCE_STORE);
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id); InputStream in = new FileInputStream(apk)) {
                try (OutputStream o = s.openWrite("herbarium.apk", 0, apk.length())) {
                    byte[] buf = new byte[65536]; int n; while ((n = in.read(buf)) > 0) o.write(buf, 0, n); s.fsync(o);
                }
                Intent done = new Intent(c, UpdateResult.class);
                PendingIntent p = PendingIntent.getBroadcast(c, id, done, PendingIntent.FLAG_MUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
                Guard.allow(c, "update");
                s.commit(p.getIntentSender());
            }
            Theme.prefs(c).edit().putBoolean("reinstalledSelf", true).apply();
            return "";
        } catch (Exception e) { return String.valueOf(e.getMessage()); }
    }

    static final int MAX_HOPS = 5;
    static final long MAX_APK = 200L * 1024 * 1024;     // past this the download stops; a real release is far smaller
    static final int MAX_JSON = 64 * 1024;

    /**
     * Where to go after one answer from the server: the next https address, or an exception saying why not.
     * Only https is followed, a redirect must name where it goes, and after MAX_HOPS redirects we give up.
     * Pure so tests/Checks.java can exercise it.
     */
    static String nextHop(String from, String location, int hops) throws Exception {
        if (location == null || location.isEmpty()) throw new Exception("the download link redirected nowhere");
        if (hops >= MAX_HOPS) throw new Exception("too many redirects");
        String to = new URL(new URL(from), location).toString();      // a relative Location is resolved against the page it came from
        if (!to.startsWith("https://")) throw new Exception("the download link left https; refused");
        return to;
    }

    /** Open an https address, following at most MAX_HOPS https redirects. The caller reads and disconnects. */
    private static HttpURLConnection open(String url) throws Exception {
        if (url == null || !url.startsWith("https://")) throw new Exception("the download link isn't https; refused");
        for (int hops = 0; ; hops++) {
            HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
            h.setInstanceFollowRedirects(false); h.setConnectTimeout(10000); h.setReadTimeout(60000); h.setRequestProperty("User-Agent", "Herbarium/2");
            int code = h.getResponseCode();
            if (code >= 300 && code < 400) {     // GitHub sends release files via a redirect
                String loc = h.getHeaderField("Location"); h.disconnect();
                url = nextHop(url, loc, hops); continue;
            }
            if (code != 200) { h.disconnect(); throw new Exception("the download link said " + code); }
            return h;
        }
    }

    /** Small things (latest.json): read into memory, with a ceiling. */
    private static byte[] fetch(String url) throws Exception {
        HttpURLConnection h = open(url);
        try (InputStream in = h.getInputStream()) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > MAX_JSON) throw new Exception("the update notice is too big"); }
            return b.toByteArray();
        } finally { h.disconnect(); }
    }

    /** The APK: straight to a file, hashing on the way. Returns the SHA-256 in hex. Deletes the file on failure. */
    private static String download(String url, File to) throws Exception {
        HttpURLConnection h = open(url);
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        long total = 0;
        try (InputStream in = h.getInputStream(); OutputStream o = new FileOutputStream(to)) {
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) {
                total += n;
                if (total > MAX_APK) throw new Exception("the download is bigger than any Herbarium; stopped");
                md.update(buf, 0, n); o.write(buf, 0, n);
            }
        } catch (Exception e) { to.delete(); throw e; }
        finally { h.disconnect(); }
        StringBuilder hex = new StringBuilder(); for (byte b : md.digest()) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    /** Android tells us how the install went; if it needs the person's OK, show its screen. */
    public static class UpdateResult extends android.content.BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                openWindow(c);
                @SuppressWarnings("deprecation") Intent confirm = android.os.Build.VERSION.SDK_INT >= 33 ? i.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class) : i.getParcelableExtra(Intent.EXTRA_INTENT);   // (the typed form is Android 13+)
                if (confirm != null) c.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }
        }
    }
}
