package com.herbarium.home;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.util.TypedValue;

import java.util.Calendar;

/**
 * Herbarium's colours (parchment by day, indigo by night), its typeface, and the text size the person chose.
 * Every size in the app goes through sp()/dp() here, so "Text size" makes everything bigger together.
 */
final class Theme {
    final boolean night;
    final int paper, paper2, paperHi, ink, sepia, sage, gold, goldFill, ochre, leaf, plateWash, moon, press;
    final float washOp;
    final float scale;          // the person's text size: 1.0 = normal, up to 3.0
    final boolean steady;       // steadier tapping (on by default)
    final boolean contrast;     // stronger contrast
    /** How solid the shade's paper is: a little of what's underneath shows through. */
    static final float VEIL = 1f;    // solid: anything showing through made the shade harder to read
    private final float density;
    private final int widthPx;      // the window's width, for keeping lines a readable length on tablets
    static Typeface regular, italic, semi, bold;

    private Theme(Context c, boolean night, float scale, boolean steady, boolean contrast) {
        this.night = night; this.scale = scale; this.steady = steady; this.contrast = contrast;
        density = c.getResources().getDisplayMetrics().density;
        widthPx = c.getResources().getDisplayMetrics().widthPixels;
        // the shared colours come from tokens.json (Tokens.java); the stronger-contrast inks, the wash and the pressed tint are the phone's own
        if (!night) {
            paper = Tokens.DAY_PAPER; paper2 = Tokens.DAY_PAPER_2; paperHi = Tokens.DAY_PAPER_HI;
            ink = contrast ? 0xff1e1812 : Tokens.DAY_INK; sepia = contrast ? 0xff4a3d2c : Tokens.DAY_SEPIA; sage = contrast ? 0xff3a5e46 : Tokens.DAY_SAGE;   // deep enough to read on parchment (about 4.5:1)
            gold = Tokens.DAY_GOLD; goldFill = Tokens.DAY_GOLD_FILL; ochre = Tokens.DAY_OCHRE; leaf = Tokens.DAY_LEAF; plateWash = Tokens.DAY_PLATE_WASH; moon = Tokens.DAY_MOON; washOp = .78f; press = 0x337fa38a;
        } else {
            paper = Tokens.NIGHT_PAPER; paper2 = Tokens.NIGHT_PAPER_2; paperHi = Tokens.NIGHT_PAPER_HI;
            ink = contrast ? 0xfffff6dc : Tokens.NIGHT_INK; sepia = contrast ? 0xffded2b0 : Tokens.NIGHT_SEPIA; sage = contrast ? 0xffb4e0c6 : Tokens.NIGHT_SAGE;
            gold = Tokens.NIGHT_GOLD; goldFill = Tokens.NIGHT_GOLD_FILL; ochre = Tokens.NIGHT_OCHRE; leaf = Tokens.NIGHT_LEAF; plateWash = Tokens.NIGHT_PLATE_WASH; moon = Tokens.NIGHT_MOON; washOp = .62f; press = 0x2693c2a6;
        }
        if (regular == null) {
            regular = Typeface.createFromAsset(c.getAssets(), "fonts/literata-400-normal.ttf");
            italic = Typeface.createFromAsset(c.getAssets(), "fonts/literata-400-italic.ttf");
            semi = Typeface.createFromAsset(c.getAssets(), "fonts/literata-600-normal.ttf");
            bold = Typeface.createFromAsset(c.getAssets(), "fonts/literata-700-normal.ttf");
        }
    }

    /** Storage that's readable straight after a restart, before the first unlock (so Herbarium is there from the start). */
    static Context store(Context c) {
        Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        return app.isDeviceProtectedStorage() ? app : app.createDeviceProtectedStorageContext();
    }
    private static volatile boolean moved;
    private static volatile SharedPreferences cachedPrefs;
    /** Herbarium's settings (asked for constantly, so the handle is kept rather than looked up each time). */
    static SharedPreferences prefs(Context c) {
        SharedPreferences sp = cachedPrefs;
        if (sp != null) return sp;
        Problems.init(c);
        Context dp = store(c);
        if (!moved) { moved = true; try { dp.moveSharedPreferencesFrom(c.getApplicationContext(), "herbarium"); } catch (Exception x) { Problems.note("Theme.prefs", x); } }
        return cachedPrefs = dp.getSharedPreferences("herbarium", Context.MODE_PRIVATE);
    }
    static java.io.File cache(Context c) { return store(c).getCacheDir(); }

    /** Night between sunset and sunrise (from the weather), or the person's fixed choice. */
    static boolean isNight(Context c) {
        SharedPreferences p = prefs(c);
        String mode = p.getString("look", "auto");
        if (mode.equals("day")) return false;
        if (mode.equals("night")) return true;
        long now = System.currentTimeMillis();
        long rise = p.getLong("sunrise", 0), set = p.getLong("sunset", 0);
        if (rise > 0 && set > 0 && Math.abs(now - rise) < 36 * 3600_000L) return now < rise || now >= set;
        int h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY), m = Calendar.getInstance().get(Calendar.MINUTE);
        int mins = h * 60 + m;
        return mins < 6 * 60 + 45 || mins >= 17 * 60 + 30;
    }

    /** Herbarium's night look whatever the hour: for resting screens (the screensaver). */
    static Theme night(Context c) {
        SharedPreferences p = prefs(c);
        return new Theme(c, true, p.getFloat("scale", 1f), p.getBoolean("steady", true), p.getBoolean("contrast", false));
    }

    static Theme get(Context c) {
        SharedPreferences p = prefs(c);
        return new Theme(c, isNight(c), p.getFloat("scale", 1f), p.getBoolean("steady", true), p.getBoolean("contrast", false));
    }

    /** The same look at another text size (Caretaken Home steps down until it fits the screen whole). */
    /** How far conversation text grows (the person's own size above this still applies to everything else). */
    static final float READ_CEILING = 2.2f;
    Theme withScale(Context c, float s) { return new Theme(c, night, Math.max(1f, Math.min(scale, s)), steady, contrast); }

    /** Swap a colour the engravings are written in for this palette's version. */
    int map(int c) {
        switch (c) {
            case Engraving.INK: return ink;
            case Engraving.SEPIA: return sepia;
            case Engraving.SAGE: return sage;
            case Engraving.OCHRE: return ochre;
            case Engraving.GOLD: return gold;
            case Engraving.LEAF: return leaf;
            case Engraving.PLATEWASH: return plateWash;
            default: return c;
        }
    }

    /** Text sizes, scaled. Reading text grows fully with the person's size; big display type (the clock, titles)
     *  grows more gently, so it stays on one line, but never ends up smaller than the reading text. */
    float sp(float v) {
        if (v <= 24) return v * scale;
        return Math.max(v * (1 + (scale - 1) * .35f), 24 * scale);
    }
    /** Big sizes: lists instead of grids, one button per row, plain words instead of spaced capitals. */
    boolean large() { return scale >= 1.45f; }
    /** Button labels grow, but more gently than reading text, so a label never needs two lines. */
    float btn(float v) { return v * (1 + (scale - 1) * .5f); }
    boolean huge() { return scale >= 1.75f; }
    /** The steps the "smaller / larger" buttons move through. */
    static final float[] STEPS = {1f, 1.1f, 1.2f, 1.35f, 1.5f, 1.7f, 1.9f, 2.2f, 2.5f, 2.8f, 3f};
    static float step(float cur, int dir) {
        int i = 0; float best = 9;
        for (int k = 0; k < STEPS.length; k++) if (Math.abs(STEPS[k] - cur) < best) { best = Math.abs(STEPS[k] - cur); i = k; }
        return STEPS[Math.max(0, Math.min(STEPS.length - 1, i + dir))];
    }
    int dp(float v) { return Math.round(v * density); }
    /** The most a column of text and buttons is allowed to spread: a tablet, an e-reader or an open foldable keeps
     *  a page's lines and buttons to a comfortable width, centred, as a book does. */
    static final int MAX_COLUMN_DP = 620;
    /** Side margin for a page: `v` dp on a phone, more on a wide screen so the column is at most MAX_COLUMN_DP wide. */
    int side(float v) { return Math.max(dp(v), (widthPx - dp(MAX_COLUMN_DP)) / 2); }             // fixed sizes
    int sdp(float v) { return Math.round(v * density * scale); }     // sizes that grow with the text
    /** A touch target never smaller than 64 dp, whatever the design says. */
    int target(float v) { return Math.max(dp(64), Math.round(v * density * (1 + (scale - 1) * .35f))); }
    static float px(Context c, float sp) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, c.getResources().getDisplayMetrics()); }
}
