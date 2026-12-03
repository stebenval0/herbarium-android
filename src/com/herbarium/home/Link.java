package com.herbarium.home;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Herbarium Link, the phone's side: the phone and the computer as one system (computer/herbarium-link is the other
 * side). The phone always starts: it syncs a moment after its notifications or calls change, about once a minute
 * while the screen is on, and every quarter hour or so while it's off. Each sync tells the computer the summary,
 * the calls to return and the battery, and brings back what the computer wants done: a text to send, words for the
 * clipboard, or "ring" to find the phone.
 *
 * Paired over USB by herbarium-link-pair (Pair --es linkHost --ei linkPort --es linkKey --es linkPin). It talks HTTPS
 * to that computer only: the certificate must match the pin taken at pairing, whatever the address.
 */
final class Link {
    private Link() {}

    private static final ExecutorService net = Executors.newSingleThreadExecutor();
    private static Handler h;
    private static Handler h() { if (h == null) h = new Handler(Looper.getMainLooper()); return h; }
    private static final Runnable[] soon = new Runnable[1];
    private static boolean screenLoop;
    private static Runnable loop;          // the one while-the-screen-is-on loop (a new screen-on replaces it)
    private static MediaPlayer ringing;

    static boolean paired(Context c) { return !Theme.prefs(c).getString("linkKey", "").isEmpty(); }

    static void pair(Context c, String host, int port, String key, String pin) {
        Theme.prefs(c).edit().putString("linkHost", host).putInt("linkPort", port).putString("linkKey", key).putString("linkPin", pin.toLowerCase(java.util.Locale.ROOT)).apply();
        shareTarget(c, true);
        soon(c);
    }

    static void unpair(Context c) { Theme.prefs(c).edit().remove("linkHost").remove("linkPort").remove("linkKey").remove("linkPin").remove("linkSeen").apply(); shareTarget(c, false); }

    /** "The computer" shows in the phone's share list only while there is a computer to send to. */
    private static void shareTarget(Context c, boolean on) {
        c.getPackageManager().setComponentEnabledSetting(new android.content.ComponentName(c, ShareActivity.class),
                on ? android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED : android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                android.content.pm.PackageManager.DONT_KILL_APP);
    }

    /** A sync in a few seconds (several changes in a row make one sync). */
    static void soon(Context c) {
        if (!paired(c) || Care.on(c)) return;
        Context app = c.getApplicationContext();
        if (soon[0] != null) h().removeCallbacks(soon[0]);
        soon[0] = () -> { soon[0] = null; net.execute(() -> sync(app, null, null)); };
        h().postDelayed(soon[0], 4000);
    }

    /** The screen came on: sync now and about once a minute until it goes off. */
    static void screen(Context c, boolean on) {
        if (!paired(c) || Care.on(c)) return;
        Context app = c.getApplicationContext();
        screenLoop = on;
        if (loop != null) h().removeCallbacks(loop);
        if (on) {
            loop = new Runnable() { @Override public void run() {
                if (!screenLoop) return;
                net.execute(() -> sync(app, null, null));
                h().postDelayed(this, 60_000);
            } };
            h().post(loop);
        } else later(app);
    }

    /** While the screen is off: one sync in about a quarter of an hour (the phone may make it later to save battery). */
    static void later(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        if (am == null || !paired(c)) return;
        PendingIntent p = PendingIntent.getBroadcast(c, 7601, new Intent(c, Due.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + 15 * 60_000L, p);
    }

    public static class Due extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            PendingResult r = goAsync();
            Context app = c.getApplicationContext();
            net.execute(() -> { try { sync(app, null, null); } finally { later(app); r.finish(); } });
        }
    }

    /** Send the phone's clipboard (the person tapped "Send to the computer"; the phone allows reading it only then). */
    static void sendClipboard(Context c, Runnable after) {
        ClipboardManager cm = c.getSystemService(ClipboardManager.class);
        CharSequence words = null;
        if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) words = cm.getPrimaryClip().getItemAt(0).coerceToText(c);
        sendWords(c, words == null ? "" : words.toString(), after);
    }

    /** Words for the computer's clipboard (from the share list, without touching the phone's own clipboard). */
    static void sendWords(Context c, String w, Runnable after) {
        Context app = c.getApplicationContext();
        net.execute(() -> { boolean ok = !w.isEmpty() && sync(app, w, null); Theme.prefs(app).edit().putBoolean("linkLastOk", ok).commit(); if (after != null) after.run(); });
    }

    /** Ask the computer to do one of the things it allows by name (remote-on, remote-off, lock). */
    static void ask(Context c, String what, Runnable after) {
        Context app = c.getApplicationContext();
        net.execute(() -> { sync(app, null, what); if (after != null) h().post(after); });
    }

    /** What the computer said last: {"remote": bool, "name": "garden"}, or null. */
    static JSONObject computer(Context c) {
        try { return new JSONObject(Theme.prefs(c).getString("linkComputer", "")); } catch (Exception e) { return null; }
    }

    static long lastSeen(Context c) { return Theme.prefs(c).getLong("linkSeen", 0); }

    // ---------------------------------------------------------------- the sync itself (never on the main thread)

    private static synchronized boolean sync(Context c, String clip, String askFor) {
        if (!paired(c) || Care.on(c)) return false;
        SharedPreferences p = Theme.prefs(c);
        try {
            JSONObject out = new JSONObject();
            out.put("model", android.os.Build.MODEL);
            android.os.BatteryManager bm = c.getSystemService(android.os.BatteryManager.class);
            if (bm != null) out.put("battery", bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY));
            JSONArray lines = new JSONArray();
            Summary s = Summary.of(c);
            if (!s.headline.isEmpty()) for (String l : s.headline.split("\n")) lines.put(l);
            out.put("summary", lines);
            JSONArray calls = new JSONArray();
            for (Missed.Call m : Missed.waiting(c)) calls.put(new JSONObject().put("name", m.name).put("number", m.number).put("at", m.at));
            out.put("calls", calls);
            out.put("done", new JSONArray(p.getString("linkDone", "[]")));
            if (clip != null) out.put("clip", clip);
            if (askFor != null) out.put("asks", new JSONArray().put(askFor));
            JSONObject in = post(c, "/v1/sync", out.toString().getBytes("UTF-8"), "application/json", null);
            if (in == null) return false;
            p.edit().putString("linkDone", "[]").putLong("linkSeen", System.currentTimeMillis())
                    .putString("linkComputer", in.optJSONObject("computer") == null ? "" : in.optJSONObject("computer").toString()).apply();
            JSONArray actions = in.optJSONArray("actions");
            JSONArray done = new JSONArray();
            for (int i = 0; actions != null && i < actions.length(); i++) {
                JSONObject a = actions.getJSONObject(i);
                if (act(c, a)) done.put(a.optString("id"));
            }
            if (done.length() > 0) p.edit().putString("linkDone", done.toString()).apply();   // told to the computer next time
            return true;
        } catch (Exception x) { Problems.note("Link.sync", x); return false; }
    }

    /** One thing the computer asked for. True once it's done (so the computer stops asking). */
    private static boolean act(Context c, JSONObject a) {
        switch (a.optString("type")) {
            case "text": {
                String to = a.optString("to"), body = a.optString("body");
                if (Calls.norm(to).length() < 3 || body.isEmpty()) return true;     // nothing sensible to send: drop it
                return Texts.send(c, to, body) != null;
            }
            case "clip": {
                String words = a.optString("body");
                h().post(() -> {
                    ClipboardManager cm = c.getSystemService(ClipboardManager.class);
                    if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("From the computer", words));
                });
                return true;
            }
            case "ring": h().post(() -> ring(c)); return true;
            default: return true;          // something newer than this phone knows: let it go
        }
    }

    /** "Where's my phone?": the alarm sound, loud, for a minute, with a notice to stop it. */
    static void ring(Context c) {
        stopRing();
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm != null) {
            nm.createNotificationChannel(new NotificationChannel("link-ring", "Finding the phone", NotificationManager.IMPORTANCE_HIGH));
            PendingIntent stop = PendingIntent.getBroadcast(c, 7602, new Intent(c, Stop.class), PendingIntent.FLAG_IMMUTABLE);
            nm.notify(7603, new Notification.Builder(c, "link-ring").setSmallIcon(R.drawable.ic_herbarium)
                    .setContentTitle("Here I am").setContentText("The computer is looking for this phone. Tap to stop.")
                    .setContentIntent(stop).setDeleteIntent(stop).setAutoCancel(true).setCategory(Notification.CATEGORY_ALARM).build());
        }
        try {
            MediaPlayer m = new MediaPlayer();
            m.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
            m.setDataSource(c, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) != null ? RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE));
            m.setLooping(true); m.prepare(); m.start();
            ringing = m;
            h().postDelayed(Link::stopRing, 60_000);
        } catch (Exception x) { Problems.note("Link.ring", x); }
    }

    static void stopRing() {
        MediaPlayer m = ringing; ringing = null;
        if (m != null) { try { m.stop(); m.release(); } catch (Exception x) { Problems.note("Link.stopRing", x); } }
    }

    public static class Stop extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            stopRing();
            NotificationManager nm = c.getSystemService(NotificationManager.class); if (nm != null) nm.cancel(7603);
        }
    }

    /** Send a file to the computer (from the share sheet). Returns the name it was saved under, or null. */
    static String sendFile(Context c, String name, InputStream in) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[65536]; int n;
            while ((n = in.read(buf)) > 0) { b.write(buf, 0, n); if (b.size() > 60 * 1024 * 1024) return null; }
            JSONObject r = post(c, "/v1/file", b.toByteArray(), "application/octet-stream", name);
            return r == null ? null : r.optString("saved", name);
        } catch (Exception x) { Problems.note("Link.sendFile", x); return null; }
    }

    // ---------------------------------------------------------------- HTTPS to the paired computer only

    /** POST to the computer: over Wi-Fi first, then over the USB cable (adb reverse). Null when neither answers. */
    private static JSONObject post(Context c, String path, byte[] body, String type, String fileName) {
        SharedPreferences p = Theme.prefs(c);
        int port = p.getInt("linkPort", 7462);
        for (String host : new String[]{p.getString("linkHost", ""), "127.0.0.1"}) {
            if (host.isEmpty()) continue;
            HttpsURLConnection k = null;
            try {
                k = (HttpsURLConnection) new URL("https://" + host + ":" + port + path).openConnection();
                k.setSSLSocketFactory(pinned(p.getString("linkPin", "")).getSocketFactory());
                k.setHostnameVerifier((name, session) -> true);       // the pinned certificate is the check, not the address
                k.setConnectTimeout(4000); k.setReadTimeout(20000);
                k.setRequestMethod("POST"); k.setDoOutput(true);
                k.setRequestProperty("Authorization", "Bearer " + p.getString("linkKey", ""));
                k.setRequestProperty("Content-Type", type);
                if (fileName != null) k.setRequestProperty("X-Name", fileName.replaceAll("[\\r\\n]", " "));
                k.setFixedLengthStreamingMode(body.length);
                try (OutputStream o = k.getOutputStream()) { o.write(body); }
                if (k.getResponseCode() != 200) continue;
                ByteArrayOutputStream r = new ByteArrayOutputStream();
                try (InputStream in = k.getInputStream()) { byte[] buf = new byte[8192]; int n; while ((n = in.read(buf)) > 0) r.write(buf, 0, n); }
                return new JSONObject(r.toString("UTF-8"));
            } catch (Exception e) {
                // not reachable this way (another network, the cable not in): try the next
            } finally { if (k != null) k.disconnect(); }
        }
        return null;
    }

    /** Trust exactly one certificate: the computer's, by the SHA-256 of its DER bytes. */
    private static SSLContext pinned(String pin) throws Exception {
        TrustManager tm = new X509TrustManager() {
            public void checkClientTrusted(X509Certificate[] ch, String a) throws java.security.cert.CertificateException { throw new java.security.cert.CertificateException("no"); }
            public void checkServerTrusted(X509Certificate[] ch, String a) throws java.security.cert.CertificateException {
                if (ch == null || ch.length == 0) throw new java.security.cert.CertificateException("no certificate");
                try {
                    if (!matches(pin, MessageDigest.getInstance("SHA-256").digest(ch[0].getEncoded())))
                        throw new java.security.cert.CertificateException("not the paired computer");
                } catch (java.security.NoSuchAlgorithmException e) { throw new java.security.cert.CertificateException(e); }
            }
            public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
        };
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, new TrustManager[]{tm}, null);
        return ctx;
    }

    /** The pin check (checked in tests/Checks.java): the hex of the digest, compared in constant time. */
    static boolean matches(String pin, byte[] digest) {
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b));
        return pin != null && pin.length() == 64 && MessageDigest.isEqual(pin.getBytes(), hex.toString().getBytes());
    }
}
