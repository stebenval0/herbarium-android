package com.herbarium.home;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.database.Cursor;
import android.provider.ContactsContract;

import org.json.JSONArray;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Calls only: a new number saved in the contacts rings and texts straight through, so a scammer who talks him into
 * saving theirs gets in. Whenever a number appears in the contacts that wasn't there before (a new contact, or a new
 * number on an old one), the helper gets a silent text: "Herbarium Alert: new contact saved on his phone: Sam,
 * (225) 555-0100. Check it isn't a scam." Android runs this when the contacts change, with Herbarium closed.
 */
public class NewContact extends JobService {
    static final String PREFIX = "Herbarium Alert:";
    private static final int JOB = 7402;

    /** Watch the contacts (set again after every change, as The phone asks). The first look only notes what's there. */
    static void watch(Context c) {
        JobScheduler js = c.getSystemService(JobScheduler.class);
        if (js == null) return;
        if (Report.to(c).isEmpty() || c.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) { js.cancel(JOB); return; }
        if (!Theme.prefs(c).contains("contactNumbers")) save(c, numbers(c).keySet());
        JobInfo j = new JobInfo.Builder(JOB, new ComponentName(c, NewContact.class))
                .addTriggerContentUri(new JobInfo.TriggerContentUri(ContactsContract.CommonDataKinds.Phone.CONTENT_URI, JobInfo.TriggerContentUri.FLAG_NOTIFY_FOR_DESCENDANTS))
                .setTriggerContentUpdateDelay(20_000)       // let him finish typing the contact
                .setTriggerContentMaxDelay(120_000)
                .build();
        try { js.schedule(j); } catch (Exception x) { Problems.note("NewContact.watch", x); }
    }

    /** Every number in the contacts (last 10 digits) and whose it is. */
    static Map<String, String> numbers(Context c) {
        Map<String, String> m = new LinkedHashMap<>();
        try (Cursor cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME}, null, null, null)) {
            while (cur != null && cur.moveToNext()) {
                String n = Calls.norm(cur.getString(0));
                if (n.length() >= 3 && !m.containsKey(n)) m.put(n, cur.getString(1) == null ? "" : cur.getString(1) + "\u0001" + cur.getString(0));
                else if (n.length() >= 3 && m.get(n).isEmpty()) m.put(n, "\u0001" + cur.getString(0));
            }
        } catch (Exception x) { Problems.note("NewContact.numbers", x); }
        return m;
    }

    private static Set<String> saved(Context c) {
        Set<String> s = new TreeSet<>();
        try { JSONArray a = new JSONArray(Theme.prefs(c).getString("contactNumbers", "[]")); for (int i = 0; i < a.length(); i++) s.add(a.optString(i)); } catch (Exception x) { Problems.note("NewContact.saved", x); }
        return s;
    }
    private static void save(Context c, Set<String> s) { Theme.prefs(c).edit().putString("contactNumbers", new JSONArray(s).toString()).apply(); }

    /** The alert's words for the new numbers (name, number as he saved it). Tested in tests/. */
    static String text(java.util.List<String[]> added) {
        StringBuilder b = new StringBuilder(PREFIX + " new contact" + (added.size() == 1 ? "" : "s") + " saved on his phone: ");
        for (int i = 0; i < added.size(); i++) {
            String[] a = added.get(i);
            if (i > 0) b.append("; ");
            b.append(a[0].isEmpty() ? a[1] : a[0] + ", " + a[1]);
        }
        return b.append(". Check ").append(added.size() == 1 ? "it isn't" : "they aren't").append(" a scam.").toString();
    }

    /** Compare with what was there, text the helper about anything new, and remember the new list. */
    static void check(Context c) {
        Map<String, String> now = numbers(c);
        if (now.isEmpty()) return;               // contacts unreadable for the moment: don't take it as everyone removed
        Set<String> before = saved(c);
        java.util.List<String[]> added = new java.util.ArrayList<>();
        for (Map.Entry<String, String> e : now.entrySet())
            if (!before.contains(e.getKey())) { String[] v = e.getValue().split("\u0001", 2); added.add(new String[]{v[0], v.length > 1 ? v[1] : e.getKey()}); }
        save(c, now.keySet());
        if (added.isEmpty() || before.isEmpty()) return;
        Report.sms(c, text(added));
    }

    @Override public boolean onStartJob(JobParameters p) {
        Context app = getApplicationContext();
        new Thread(() -> { try { check(app); } finally { watch(app); jobFinished(p, false); } }).start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters p) { return true; }
}
