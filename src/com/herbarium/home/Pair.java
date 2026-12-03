package com.herbarium.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Pairing with the computer, sent over adb only (this receiver requires the DUMP permission, which the adb
 * shell has and ordinary apps don't):
 *   am broadcast -n com.herbarium.home/.Pair --es host 192.168.1.170 --ei port 7461 --es token XXXX
 * The computer can't be changed while a block is running.
 */
public class Pair extends BroadcastReceiver {
    @Override public void onReceive(Context c, Intent i) {
        if (i.hasExtra("linkKey")) {        // herbarium-link-pair: the computer's address, the shared key and its certificate's fingerprint
            String pin = i.getStringExtra("linkPin");
            if (pin == null || !pin.matches("[0-9a-fA-F]{64}")) { setResultData("link: bad pin"); return; }
            Link.pair(c, i.getStringExtra("linkHost"), i.getIntExtra("linkPort", 7462), i.getStringExtra("linkKey"), pin);
            setResultData("linked"); return;
        }
        if (i.getBooleanExtra("linkRing", false)) { Link.ring(c); setResultData("ringing"); return; }      // testing
        if (i.getBooleanExtra("shade", false)) { Guard.openShade(); setResultData("shade"); return; }   // for testing over adb
        if (i.hasExtra("ear")) { Theme.prefs(c).edit().putString("ear", i.getStringExtra("ear")).apply(); setResultData("ear"); return; }   // "own" or "auto"
        if (i.hasExtra("smsIn")) {          // testing, nothing sent: "number|words" filed as a text that just arrived (adb only)
            String[] f = i.getStringExtra("smsIn").split("\\|", 2);
            android.content.ContentValues v = new android.content.ContentValues();
            v.put("address", f[0]); v.put("body", f.length > 1 ? f[1] : ""); v.put("date", System.currentTimeMillis()); v.put("read", 0); v.put("seen", 0); v.put("type", 1);
            android.net.Uri u = null;
            try { u = c.getContentResolver().insert(android.provider.Telephony.Sms.Inbox.CONTENT_URI, v); } catch (Exception e) { setResultData("smsIn failed: " + e); return; }
            Texts.changed(c);
            setResultData("smsIn " + u); return;
        }
        if (i.hasExtra("smsTest")) {        // testing: "number|words", sent `smsTimes` times through the same path as Send
            String[] f = i.getStringExtra("smsTest").split("\\|", 2);
            int times = i.getIntExtra("smsTimes", 1);
            PendingResult pr = goAsync();
            new Thread(() -> {
                int ok = 0;
                for (int k = 0; k < times; k++) if (Texts.send(c.getApplicationContext(), f[0], f[1] + (times > 1 ? " #" + (k + 1) : "")) != null) ok++;
                pr.setResultData("sms queued " + ok + "/" + times); pr.finish();
            }).start();
            return;
        }
        if (i.hasExtra("threadTiming")) {   // testing: what opening one conversation costs
            long th = i.getLongExtra("threadTiming", 1);
            PendingResult pr = goAsync();
            new Thread(() -> {
                long t0 = android.os.SystemClock.elapsedRealtime();
                java.util.List<String> a = Texts.addresses(c, th);
                long t1 = android.os.SystemClock.elapsedRealtime();
                java.util.List<Texts.Msg> m = Texts.messages(c, th, 120);
                long t2 = android.os.SystemClock.elapsedRealtime();
                Texts.markRead(c, th);
                long t3 = android.os.SystemClock.elapsedRealtime();
                pr.setResultData("addresses " + (t1 - t0) + " ms; " + m.size() + " messages " + (t2 - t1) + " ms; markRead " + (t3 - t2) + " ms"); pr.finish();
            }).start();
            return;
        }
        if (i.getBooleanExtra("textsTiming", false)) {   // testing: how long Messages takes to read and sort everything
            PendingResult pr = goAsync();
            new Thread(() -> {
                long t0 = android.os.SystemClock.elapsedRealtime();
                java.util.List<Texts.Conv> all = Texts.conversations(c.getApplicationContext());
                long t1 = android.os.SystemClock.elapsedRealtime();
                int[] piles = new int[Sorter.NAMES.length]; for (Texts.Conv v : all) piles[v.pile]++;
                long t2 = android.os.SystemClock.elapsedRealtime();
                int n = all.isEmpty() ? 0 : Texts.messages(c.getApplicationContext(), all.get(0).thread, 120).size();
                long t3 = android.os.SystemClock.elapsedRealtime();
                pr.setResultData(all.size() + " conversations in " + (t1 - t0) + " ms; piles " + java.util.Arrays.toString(piles) + "; newest conversation " + n + " messages in " + (t3 - t2) + " ms");
                pr.finish();
            }).start();
            return;
        }
        if (i.hasExtra("mmsSend")) {        // testing over the real network: "number,number|words" sent as one picture/group message
            String[] f = i.getStringExtra("mmsSend").split("\\|", 2);
            PendingResult pr = goAsync();
            new Thread(() -> {
                android.net.Uri u = MmsWork.sendText(c.getApplicationContext(), java.util.Arrays.asList(f[0].split(",")), f[1]);
                pr.setResultData("mms handed to Android: " + u); pr.finish();
            }).start();
            return;
        }
        if (i.hasExtra("mmsTest")) {        // testing: "from|other,people|words|picture", repeated `mmsTimes` times
            String[] f = i.getStringExtra("mmsTest").split("\\|", -1);
            int times = i.getIntExtra("mmsTimes", 1);
            PendingResult pr = goAsync();
            new Thread(() -> {
                int ok = 0; StringBuilder err = new StringBuilder();
                for (int k = 0; k < times; k++) {
                    try { MmsWork.selfTest(c.getApplicationContext(), f[0], f[1].isEmpty() ? null : f[1].split(","), f[2] + (times > 1 ? " #" + (k + 1) : ""), f.length > 3 && f[3].equals("picture")); ok++; }
                    catch (Exception e) { err.append(e).append("; "); }
                }
                pr.setResultData("mms ok " + ok + "/" + times + (err.length() > 0 ? " " + err : ""));
                pr.finish();
            }).start();
            return;
        }
        if (i.getBooleanExtra("helperPinReset", false)) { Care.clearPin(c); setResultData("helperPinReset"); return; }   // forgotten helper PIN
        if (i.getBooleanExtra("unmute", false)) {      // testing/repair: unmute and restore music and the ringer
            android.media.AudioManager am = c.getSystemService(android.media.AudioManager.class);
            for (int st : new int[]{android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.STREAM_RING}) {
                try { am.adjustStreamVolume(st, android.media.AudioManager.ADJUST_UNMUTE, 0); if (am.getStreamVolume(st) < 2) am.setStreamVolume(st, Math.max(2, am.getStreamMaxVolume(st) * 4 / 10), 0); } catch (Exception x) { Problems.note("Pair.onReceive", x); }
            }
            setResultData("unmuted"); return;
        }
        if (i.getBooleanExtra("contactsDry", false)) {     // testing: what the new-contact alert would say now, nothing sent, nothing remembered
            java.util.Map<String, String> now = NewContact.numbers(c); java.util.List<String[]> added = new java.util.ArrayList<>();
            java.util.Set<String> before = new java.util.TreeSet<>();
            try { org.json.JSONArray a = new org.json.JSONArray(Theme.prefs(c).getString("contactNumbers", "[]")); for (int k = 0; k < a.length(); k++) before.add(a.optString(k)); } catch (Exception x) { Problems.note("Pair.onReceive", x); }
            for (java.util.Map.Entry<String, String> e : now.entrySet()) if (!before.contains(e.getKey())) { String[] v = e.getValue().split("\u0001", 2); added.add(new String[]{v[0], v.length > 1 ? v[1] : e.getKey()}); }
            setResultData("known=" + before.size() + " now=" + now.size() + " " + (added.isEmpty() ? "nothing new" : NewContact.text(added))); return;
        }
        if (i.hasExtra("reportTo")) { Report.setTo(c, i.getStringExtra("reportTo")); setResultData("reportTo=" + Report.to(c)); return; }
        if (i.hasExtra("reportCount")) { int[] n = Report.counts(c, 0); setResultData(Report.text(n[0], n[1])); return; }   // all so far, nothing sent
        if (i.getBooleanExtra("reportNow", false)) {     // sends a real text to the report number
            PendingResult r = goAsync(); Context app = c.getApplicationContext();
            new Thread(() -> { boolean ok = Report.send(app, true); r.setResultData(ok ? "sent" : "not sent"); r.finish(); }).start(); return;
        }
        if (i.hasExtra("callsOnly")) {      // calls only on (Caretaken off) or off; answers with what's set
            boolean on = i.getBooleanExtra("callsOnly", false);
            Care.setCallsOnly(c, on); if (on) Care.set(c, false); Care.apply(c);
            setResultData("callsOnly=" + Care.callsOnly(c) + " caretaken=" + Care.on(c) + " pin=" + Care.hasPin(c)); return;
        }
        if (i.getBooleanExtra("problems", false)) {     // testing over adb: the newest 3 KB of the problem record (it holds no texts, numbers or names)
            java.io.File f = Problems.file(); String out = "";
            try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) { long from = Math.max(0, r.length() - 3000); r.seek(from); byte[] b = new byte[(int) (r.length() - from)]; r.readFully(b); out = new String(b, "UTF-8"); }
            catch (Exception x) { out = "no record"; }
            setResultData(out); return;
        }
        if (i.hasExtra("caretaken")) { Care.set(c, i.getBooleanExtra("caretaken", false)); setResultData("caretaken"); return; }
        if (i.hasExtra("look")) { Theme.prefs(c).edit().putString("look", i.getStringExtra("look")).apply(); setResultData("look=" + i.getStringExtra("look")); return; }   // testing: "day", "night" or "auto"
        if (i.hasExtra("open")) {           // testing (tests/screens.sh): open a screen that isn't exported, by name
            String which = i.getStringExtra("open");
            Class<?> k = "settings".equals(which) || (which != null && which.startsWith("settings:")) ? AccessActivity.class
                    : "acta".equals(which) ? ActaActivity.class : "encyclopedia".equals(which) ? EncyclopediaActivity.class : "checkin".equals(which) ? CheckIn.Page.class : null;
            if (k == null) { setResultData("open: unknown screen"); return; }
            android.content.Intent go = new android.content.Intent(c, k).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
            if (which.startsWith("settings:")) {      // one of the Settings pages, by its title ("settings:Home and look|Money": one chapter being arranged)
                String[] pc = which.substring(9).split("\\|", 2);
                go.putExtra("page", pc[0]);
                if (pc.length > 1) go.putExtra("chapter", pc[1]);
            }
            c.startActivity(go); setResultData("open"); return;
        }
        if (i.hasExtra("scale")) { Theme.prefs(c).edit().putFloat("scale", Math.max(1f, Math.min(3f, i.getFloatExtra("scale", 1f)))).apply(); setResultData("scale"); return; }
        String token = i.getStringExtra("token");
        if (token == null || token.isEmpty()) { setResultData("missing token"); return; }
        if (State.locked(c) && !State.token(c).isEmpty() && !token.equals(State.token(c))) {
            setResultData("locked: can't re-pair during a block"); return;
        }
        State.prefs(c).edit().putString("token", token).putString("host", i.getStringExtra("host") == null ? "" : i.getStringExtra("host"))
                .putInt("port", i.getIntExtra("port", 7461)).apply();
        ClaususService.start(c);
        setResultData("paired");
    }
}
