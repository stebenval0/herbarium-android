package com.herbarium.home;

import android.content.Context;
import android.database.Cursor;
import android.provider.CalendarContract;

import java.text.DateFormat;
import java.util.Calendar;
import java.util.Date;

/**
 * Tomorrow, planned backwards from the first thing in the calendar: when to leave (if it has a place), when to be up,
 * and when to be in bed tonight. Shown on the Weather page. Travel, getting ready and sleep are settings
 * ("planTravel", "planReady" minutes, "planSleep" hours); the defaults are 30 minutes, an hour and eight hours.
 */
final class Planner {
    private Planner() {}

    static final class Plan {
        String what = "", place = ""; long starts, leave, up, bed;
        boolean hasPlace() { return !place.isEmpty(); }
    }

    /** The plan for an event starting at `starts` (checked in tests/Checks.java). leave is 0 without a place. */
    static Plan plan(String what, String place, long starts, int travelMin, int readyMin, float sleepHours) {
        Plan p = new Plan();
        p.what = what == null ? "" : what.trim(); p.place = place == null ? "" : place.trim(); p.starts = starts;
        long out = p.hasPlace() ? starts - travelMin * 60_000L : starts;
        p.leave = p.hasPlace() ? out : 0;
        p.up = out - readyMin * 60_000L;
        p.bed = p.up - Math.round(sleepHours * 3_600_000L);
        return p;
    }

    /** Tomorrow's first timed event (all-day ones don't count), or null. Off the main thread. */
    static Plan tomorrow(Context c) {
        if (c.checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null;
        Calendar k = Calendar.getInstance(); k.add(Calendar.DAY_OF_MONTH, 1);
        k.set(Calendar.HOUR_OF_DAY, 0); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        long from = k.getTimeInMillis(), to = from + 86_400_000L;
        android.net.Uri.Builder u = CalendarContract.Instances.CONTENT_URI.buildUpon();
        android.content.ContentUris.appendId(u, from); android.content.ContentUris.appendId(u, to);
        try (Cursor cur = c.getContentResolver().query(u.build(),
                new String[]{CalendarContract.Instances.TITLE, CalendarContract.Instances.EVENT_LOCATION, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY},
                CalendarContract.Instances.ALL_DAY + "=0 AND " + CalendarContract.Instances.BEGIN + ">=?", new String[]{String.valueOf(from)},
                CalendarContract.Instances.BEGIN + " ASC")) {
            if (cur == null || !cur.moveToFirst()) return null;
            android.content.SharedPreferences p = Theme.prefs(c);
            return plan(cur.getString(0), cur.getString(1), cur.getLong(2), p.getInt("planTravel", 30), p.getInt("planReady", 60), p.getFloat("planSleep", 8f));
        } catch (Exception x) { Problems.note("Planner.tomorrow", x); return null; }
    }

    /** "Lab at 9:00 AM (Coates Hall). Leave by 8:30, up by 7:30, in bed by 11:30 tonight." */
    static String words(Plan p) {
        DateFormat f = DateFormat.getTimeInstance(DateFormat.SHORT);
        StringBuilder b = new StringBuilder();
        b.append(p.what.isEmpty() ? "Something" : p.what).append(" at ").append(f.format(new Date(p.starts)));
        if (p.hasPlace()) b.append(" (").append(p.place).append(")");
        b.append(". ");
        if (p.leave > 0) b.append("Leave by ").append(f.format(new Date(p.leave))).append(", up by ");
        else b.append("Up by ");
        b.append(f.format(new Date(p.up))).append(", in bed by ").append(f.format(new Date(p.bed)));
        Calendar bed = Calendar.getInstance(); bed.setTimeInMillis(p.bed);
        Calendar now = Calendar.getInstance();
        b.append(bed.get(Calendar.DAY_OF_YEAR) == now.get(Calendar.DAY_OF_YEAR) ? " tonight." : ".");
        return b.toString();
    }
}
