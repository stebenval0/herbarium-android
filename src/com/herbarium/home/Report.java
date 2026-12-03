package com.herbarium.home;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.telephony.SmsManager;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Calendar;

/**
 * The weekly report, Fridays at 6 in the evening: how many calls and texts from strangers were kept away since the last one, texted to a helper
 * ("Herbarium Report: 3 blocked spam calls, 5 spam messages; ur welcome <3"). Sent only when there is something to
 * count. The number is set in Settings (calls only) or over adb (`Pair --es reportTo 2255550100`).
 */
public final class Report {
    static final String PREFIX = "Herbarium Report:";      // the phone's Messages app keeps sent reports out of his list
    private static final int DAY = Calendar.FRIDAY, HOUR = 18;     // Fridays, 6 in the evening

    static String to(Context c) { return Theme.prefs(c).getString("reportTo", ""); }
    static void setTo(Context c, String n) { Theme.prefs(c).edit().putString("reportTo", n == null ? "" : n.trim()).apply(); schedule(c); NewContact.watch(c); }

    /** Calls and texts kept away since `since` (milliseconds). */
    static int[] counts(Context c, long since) {
        int calls = 0, texts = 0;
        JSONArray d = Calls.list(c, "declined");
        for (int i = 0; i < d.length(); i++) if (d.optJSONObject(i).optLong("at") > since) calls++;
        if (c.checkSelfPermission(android.Manifest.permission.READ_SMS) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            try (Cursor cur = c.getContentResolver().query(android.provider.Telephony.Sms.Inbox.CONTENT_URI, new String[]{"address"},
                    "date > ?", new String[]{String.valueOf(since)}, null)) {
                java.util.Map<String, Boolean> known = new java.util.HashMap<>();
                while (cur != null && cur.moveToNext()) {
                    String a = cur.getString(0); if (a == null) a = "";
                    Boolean k = known.get(a);
                    if (k == null) { k = Calls.inContacts(c, a) || Calls.onList(c, a); known.put(a, k); }
                    if (!k) texts++;
                }
            } catch (Exception x) { Problems.note("Report.counts", x); }
        }
        return new int[]{calls, texts};
    }

    static String text(int calls, int texts) {
        return PREFIX + " " + calls + " blocked spam call" + (calls == 1 ? "" : "s") + ", " + texts + " spam message" + (texts == 1 ? "" : "s") + "; ur welcome <3";
    }

    /** Send the report now (counting from the last one). False when there's no number, nothing to count, or no permission. */
    static boolean send(Context c, boolean evenIfNothing) {
        String to = to(c);
        if (Calls.norm(to).length() < 7 || c.checkSelfPermission(android.Manifest.permission.SEND_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
        long since = Theme.prefs(c).getLong("reportSince", 0), now = System.currentTimeMillis();
        int[] n = counts(c, since);
        if (!evenIfNothing && n[0] + n[1] == 0) return false;
        if (!sms(c, text(n[0], n[1]))) return false;
        Theme.prefs(c).edit().putLong("reportSince", now).apply();
        return true;
    }

    /** A silent text to the helper (no confirmation on his screen; his Messages app leaves Herbarium's texts out of his list). */
    static boolean sms(Context c, String words) {
        String to = to(c);
        if (Calls.norm(to).length() < 7 || c.checkSelfPermission(android.Manifest.permission.SEND_SMS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return false;
        try {
            SmsManager m = c.getSystemService(SmsManager.class);
            ArrayList<String> parts = m.divideMessage(words);
            m.sendMultipartTextMessage(to, null, parts, null, null);
            return true;
        } catch (Exception e) { return false; }
    }

    /** The next Friday at 6 pm, set again after each report. It goes whether or not the phone is in use, and he never
     *  sees it: the alarm only rouses the processor for a moment (the screen stays dark, no sound, no notice), the text
     *  is sent without any confirmation on screen, and his Messages app leaves it out of his list. To the minute when
     *  Android allows exact alarms, otherwise within minutes. A Friday missed while the phone was off goes once it's back. */
    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent p = PendingIntent.getBroadcast(c, 7401, new Intent(c, Due.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (am == null) return;
        am.cancel(p);
        if (to(c).isEmpty()) return;
        long now = System.currentTimeMillis(), due = Theme.prefs(c).getLong("reportDue", 0);
        if (due > 0 && now > due + 60_000L) {          // missed (the phone was off): send now, from a background thread
            Context app = c.getApplicationContext();
            Theme.prefs(c).edit().remove("reportDue").apply();
            new Thread(() -> { send(app, false); schedule(app); }).start();
            return;
        }
        long at = next(now);
        Theme.prefs(c).edit().putLong("reportDue", at).apply();
        try {
            if (android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
        } catch (SecurityException e) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p); }
    }

    /** The first Friday 6 pm after `now`. */
    static long next(long now) {
        Calendar at = Calendar.getInstance();
        at.setTimeInMillis(now);
        at.set(Calendar.HOUR_OF_DAY, HOUR); at.set(Calendar.MINUTE, 0); at.set(Calendar.SECOND, 0); at.set(Calendar.MILLISECOND, 0);
        while (at.get(Calendar.DAY_OF_WEEK) != DAY || at.getTimeInMillis() <= now) at.add(Calendar.DAY_OF_MONTH, 1);
        return at.getTimeInMillis();
    }

    public static class Due extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            PendingResult r = goAsync();
            Context app = c.getApplicationContext();
            Theme.prefs(app).edit().remove("reportDue").apply();
            new Thread(() -> { try { send(app, false); schedule(app); NewContact.watch(app); } finally { r.finish(); } }).start();
        }
    }
}
