package com.herbarium.home;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A small record of things that went wrong, kept on the phone so a helper can share it from Settings.
 * One line per problem: time, version, where, the exception's class and message, and three stack frames.
 * It never records message text, numbers, names or notification content: only exception messages, which are
 * cut short and stripped of digits runs that could be phone numbers. It never throws, and writes off the main thread.
 */
final class Problems {
    private Problems() {}
    static final long CAP = 200 * 1024;                  // past this, the oldest half is dropped
    private static volatile File file;
    private static volatile String version = "?";
    private static final ExecutorService WRITER = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "problems"); t.setDaemon(true); return t; });

    /** Called from Theme.prefs, which every part of Herbarium reaches early. Cheap after the first time. */
    static void init(Context c) {
        if (file != null || c == null) return;
        try {
            Context app = Theme.store(c);
            try { version = c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; } catch (Exception e) { /* version stays "?" */ }
            file = new File(app.getFilesDir(), "problems.txt");
        } catch (Throwable t) { /* no record without storage */ }
    }

    static File file() { return file; }

    /** Write down that something went wrong at `where`. Safe to call from anywhere, with anything. */
    static void note(String where, Throwable t) {
        try {
            File f = file;
            if (f == null) return;
            String line = line(System.currentTimeMillis(), version, where, t);
            WRITER.execute(() -> append(f, line, CAP));
        } catch (Throwable ignored) { /* never let the record of a problem become a problem */ }
    }

    /** One line of the record. Pure, so tests/Checks.java can look at it. */
    static String line(long when, String version, String where, Throwable t) {
        StringBuilder b = new StringBuilder();
        b.append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US).format(new java.util.Date(when)));
        b.append(' ').append(version).append(' ').append(where == null ? "?" : where).append(": ");
        if (t == null) return b.append("(nothing thrown)\n").toString();
        b.append(t.getClass().getSimpleName());
        String m = t.getMessage();
        if (m != null) {
            m = m.replaceAll("\\+?\\d[\\d ().-]{5,}\\d", "#").replace('\n', ' ');    // anything that could be a phone number
            if (m.length() > 120) m = m.substring(0, 120) + "…";
            b.append(": ").append(m);
        }
        StackTraceElement[] st = t.getStackTrace();
        for (int i = 0; st != null && i < Math.min(3, st.length); i++)
            b.append(i == 0 ? " at " : " < ").append(st[i].getClassName().replace("com.herbarium.home.", "")).append('.').append(st[i].getMethodName()).append(':').append(st[i].getLineNumber());
        return b.append('\n').toString();
    }

    /** Append a line; past the cap, keep only the newer half. Never throws. */
    static void append(File f, String line, long cap) {
        try {
            if (f == null) return;
            File dir = f.getParentFile();
            if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return;
            try (FileOutputStream o = new FileOutputStream(f, true)) { o.write(line.getBytes(StandardCharsets.UTF_8)); }
            if (f.length() > cap) {
                byte[] keep;
                try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
                    long from = r.length() / 2; r.seek(from);
                    keep = new byte[(int) (r.length() - from)]; r.readFully(keep);
                }
                int nl = 0; while (nl < keep.length && keep[nl] != '\n') nl++;      // start on a whole line
                try (FileOutputStream o = new FileOutputStream(f, false)) { o.write(keep, Math.min(nl + 1, keep.length), Math.max(0, keep.length - nl - 1)); }
            }
        } catch (Throwable ignored) { /* the record is best effort */ }
    }

    /** How many problems are written down (for Settings). */
    static int count() {
        File f = file;
        if (f == null || !f.exists()) return 0;
        int n = 0;
        try (java.io.FileInputStream in = new java.io.FileInputStream(f)) { byte[] b = new byte[8192]; int k; while ((k = in.read(b)) > 0) for (int i = 0; i < k; i++) if (b[i] == '\n') n++; }
        catch (Exception e) { return 0; }
        return n;
    }
}
