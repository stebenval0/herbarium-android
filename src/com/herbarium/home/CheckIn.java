package com.herbarium.home;

import android.app.AlarmManager;
import android.app.Activity;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.Calendar;

/**
 * The daily check-in (Caretaken, off unless a helper switches it on in Settings → Caretaken, where it says what is
 * sent and to whom). At the chosen hour a card on Home asks "How are you today?" with three answers and "Not today".
 * The answer goes to the helper as a text, through the same path as the weekly report. The card itself says who the
 * answer goes to, every time. If there is no answer by 6 in the evening, the helper gets "no answer today", once.
 */
final class CheckIn {
    private CheckIn() {}

    static final String PREFIX = "Herbarium check-in:";
    static final String[][] ANSWERS = {{"well", "I'm well"}, {"tired", "Not so good"}, {"call", "Please call me"}};
    private static final int LATE_HOUR = 18, NOTICE = 7501;

    static boolean on(Context c) { return Theme.prefs(c).getBoolean("checkIn", false); }
    static int hour(Context c) { return Theme.prefs(c).getInt("checkInHour", 10); }

    static void set(Context c, boolean on, int hour) {
        Theme.prefs(c).edit().putBoolean("checkIn", on).putInt("checkInHour", hour).apply();
        schedule(c);
    }

    /** Today's card is waiting (asked, not yet answered or skipped). */
    static boolean waiting(Context c) {
        return on(c) && Theme.prefs(c).getLong("checkInAsked", 0) == today() && Theme.prefs(c).getLong("checkInDone", 0) != today();
    }

    static long today() { Calendar k = Calendar.getInstance(); return k.get(Calendar.YEAR) * 1000L + k.get(Calendar.DAY_OF_YEAR); }

    /** The words the helper gets (checked in tests/Checks.java). */
    static String text(String who, String answer) {
        boolean named = who != null && !who.trim().isEmpty();
        String name = named ? who.trim() : "They";
        switch (answer) {
            case "well": return PREFIX + " " + name + (named ? " says they're" : " say they're") + " well today.";
            case "tired": return PREFIX + " " + name + (named ? " says they're" : " say they're") + " not so good today.";
            case "call": return PREFIX + " " + name + (named ? " asks" : " ask") + " you to call.";
            case "skip": return PREFIX + " " + name + " skipped today's check-in.";
            default: return PREFIX + " no answer" + (named ? " from " + name : "") + " today.";
        }
    }

    private static void answer(Context c, String what) {
        Theme.prefs(c).edit().putLong("checkInDone", today()).apply();
        NotificationManager nm = c.getSystemService(NotificationManager.class); if (nm != null) nm.cancel(NOTICE);
        String words = text(Theme.prefs(c).getString("name", ""), what);
        Context app = c.getApplicationContext();
        new Thread(() -> { if (!Report.sms(app, words)) Problems.note("CheckIn.answer", new IllegalStateException("not sent")); }).start();
    }

    /** The card on Caretaken Home, or null when there's nothing to ask. */
    static View card(Activity a, Theme t, Runnable refresh) {
        if (!waiting(a)) return null;
        LinearLayout card = Ui.column(a);
        card.setPadding(t.dp(18), t.dp(14), t.dp(18), t.dp(14));
        GradientDrawable g = new GradientDrawable(); g.setCornerRadius(t.dp(18));
        g.setColor(t.night ? 0x662c3870 : 0xccf3ecda); g.setStroke(t.dp(1.4f), t.night ? t.gold : 0xff9a7428);
        card.setBackground(g);
        card.addView(Ui.wholeWords(Ui.text(a, t, "How are you today?", 22, t.ink, Theme.semi), 14));
        card.addView(Ui.text(a, t, "Your answer goes to your helper.", 15, t.sepia, Theme.italic), Ui.wide(t.dp(2)));
        for (String[] o : ANSWERS) {
            TextView b = Ui.button(a, t, o[1], v -> { answer(a, o[0]); refresh.run(); });
            Ui.wholeWords(b, 12);
            card.addView(b, Ui.wide(t.dp(8)));
        }
        TextView skip = Ui.button(a, t, "Not today", v -> { answer(a, "skip"); refresh.run(); });
        skip.setTextColor(t.sepia); Ui.wholeWords(skip, 12);
        card.addView(skip, Ui.wide(t.dp(8)));
        return card;
    }

    /** The next ask (at the chosen hour) or the evening "no answer", whichever comes first. */
    static void schedule(Context c) {
        AlarmManager am = c.getSystemService(AlarmManager.class);
        PendingIntent p = PendingIntent.getBroadcast(c, 7502, new Intent(c, Due.class), PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        if (am == null) return;
        am.cancel(p);
        if (!on(c)) return;
        long now = System.currentTimeMillis();
        long at = Math.min(next(now, hour(c)), next(now, LATE_HOUR));
        try {
            if (am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p);
        } catch (SecurityException e) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p); }
    }

    static long next(long now, int hour) {
        Calendar k = Calendar.getInstance(); k.setTimeInMillis(now);
        k.set(Calendar.HOUR_OF_DAY, hour); k.set(Calendar.MINUTE, 0); k.set(Calendar.SECOND, 0); k.set(Calendar.MILLISECOND, 0);
        if (k.getTimeInMillis() <= now) k.add(Calendar.DAY_OF_MONTH, 1);
        return k.getTimeInMillis();
    }

    public static class Due extends BroadcastReceiver {
        @Override public void onReceive(Context c, Intent i) {
            Context app = c.getApplicationContext();
            int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
            android.content.SharedPreferences p = Theme.prefs(app);
            if (h >= LATE_HOUR) {
                if (p.getLong("checkInAsked", 0) == today() && p.getLong("checkInDone", 0) != today()) answer(app, "none");
            } else if (h >= hour(app) && p.getLong("checkInAsked", 0) != today()) {
                p.edit().putLong("checkInAsked", today()).apply();
                notice(app);
                app.sendBroadcast(new Intent(Missed.CHANGED).setPackage(app.getPackageName()));     // Home shows the card
            }
            schedule(app);
        }
    }

    private static void notice(Context c) {
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        nm.createNotificationChannel(new NotificationChannel("checkin", "Daily check-in", NotificationManager.IMPORTANCE_DEFAULT));
        PendingIntent open = PendingIntent.getActivity(c, 0, new Intent(c, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE);
        nm.notify(NOTICE, new android.app.Notification.Builder(c, "checkin").setSmallIcon(R.drawable.ic_herbarium)
                .setContentTitle("How are you today?").setContentText("Tap to answer. It goes to your helper.").setContentIntent(open).setAutoCancel(true).build());
    }
}
