package com.herbarium.home;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The encyclopedia: look something up and read the article in Herbarium's type, with Read it to me. The articles are
 * Wikipedia's, fetched as plain text; one button opens the article's own page (for its pictures and tables).
 * Opened from its chapter, or from "Find an app" with what was typed there ("q").
 */
public class EncyclopediaActivity extends Activity {
    private Theme t;
    private Steady.Scroll sc;
    private LinearLayout col;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Voice voice;
    private String reading;        // the article open, or null for the search page
    private String query = "";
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
        String q = getIntent().getStringExtra("q");
        search(q == null ? "" : q.trim());
    }

    @Override protected void onDestroy() { bg.shutdownNow(); voice.close(); super.onDestroy(); }

    @Override public void onBackPressed() {
        if (reading != null) { reading = null; voice.close(); search(query); sc.post(() -> sc.scrollTo(0, listY)); }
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

    /** The search line, and what was found for it. */
    private void search(String q) {
        query = q;
        header("Encyclopedia", "Wikipedia's articles, to read here");
        EditText field = new EditText(this);
        field.setHint("What would you like to look up?"); field.setHintTextColor(t.sepia); field.setTextColor(t.ink);
        field.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.sp(20)); field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setImeOptions(EditorInfo.IME_ACTION_SEARCH); field.setTypeface(Theme.regular);
        field.setText(q);
        col.addView(field, Ui.wide(t.sdp(16)));
        LinearLayout found = Ui.column(this);
        Runnable go = () -> {
            String w = field.getText().toString().trim();
            if (w.isEmpty()) return;
            getSystemService(android.view.inputmethod.InputMethodManager.class).hideSoftInputFromWindow(field.getWindowToken(), 0);
            query = w; find(w, found);
        };
        field.setOnEditorActionListener((v, id, e) -> { go.run(); return true; });
        col.addView(Ui.primary(this, t, "Look it up", v -> go.run()), Ui.wide(t.sdp(10)));
        col.addView(found, Ui.wide(t.sdp(8)));
        if (!q.isEmpty()) find(q, found);
        else { field.requestFocus(); ui.postDelayed(() -> getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(field, 0), 200); }
    }

    private void find(String q, LinearLayout found) {
        found.removeAllViews();
        found.addView(Ui.text(this, t, "Looking…", 16, t.sepia, Theme.italic), Ui.wide(t.sdp(10)));
        bg.execute(() -> {
            String json = fetch(Wiki.searchUrl(q));
            ui.post(() -> {
                if (reading != null || isFinishing() || !q.equals(query)) return;
                found.removeAllViews();
                JSONArray pages = null;
                try { pages = json == null ? null : new JSONObject(json).optJSONArray("pages"); } catch (Exception x) { Problems.note("Encyclopedia.find", x); }
                if (pages == null) { found.addView(Ui.text(this, t, "The encyclopedia couldn't be reached just now.", 17, t.sepia, Theme.italic), Ui.wide(t.sdp(10))); return; }
                if (pages.length() == 0) { found.addView(Ui.text(this, t, "Nothing by that name. Try other words.", 17, t.sepia, Theme.italic), Ui.wide(t.sdp(10))); return; }
                for (int i = 0; i < pages.length(); i++) {
                    JSONObject p = pages.optJSONObject(i);
                    if (p == null) continue;
                    String title = p.optString("title"), about = p.optString("description", "");
                    if ("null".equals(about)) about = "";
                    found.addView(row(title, about), Ui.wide(t.sdp(8)));
                }
            });
        });
    }

    private LinearLayout row(String title, String about) {
        LinearLayout r = Ui.column(this);
        r.setPadding(t.dp(14), t.sdp(10), t.dp(14), t.sdp(10));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(); g.setCornerRadius(t.sdp(14));
        g.setColor(t.night ? 0x332c3870 : 0x66f3ecda); g.setStroke(t.dp(1), 0x556e5d45);
        r.setBackground(g);
        r.addView(Ui.text(this, t, title, 19, t.ink, Theme.semi));
        if (!about.isEmpty()) r.addView(Ui.ellipsize(Ui.text(this, t, about, 16, t.sepia, Theme.regular), 2), Ui.wide(t.dp(3)));
        r.setContentDescription(title + (about.isEmpty() ? "" : ", " + about) + ". Tap to read.");
        Steady.tap(r, t, v -> { listY = sc.getScrollY(); read(title); });
        return r;
    }

    /** The article, as headings and paragraphs. */
    private void read(String title) {
        reading = title;
        header("Encyclopedia", null);
        col.addView(Ui.text(this, t, title, 26, t.ink, Theme.semi), Ui.wide(t.sdp(18)));
        TextView wait = Ui.text(this, t, "Fetching the article…", 17, t.sepia, Theme.italic);
        col.addView(wait, Ui.wide(t.sdp(12)));
        sc.scrollTo(0, 0);
        voice.warm();
        bg.execute(() -> {
            String json = fetch(Wiki.articleUrl(title));
            String text = null, real = title;
            if (json != null) try {
                JSONObject page = new JSONObject(json).getJSONObject("query").getJSONArray("pages").getJSONObject(0);
                text = page.optString("extract", null); real = page.optString("title", title);
            } catch (Exception x) { Problems.note("Encyclopedia.read", x); }
            List<Wiki.Part> parts = Wiki.parts(text);
            final String shown = real;
            ui.post(() -> {
                if (!title.equals(reading) || isFinishing()) return;
                col.removeView(wait);
                if (parts.isEmpty()) {
                    col.addView(Ui.text(this, t, "The article couldn't be fetched just now.", 17, t.sepia, Theme.italic), Ui.wide(t.sdp(12)));
                } else {
                    Theme rt = t.withScale(this, Theme.READ_CEILING);
                    StringBuilder all = new StringBuilder(shown).append(". ");
                    for (Wiki.Part p : parts) all.append(p.text).append(p.level > 0 ? ". " : " ");
                    col.addView(Ui.button(this, t, "Read it to me", v -> voice.say(all.toString())), Ui.wide(t.sdp(12)));
                    for (Wiki.Part p : parts) {
                        if (p.level > 0) col.addView(Ui.text(this, t, p.text, p.level == 2 ? 22 : 19, t.sage, Theme.semi), Ui.wide(t.sdp(p.level == 2 ? 22 : 14)));
                        else col.addView(Ui.text(this, rt, p.text, 20, t.ink, Theme.regular), Ui.wide(t.sdp(10)));
                    }
                }
                col.addView(Ui.text(this, t, "From Wikipedia, written by its volunteers (CC BY-SA).", 15, t.sepia, Theme.italic), Ui.wide(t.sdp(20)));
                col.addView(Ui.button(this, t, "Open the article's own page", v -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(Wiki.pageUrl(shown)))); } catch (Exception x) { Problems.note("Encyclopedia.open", x); }
                }), Ui.wide(t.sdp(10)));
            });
        });
    }

    private static String fetch(String url) {
        HttpURLConnection h = null;
        try {
            h = (HttpURLConnection) new URL(url).openConnection();
            h.setConnectTimeout(8000); h.setReadTimeout(15000);
            h.setRequestProperty("User-Agent", "Herbarium/0.2 (phone reader)");
            if (h.getResponseCode() / 100 != 2) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = h.getInputStream()) {
                byte[] buf = new byte[16384]; int n;
                while ((n = in.read(buf)) > 0 && out.size() < 3_000_000) out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        } catch (Exception e) { return null; }
        finally { if (h != null) h.disconnect(); }
    }
}
