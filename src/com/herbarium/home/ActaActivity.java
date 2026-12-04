package com.herbarium.home;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Acta Diurna: the day's papers, a few headlines from each, and a quiet reader for the story itself (its text only,
 * in Herbarium's type, with Read it to me). A paper that won't give its text (a paywall, a robot check) gets one
 * button to open its own page instead. The list of papers is assets/feeds.txt, the same format as the computer's.
 */
public class ActaActivity extends Activity {
    private Theme t;
    private Steady.Scroll sc;
    private LinearLayout col;
    private final ExecutorService bg = Executors.newFixedThreadPool(3);
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Voice voice;
    private Acta.Story reading;             // the story open in the reader, or null for the list
    private int listY;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getAttributes().layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        t = Theme.get(this);
        voice = new Voice(this);
        sc = new Steady.Scroll(this, t);
        Bitmap paper = Paper.ready(this, getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels, t);
        sc.setBackground(paper != null ? new BitmapDrawable(getResources(), paper) : Paper.quick(t));
        col = Ui.column(this);
        col.setPadding(t.side(22), t.dp(48), t.side(22), t.dp(60));
        sc.addView(col, Ui.wide());
        setContentView(sc);
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) { c.hide(WindowInsets.Type.statusBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
        getWindow().setNavigationBarColor(t.paper2);
        list();
    }

    @Override protected void onDestroy() { bg.shutdownNow(); voice.close(); super.onDestroy(); }

    @Override public void onBackPressed() {
        if (reading != null) { reading = null; voice.close(); list(); sc.post(() -> sc.scrollTo(0, listY)); }
        else super.onBackPressed();
    }

    private void header(String title, String under) {
        col.removeAllViews();
        col.addView(Ui.centered(Ui.caps(this, t, title, 28, t.ink)));
        col.addView(Ui.centered(Ui.text(this, t, "✦ ✦ ✦", 14, t.gold, Theme.regular)), Ui.wide(t.sdp(6)));
        if (under != null) col.addView(Ui.centered(Ui.text(this, t, under, 17, t.sepia, Theme.italic)), Ui.wide(t.sdp(6)));
        TextView back = Ui.button(this, t, "‹ Back", v -> onBackPressed());
        LinearLayout.LayoutParams bp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bp.gravity = android.view.Gravity.CENTER_HORIZONTAL; bp.topMargin = t.sdp(10);
        col.addView(back, bp);
    }

    /** Every paper, a few headlines each; each paper fills in as it arrives. */
    private void list() {
        header("Acta Diurna", HomeActivity.longDate());
        List<Acta.Paper> papers = Acta.papers(asset("feeds.txt"));
        int each = t.large() ? 3 : 5;
        for (Acta.Paper p : papers) {
            col.addView(Ui.heading(this, t, p.name));
            LinearLayout box = Ui.column(this);
            box.addView(Ui.text(this, t, "Fetching…", 16, t.sepia, Theme.italic));
            col.addView(box, Ui.wide());
            bg.execute(() -> {
                String xml = fetch(p.url, 30 * 60_000L);
                List<Acta.Story> st = xml == null ? null : Acta.stories(xml, each);
                ui.post(() -> {
                    if (reading != null || isFinishing()) return;
                    box.removeAllViews();
                    if (st == null || st.isEmpty()) { box.addView(Ui.text(this, t, xml == null ? "Couldn't reach this paper just now." : "Nothing new.", 16, t.sepia, Theme.italic)); return; }
                    for (Acta.Story s : st) box.addView(row(p, s), Ui.wide(t.sdp(8)));
                });
            });
        }
    }

    private LinearLayout row(Acta.Paper p, Acta.Story s) {
        LinearLayout r = Ui.column(this);
        r.setPadding(t.dp(14), t.sdp(10), t.dp(14), t.sdp(10));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(); g.setCornerRadius(t.sdp(14));
        g.setColor(t.night ? 0x332c3870 : 0x66f3ecda); g.setStroke(t.dp(1), 0x556e5d45);
        r.setBackground(g);
        r.addView(Ui.text(this, t, s.title, 19, t.ink, Theme.semi));
        if (!s.summary.isEmpty() && !t.large()) r.addView(Ui.ellipsize(Ui.text(this, t, s.summary, 16, t.sepia, Theme.regular), 2), Ui.wide(t.dp(3)));
        r.setContentDescription(s.title + ". Tap to read.");
        Steady.tap(r, t, v -> { listY = sc.getScrollY(); read(p, s); });
        return r;
    }

    /** The story itself, as text. */
    private void read(Acta.Paper p, Acta.Story s) {
        reading = s;
        header(p.name, null);
        col.addView(Ui.text(this, t, s.title, 26, t.ink, Theme.semi), Ui.wide(t.sdp(18)));
        TextView wait = Ui.text(this, t, "Fetching the story…", 17, t.sepia, Theme.italic);
        col.addView(wait, Ui.wide(t.sdp(12)));
        sc.scrollTo(0, 0);
        voice.warm();
        bg.execute(() -> {
            String html = fetch(s.link, 6 * 3600_000L);
            List<String> paras = Acta.paragraphs(html);
            ui.post(() -> {
                if (reading != s || isFinishing()) return;
                col.removeView(wait);
                Theme rt = t.withScale(this, Theme.READ_CEILING);
                if (paras.size() >= 2) {
                    StringBuilder all = new StringBuilder(s.title).append(". ");
                    for (String x : paras) all.append(x).append(' ');
                    col.addView(Ui.button(this, t, "Read it to me", v -> voice.say(all.toString())), Ui.wide(t.sdp(12)));
                    for (String x : paras) col.addView(Ui.text(this, rt, x, 20, t.ink, Theme.regular), Ui.wide(t.sdp(12)));
                } else {
                    if (!s.summary.isEmpty()) col.addView(Ui.text(this, rt, s.summary, 20, t.ink, Theme.regular), Ui.wide(t.sdp(12)));
                    col.addView(Ui.text(this, t, "This paper keeps the rest of the story on its own page.", 16, t.sepia, Theme.italic), Ui.wide(t.sdp(16)));
                }
                col.addView(Ui.button(this, t, "Open the paper's own page", v -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(s.link))); } catch (Exception x) { Problems.note("ActaActivity.open", x); }
                }), Ui.wide(t.sdp(18)));
            });
        });
    }

    private String asset(String name) {
        try (InputStream in = getAssets().open(name)) {        // (InputStream.readAllBytes is Android 13+)
            ByteArrayOutputStream out = new ByteArrayOutputStream(); byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            return out.toString("UTF-8");
        }
        catch (Exception e) { Problems.note("ActaActivity.asset", e); return ""; }
    }

    /** A page, from the cache when it's younger than `fresh`; null when it can't be had. Off the main thread only. */
    private String fetch(String url, long fresh) {
        File dir = new File(getCacheDir(), "acta"); dir.mkdirs();
        File f = new File(dir, Integer.toHexString(url.hashCode()));
        if (f.exists() && System.currentTimeMillis() - f.lastModified() < fresh) {
            try { return new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8); } catch (Exception x) { Problems.note("ActaActivity.cache", x); }
        }
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(url).openConnection();
            h.setConnectTimeout(8000); h.setReadTimeout(12000); h.setInstanceFollowRedirects(true);
            h.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android) Herbarium");
            if (h.getResponseCode() / 100 != 2) return f.exists() ? new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = h.getInputStream()) {
                byte[] buf = new byte[16384]; int n;
                while ((n = in.read(buf)) > 0 && out.size() < 4_000_000) out.write(buf, 0, n);
            }
            String s = out.toString("UTF-8");
            java.nio.file.Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
            return s;
        } catch (Exception e) {
            try { return f.exists() ? new String(java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null; } catch (Exception x) { return null; }
        } finally { if (h != null) h.disconnect(); }
    }
}
