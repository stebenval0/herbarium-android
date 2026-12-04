package com.herbarium.home;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.BitmapDrawable;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Herbarium's home: the time, the weather, the seasonal plates (chapters of apps) and Seek. */
public class HomeActivity extends Activity {
    private Theme t;
    private String themeKey = "";
    private final Handler ui = new Handler(Looper.getMainLooper());
    /** One background thread; work handed to it after Home has closed is quietly dropped (it used to crash Herbarium). */
    private static ExecutorService worker() {
        return new java.util.concurrent.ThreadPoolExecutor(1, 1, 0L, java.util.concurrent.TimeUnit.MILLISECONDS,
                new java.util.concurrent.LinkedBlockingQueue<>(), new java.util.concurrent.ThreadPoolExecutor.DiscardPolicy());
    }
    private final ExecutorService bg = worker();
    private final ExecutorService plates = worker();   // plates never wait behind the call log or the summary

    private FrameLayout root, sheet;
    private Deck deck;
    private Steady.Scroll homeScroll;
    private TextView time, date, weatherLine, season, stripTime, stripRight, tabHome;
    private NuntiusPage nuntius;
    private LinearLayout summaryCard;
    private LinearLayout favBox;            // the apps kept on Home, under the clock (ordinary Home only)
    private int appsSeen = -1;              // Apps.changes when the apps were last sorted
    private TextView greeting;
    private android.speech.tts.TextToSpeech tts;
    // the pages, left to right: [Nuntius] · Calls · Home · Messages · Weather (no Nuntius in Caretaken mode)
    private int NUNTIUS = -1, CALLS = 0, HOME = 1, MESSAGES = 2, WEATHER = 3;
    /** Pages by name, so a rebuild that adds or drops Nuntius still lands on the same page. */
    private String pageName(int i) { return i == NUNTIUS ? "nuntius" : i == CALLS ? "calls" : i == MESSAGES ? "messages" : i == WEATHER ? "weather" : "home"; }
    private int pageIndex(String n) { switch (n) { case "nuntius": return NUNTIUS; case "calls": return CALLS; case "messages": return MESSAGES; case "weather": return WEATHER; default: return HOME; } }
    private LinearLayout callsPage, messagesPage;
    private TextView[] tabs = new TextView[0];
    private LinearLayout weatherPage;
    private GridLayout grid;
    private LinearLayout results;
    private EditText seek;
    private List<Apps.App> apps = new ArrayList<>();
    private List<Apps.Chapter> chapters = new ArrayList<>();
    private final List<ImageView> plateViews = new ArrayList<>();
    private int battery = -1; private boolean charging;

    private final Runnable tick = new Runnable() { public void run() { tickNow(); ui.postDelayed(this, 15_000); } };
    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            int lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            battery = lvl < 0 ? -1 : Math.round(lvl * 100f / sc);
            int st = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
            charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL;
            updateStrip();
        }
    };
    private final BroadcastReceiver packages = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { loadApps(); } };
    private final BroadcastReceiver clausus = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { loadApps(); updateStrip(); renderSummary(); } };
    private final BroadcastReceiver notes = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { renderSummary(); } };
    private final BroadcastReceiver missed = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { renderCare(); renderPages(); renderSummary(); } };
    private final BroadcastReceiver texts = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) { if (messagesPage != null) HomePages.fillMessages(HomeActivity.this, t, messagesPage, bg, ui); } };

    private boolean elsewhere;     // calls only: this page was never built (the icon leads to the helpers' settings)

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        // calls only: the phone keeps its own home screen, so Herbarium's icon opens setup or the calls settings
        if (Care.callsOnly(this) && !Notes.isHome(this)) {
            elsewhere = true;
            startActivity(new Intent(this, SetupActivity.needed(this) ? SetupActivity.class : AccessActivity.class));
            finish();
            return;
        }
        getWindow().setDecorFitsSystemWindows(false);
        getWindow().getAttributes().layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        build();
        registerReceiver(power, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        IntentFilter pf = new IntentFilter(); pf.addAction(Intent.ACTION_PACKAGE_ADDED); pf.addAction(Intent.ACTION_PACKAGE_REMOVED); pf.addAction(Intent.ACTION_PACKAGE_CHANGED); pf.addDataScheme("package");
        registerReceiver(packages, pf);
        registerReceiver(clausus, new IntentFilter(ClaususService.CHANGED), Context.RECEIVER_NOT_EXPORTED);
        registerReceiver(notes, new IntentFilter(Notes.CHANGED), Context.RECEIVER_NOT_EXPORTED);
        registerReceiver(missed, new IntentFilter(Missed.CHANGED), Context.RECEIVER_NOT_EXPORTED);
        registerReceiver(texts, new IntentFilter(Texts.CHANGED), Context.RECEIVER_NOT_EXPORTED);
        ClaususService.start(this);
        if (SetupActivity.needed(this)) startActivity(new Intent(this, SetupActivity.class));
    }

    @Override protected void onDestroy() { if (elsewhere) { super.onDestroy(); return; } unregisterReceiver(power); unregisterReceiver(packages); unregisterReceiver(clausus); unregisterReceiver(notes); unregisterReceiver(missed); unregisterReceiver(texts); if (tts != null) tts.shutdown(); bg.shutdown(); plates.shutdown(); super.onDestroy(); }

    // the pull-up pages glide in and settle (Android's own "emphasized" curve), and drop away a little faster
    private static final android.view.animation.Interpolator SHEET_IN = new android.view.animation.PathInterpolator(.05f, .7f, .1f, 1f),
            SHEET_OUT = new android.view.animation.PathInterpolator(.3f, 0f, .8f, .15f);
    private TextView callBar;
    private View settingsButton;
    private final Runnable callCheck = new Runnable() { @Override public void run() {
        if (callBar != null) callBar.setVisibility(InCall.current() != null ? View.VISIBLE : View.GONE);
        ui.postDelayed(this, 1500);
    } };

    /** The screen changed size (a foldable opened, split screen, a new display size) or the system font or dark mode
     *  changed: Home handles these itself (so it isn't torn down and rebuilt by Android), by drawing itself again. */
    @Override public void onConfigurationChanged(android.content.res.Configuration c) {
        super.onConfigurationChanged(c);
        build();
    }

    @Override protected void onResume() {
        super.onResume();
        // Herbarium stays where it was left, however long the phone was away: a page goes away only when the person
        // moves (the owner, 2026-11-30: "I want a screen to stay up until I tell it to go away"). Pressing Home still goes Home.
        ui.removeCallbacks(callCheck); ui.post(callCheck);
        if (SetupActivity.needed(this)) startActivity(new Intent(this, SetupActivity.class));   // [onboarding] an unfinished setup comes back to the front
        if (!themeKey.equals(key(themeNow()))) build();
        else if (appsSeen != Apps.changes) {         // arranged in Settings: sort again, and the open chapter shows its new contents
            if (sheet.getVisibility() == View.VISIBLE) { sheet.setVisibility(View.GONE); sheet.removeAllViews(); }
            loadApps();
        }
        hideBars();
        renderCare(); renderPages(); Care.apply(this); readPlan();
        try { getContentResolver().registerContentObserver(android.provider.CallLog.Calls.CONTENT_URI, true, callLog); } catch (Exception x) { Problems.note("HomeActivity.onResume", x); }
        ui.removeCallbacks(tick); ui.post(tick);
        if (Weather.stale(this)) bg.execute(() -> { if (Weather.refresh(this)) ui.post(() -> { updateWeather(); if (!themeKey.equals(key(themeNow()))) build(); }); });
    }
    // leaving Home is the person's next action: the Undo line from "Done" or "Not now" goes with it
    @Override protected void onStop() { if (Undo.last != null) { Undo.forget(); renderCare(); } super.onStop(); }
    @Override protected void onPause() { ui.removeCallbacks(callCheck); ui.removeCallbacks(tick); try { getContentResolver().unregisterContentObserver(callLog); } catch (Exception ignored) { /* it was not registered */ } super.onPause(); }

    /** Caretaken mode: a missed call or a call back changes Home at once. */
    private final android.database.ContentObserver callLog = new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
        @Override public void onChange(boolean self) { renderCare(); renderSummary(); if (callsPage != null) HomePages.fillCalls(HomeActivity.this, t, callsPage, bg, ui); bg.execute(() -> Missed.notifyWaiting(HomeActivity.this)); }
    };

    /** Pressing Home while already home: close whatever is open and go back to the top. */
    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        Guard.closeShade();
        if (sheet.getVisibility() == View.VISIBLE) { closeSheet(); return; }
        if (seek != null && seek.getText().length() > 0) { seek.setText(""); hideKeyboard(); homeScroll.scrollTo(0, 0); return; }   // (back at the top, clock first)
        deck.go(HOME, true); homeScroll.smoothScrollTo(0, 0);
    }
    @Override public void onBackPressed() {
        if (sheet.getVisibility() == View.VISIBLE) closeSheet();
        else if (seek != null && seek.getText().length() > 0) { seek.setText(""); hideKeyboard(); }
        else if (deck.page != HOME) deck.go(HOME, true);
    }

    private String key(Theme t) {
        android.content.SharedPreferences p = Theme.prefs(this);
        return t.night + "|" + t.scale + "|" + t.contrast + "|" + t.steady + "|" + Engraving.dayNumber() + "|" + Care.on(this)
                + "|" + p.getBoolean("platesFixed", false) + "|" + p.getString("dateLine", "date")
                + "|" + Daily.on(this, Daily.MUSIC) + Daily.on(this, Daily.LIVE) + Daily.on(this, Daily.SHORTCUTS) + Daily.on(this, Daily.REPLY);
    }

    private void hideBars() {
        WindowInsetsController c = getWindow().getInsetsController();
        if (c != null) { c.hide(WindowInsets.Type.statusBars()); c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE); }
        getWindow().setNavigationBarColor(t.paper2);
        if (c != null) c.setSystemBarsAppearance(t.night ? 0 : WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS, WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
    }

    // ------------------------------------------------------------------ building the screen
    private void build() {
        // a rebuild (sunset, sunrise, a new text size) keeps the page the person is on instead of jumping to Home
        int keepPage = deck != null ? deck.page : -1; String keepName = keepPage >= 0 ? pageName(keepPage) : null;
        t = themeNow(); themeKey = key(t); careDrawn = summaryDrawn = false;
        careBox = null; peoplePage = null; seek = null; grid = null; results = null;   // Caretaken Home has no search or plates
        int W = getResources().getDisplayMetrics().widthPixels, H = getResources().getDisplayMetrics().heightPixels;
        root = new FrameLayout(this);
        root.setBackgroundColor(t.paper);
        // the paper is one wide sheet behind all three pages, so swiping pans across one garden: it travels a quarter
        // of a screen per page (slower than the pages, like scenery), and the whole view moves sideways together
        final boolean careMode = Care.on(this);
        final int pageCount = careMode ? 4 : 5;
        final int PW = Math.round(W * (pageCount + PAPER_MARGIN * 2));   // a screen of paper for each page, side by side, and a little spare at each end
        paperView = new ImageView(this);
        paperView.setScaleType(ImageView.ScaleType.FIT_XY);
        // (the paper goes on the deck's sheet, below, with the three pages laid on it side by side)
        Bitmap paper = Paper.ready(this, PW, H, t);
        if (paper != null) paperView.setImageBitmap(paper);
        else {
            final ImageView pv = paperView; final Theme th = t;
            bg.execute(() -> { Bitmap b2 = Paper.paint(this, PW, H, th); ui.post(() -> { if (paperView == pv) pv.setImageBitmap(b2); }); });
        }

        deck = new Deck(this, paperView, W, PW);
        int at = 0;
        if (!careMode) {
            Steady.Scroll nsc = new Steady.Scroll(this, t);
            LinearLayout ncol = Ui.column(this); ncol.setPadding(t.side(24), t.dp(52), t.side(24), t.dp(120));
            nsc.addView(ncol, Ui.wide());
            nuntius = new NuntiusPage(this, t, ncol, bg, ui);
            deck.addPage(nsc); NUNTIUS = at++;
        } else { nuntius = null; NUNTIUS = -1; }
        if (Device.calls(this)) {        // (a tablet or reader that can't call has no Calls page)
            callsPage = Ui.column(this); callsPage.setPadding(t.side(20), t.dp(52), t.side(20), t.dp(120));
            Steady.Scroll csc = new Steady.Scroll(this, t); csc.addView(callsPage, Ui.wide());
            deck.addPage(csc); CALLS = at++;
        } else { callsPage = null; CALLS = -1; }
        homeScroll = new Steady.Scroll(this, t);
        // Caretaken: Home is seen whole, at any text size, without scrolling
        if (Care.on(this)) homeScroll.addView(new Ui.Fit(this, buildHome(), homeScroll, .85f, t.large() ? 0 : t.dp(104)), Ui.wide());
        else homeScroll.addView(buildHome(), Ui.wide());
        deck.addPage(homeScroll); HOME = at++;
        if (Device.texts(this)) {        // (nor Messages, when it can't text)
            messagesPage = Ui.column(this); messagesPage.setPadding(t.side(20), t.dp(52), t.side(20), t.dp(120));
            Steady.Scroll msc = new Steady.Scroll(this, t); msc.addView(messagesPage, Ui.wide());
            deck.addPage(msc); MESSAGES = at++;
        } else { messagesPage = null; MESSAGES = -1; }
        Steady.Scroll wx = new Steady.Scroll(this, t);
        weatherPage = Ui.column(this);
        weatherPage.setPadding(t.side(24), t.dp(56), t.side(24), t.dp(110));
        wx.addView(weatherPage, Ui.wide());
        deck.addPage(wx); WEATHER = at++;
        int back = keepName != null ? pageIndex(keepName) : -1;
        deck.page = back >= 0 ? back : HOME; deck.go(deck.page, false);
        root.addView(deck, Ui.fill());

        root.addView(buildStrip(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, t.dp(40), Gravity.TOP));
        root.addView(buildTabs(), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        if (careMode && t.large()) tabRow.setVisibility(View.GONE);      // big Caretaken Home has its own buttons for every page

        // during a call, a way back to it (pressing Home leaves the call screen behind)
        callBar = Ui.primary(this, t, "Back to the call", v -> CallActivity.bringBack(this));
        FrameLayout.LayoutParams cbp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP);
        cbp.topMargin = t.dp(44); cbp.leftMargin = cbp.rightMargin = t.dp(18);
        callBar.setElevation(t.dp(14)); callBar.setVisibility(View.GONE);
        root.addView(callBar, cbp);

        sheet = new FrameLayout(this); sheet.setVisibility(View.GONE); sheet.setBackgroundColor(t.paperHi);
        { Bitmap sp = Paper.ready(this, W, H, t); if (sp != null) sheet.setBackground(new android.graphics.drawable.BitmapDrawable(getResources(), sp)); }   // the same paper as everywhere sheet.setElevation(t.dp(12));
        root.addView(sheet, Ui.fill());

        setContentView(root);
        renderSummary();          // first in the queue, so it's in place before the plates fade in (nothing shifts under them)
        loadApps();
        tickNow(); updateWeather(); updateStrip(); warmVoice();
        if (Care.on(this)) renderCare(); else { nuntius.render(); nuntius.sync(); }
        renderPages();
    }

    private View buildStrip() {
        LinearLayout s = Ui.row(this);
        s.setPadding(t.dp(18), t.dp(8), t.dp(18), 0);
        s.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{t.paper, t.paper, 0x00000000}));
        stripTime = Ui.caps(this, t, "", 15, t.sepia); stripTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        stripRight = Ui.caps(this, t, "", 15, t.sepia); stripRight.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        s.addView(stripTime); s.addView(new View(this), Ui.weight()); s.addView(stripRight);
        s.setMinimumHeight(t.dp(40));
        Steady.tap(s, t, v -> Guard.openShade());          // tap the strip for the shade (no pulling needed)
        s.setContentDescription("Open the shade");
        return s;
    }

    private LinearLayout tabRow;
    private ImageView paperView;
    private static final float PARALLAX = 1f;       // the paper moves with the pages: one solid sheet, nothing sliding against anything
    private static final float PAPER_MARGIN = .1f;   // and has a tenth of a screen to spare at each end

    private View buildTabs() {
        LinearLayout r = Ui.row(this);
        tabRow = r;
        r.setGravity(Gravity.CENTER);
        r.setPadding(t.side(8), t.dp(30), t.side(8), t.dp(28));   // clear of the gesture bar
        // and clear of whatever the device keeps at the bottom: three buttons, a tablet's taskbar (they differ by device)
        r.setOnApplyWindowInsetsListener((v, ins) -> {
            int b = ins.getInsets(android.view.WindowInsets.Type.navigationBars() | android.view.WindowInsets.Type.tappableElement()).bottom;
            v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), Math.max(t.dp(28), b + t.dp(6)));
            return ins;
        });
        r.setBackground(new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                new int[]{t.paper2, t.paper2, t.paper2, (t.paper2 & 0x00ffffff) | 0xcc000000, 0x00000000}));
        List<String> names = new ArrayList<>();
        if (NUNTIUS >= 0) names.add("Nuntius");
        if (CALLS >= 0) names.add("Calls");
        names.add("Home");
        if (MESSAGES >= 0) names.add("Messages");
        names.add("Weather");
        tabs = new TextView[names.size()];
        for (int k = 0; k < tabs.length; k++) {
            TextView tab = Ui.caps(this, t, names.get(k), 15, t.sepia);
            tab.setGravity(Gravity.CENTER); tab.setMinHeight(t.target(56)); tab.setPadding(t.dp(2), 0, t.dp(2), 0);
            tab.setText(names.get(k).toUpperCase(Locale.ROOT)); tab.setLetterSpacing(.06f);
            tab.setMaxLines(1);           // (not setSingleLine: that stops the text from shrinking to fit)
            // every tab fits on one line, however many there are and however large the text
            tab.setAutoSizeTextTypeUniformWithConfiguration(12, Math.round(Math.min(t.sp(15), 15 * 1.25f)), 1, TypedValue.COMPLEX_UNIT_SP);
            final int page = k;
            Steady.tap(tab, t, v -> deck.go(page, true));
            tab.setContentDescription(names.get(k));
            r.addView(tab, Ui.weight());
            tabs[k] = tab;
        }
        tabHome = tabs[HOME];
        tabsFollow(deck.page);
        // all tabs the same size: once each has shrunk to fit, they all take the smallest
        r.post(() -> {
            float min = Float.MAX_VALUE;
            for (TextView tab : tabs) min = Math.min(min, tab.getTextSize());
            for (TextView tab : tabs) { tab.setAutoSizeTextTypeWithDefaults(TextView.AUTO_SIZE_TEXT_TYPE_NONE); tab.setTextSize(TypedValue.COMPLEX_UNIT_PX, min); }
            // then even gaps between the words (equal cells left CALLS adrift and MESSAGES touching WEATHER)
            for (TextView tab : tabs) tab.setLayoutParams(new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        });
        return r;
    }

    /** The tabs' colours follow the deck smoothly as it moves: no tab changes all at once. */
    private void tabsFollow(float pos) {
        if (tabHome == null) return;
        android.animation.ArgbEvaluator mix = new android.animation.ArgbEvaluator();
        for (int k = 0; k < tabs.length; k++) {
            float near = Math.max(0, 1 - Math.abs(pos - k));
            tabs[k].setTextColor((int) mix.evaluate(near, t.sepia, t.ink));
            tabs[k].setAlpha(.7f + .3f * near);
        }
    }

    private void tabColours(int i) { tabsFollow(i); }

    /** A page has settled: anything slow (fetching Nuntius) happens now, never during the glide. */
    private void showTab(int i) {
        tabColours(i);
        if (i == NUNTIUS && nuntius != null && !Care.on(this)) nuntius.sync();
    }

    private View buildHome() {
        LinearLayout col = Ui.column(this);
        final boolean care = Care.on(this);
        col.setPadding(t.side(0), t.dp(care ? 40 : 46), t.side(0), t.dp(care ? 4 : 120));      // (Caretaken: the room for the tabs is kept by Ui.Fit)
        View moon = new View(this) {
            @Override protected void onDraw(Canvas c) { Paper.moon(c, getWidth() / 2f, getHeight() / 2f, Math.min(getWidth(), getHeight()) / 2f - t.dp(1), t); }
        };
        LinearLayout.LayoutParams mp = Ui.lp(t.dp(t.large() ? 32 : 26), t.dp(t.large() ? 32 : 26)); mp.gravity = Gravity.CENTER_HORIZONTAL;
        if (!care) col.addView(moon, mp);      // Caretaken: every line on Home earns its place
        time = Ui.centered(Ui.text(this, t, "", care ? 60 : 84, t.ink, Theme.regular)); time.setLetterSpacing(-.02f);
        date = Ui.centered(Ui.text(this, t, "", 21, t.sepia, Theme.regular));
        weatherLine = Ui.centered(Ui.caps(this, t, "", 15, t.sepia));
        season = Ui.centered(Ui.caps(this, t, "", 13, t.sage));
        if (t.large()) weatherLine.setTypeface(Theme.regular);
        greeting = Ui.centered(Ui.text(this, t, "", 18, t.sage, Theme.italic));
        if (care && t.large()) {           // one line: the time, and the day beside it
            time.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(36)); date.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(15)); date.setGravity(Gravity.START);
            LinearLayout head = Ui.row(this); head.setGravity(Gravity.CENTER_VERTICAL); head.setPadding(t.dp(22), 0, t.dp(22), 0);
            head.addView(time, Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            View upright = new View(this); upright.setBackgroundColor(((t.gold) & 0x00ffffff) | 0x99000000);
            LinearLayout.LayoutParams ul = Ui.lp(t.dp(1), t.dp(56)); ul.leftMargin = t.dp(16); ul.rightMargin = t.dp(16);
            head.addView(upright, ul);
            date.setTypeface(Theme.italic);
            head.addView(date, Ui.weight());
            col.addView(head, Ui.wide());
            col.addView(CarePages.ornament(this, t), Ui.wide(t.dp(8)));
        } else {
            col.addView(time, Ui.wide(t.sdp(2)));
            if (!care) col.addView(greeting, Ui.wide(t.sdp(2)));
            col.addView(date, Ui.wide(t.sdp(4)));
        }
        if (!(care && t.large())) col.addView(weatherLine, Ui.wide(t.sdp(care ? 4 : 8)));   // Caretaken at big sizes: the calls come before the weather
        if (!care) col.addView(season, Ui.wide(t.sdp(4)));
        favBox = null;
        if (!care) {
            favBox = Ui.column(this); favBox.setVisibility(View.GONE);
            LinearLayout.LayoutParams fp = Ui.wide(t.sdp(14)); fp.leftMargin = fp.rightMargin = t.dp(22);
            col.addView(favBox, fp);
        }
        // the apps in use, in Herbarium's own words: the next turn or a ride on its way, and what's playing (Daily)
        for (View v : new View[]{new Daily.LiveLines(this, t), new Daily.Playing(this, t)}) {
            LinearLayout.LayoutParams dp = Ui.wide(t.sdp(12)); dp.leftMargin = dp.rightMargin = t.dp(22);
            col.addView(v, dp);
        }
        summaryCard = Ui.column(this);
        if (care && t.large()) summaryCard.setVisibility(View.GONE);
        LinearLayout.LayoutParams scp = Ui.wide(care && t.large() ? t.dp(8) : t.sdp(16)); scp.leftMargin = scp.rightMargin = t.dp(22);
        col.addView(summaryCard, scp);

        if (Care.on(this)) {
            careBox = Ui.column(this);
            LinearLayout.LayoutParams cbp = Ui.wide(t.large() ? t.dp(8) : t.sdp(10)); cbp.leftMargin = cbp.rightMargin = t.dp(20);
            col.addView(careBox, cbp);
            // settings are for the helper: a quiet button that opens only after a 3-second hold (no stray tap gets in)
            TextView access = Ui.text(this, t, "For helpers: hold for settings", 16, t.ink, Theme.regular); access.setAlpha(.8f);
            access.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);       // for the helper: the person's text size needn't make it big
            access.setGravity(Gravity.CENTER); access.setMinHeight(t.target(56)); access.setAlpha(.75f);
            access.setContentDescription("Settings, for helpers. Touch and hold for three seconds.");
            // while held it counts down ("Keep holding… 2"), and a short buzz says it has opened
            final long[] downAt = {0};
            final Runnable openSettings = () -> {
                try { android.os.Vibrator vib = getSystemService(android.os.Vibrator.class); if (vib != null) vib.vibrate(android.os.VibrationEffect.createOneShot(60, android.os.VibrationEffect.DEFAULT_AMPLITUDE)); } catch (Exception x) { /* no buzz, still opens */ }
                access.setText("For helpers: hold for settings");
                startActivity(new Intent(this, AccessActivity.class));
            };
            final Runnable[] count = new Runnable[1];
            count[0] = () -> {
                long left = 3000 - (android.os.SystemClock.uptimeMillis() - downAt[0]);
                if (left <= 0 || downAt[0] == 0) return;
                access.setText("Keep holding… " + (int) Math.ceil(left / 1000.0));
                ui.postDelayed(count[0], 250);
            };
            access.setOnTouchListener((v, e) -> {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) { downAt[0] = android.os.SystemClock.uptimeMillis(); ui.post(count[0]); ui.postDelayed(openSettings, 3000); }
                else if (e.getActionMasked() == android.view.MotionEvent.ACTION_UP || e.getActionMasked() == android.view.MotionEvent.ACTION_CANCEL) {
                    downAt[0] = 0; ui.removeCallbacks(count[0]); ui.removeCallbacks(openSettings); access.setText("For helpers: hold for settings"); }
                return true;
            });
            col.addView(access, Ui.wide(t.large() ? t.dp(4) : t.sdp(14)));
            return col;
        }

        // Seek
        LinearLayout bar = Ui.row(this);
        bar.setMinimumHeight(t.target(56));
        View glass = new View(this) {
            @Override protected void onDraw(Canvas c) {
                float s = getWidth() / 22f; Paint p = new Paint(Paint.ANTI_ALIAS_FLAG); p.setStyle(Paint.Style.STROKE); p.setColor(t.sepia);
                p.setStrokeWidth(1.3f * s); c.drawCircle(9 * s, 9 * s, 6 * s, p);
                p.setStrokeWidth(1.6f * s); p.setStrokeCap(Paint.Cap.ROUND); c.drawLine(13.5f * s, 13.5f * s, 19 * s, 19 * s, p);
                Paper.spark(c, 9 * s, 9 * s, 2.4f * s, t.gold);
            }
        };
        bar.addView(glass, Ui.lp(t.sdp(26), t.sdp(26)));
        seek = new EditText(this);
        seek.setHint(t.huge() ? "Find…" : "Find an app…"); seek.setHintTextColor(t.sepia); seek.setTextColor(t.ink); seek.setTypeface(Theme.regular);
        seek.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.sp(20)); seek.setBackground(null); seek.setSingleLine(true);
        seek.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS); seek.setImeOptions(EditorInfo.IME_ACTION_GO);
        seek.setPadding(t.sdp(10), 0, t.sdp(10), 0);
        bar.addView(seek, Ui.weight());
        TextView clear = Ui.text(this, t, "×", 26, t.sepia, Theme.regular); clear.setGravity(Gravity.CENTER); clear.setMinWidth(t.target(48)); clear.setMinHeight(t.target(48));
        clear.setVisibility(View.GONE);
        Steady.tap(clear, t, v -> { seek.setText(""); hideKeyboard(); });
        bar.addView(clear);
        LinearLayout seekWrap = Ui.column(this);
        seekWrap.addView(bar, Ui.wide());
        View line = new View(this); line.setBackgroundColor(t.sepia); seekWrap.addView(line, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, t.dp(1)));
        LinearLayout.LayoutParams sp = Ui.wide(t.sdp(14)); sp.leftMargin = sp.rightMargin = t.dp(22);
        col.addView(seekWrap, sp);
        seek.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable e) { clear.setVisibility(e.length() > 0 ? View.VISIBLE : View.GONE); renderResults(); if (e.length() > 0) liftSeek(seekWrap); }
        });
        // the results must show above the keyboard: bring the search line up to the top of the screen
        seek.setOnFocusChangeListener((v, has) -> { if (has) liftSeek(seekWrap); });
        seek.setOnEditorActionListener((v, id, ev) -> { if (results.getChildCount() > 0 && results.getChildAt(0).getTag() instanceof Apps.App) { Apps.launch(this, (Apps.App) results.getChildAt(0).getTag()); } return true; });

        // the plates
        grid = new GridLayout(this);
        int cols = t.scale < 1.35f ? 3 : t.scale < 1.75f ? 2 : 1;     // and at 1 column the plates become an index (see renderGrid)
        grid.setColumnCount(cols);
        grid.setPadding(t.dp(14), t.sdp(14), t.dp(14), t.dp(10));
        col.addView(grid, Ui.wide());
        results = Ui.column(this); results.setVisibility(View.GONE);
        col.addView(results, Ui.wide(t.sdp(8)));

        TextView access = Ui.button(this, t, "✦  Settings", v -> startActivity(new Intent(this, AccessActivity.class)));
        if (chapters.isEmpty()) { grid.setAlpha(0f); access.setAlpha(0f); } settingsButton = access;   // shown with the plates (loadApps)
        LinearLayout.LayoutParams ap = Ui.wide(t.sdp(26)); ap.leftMargin = ap.rightMargin = t.dp(40);
        col.addView(access, ap);
        return col;
    }

    // ------------------------------------------------------------------ apps and plates
    private void loadApps() {
        appsSeen = Apps.changes;
        bg.execute(() -> {
            List<Apps.App> a = Apps.all(this);
            java.util.Set<String> blocked = State.locked(this) ? State.packages(this) : new java.util.HashSet<>();
            List<Apps.App> open = new ArrayList<>();
            for (Apps.App x : a) if (!blocked.contains(x.pkg) && State.appAllowed(this, x.pkg)) open.add(x);
            List<Apps.Chapter> ch = Apps.chapters(this, open);
            java.util.Map<String, android.content.pm.ShortcutInfo> kept = Daily.kept(this, Apps.favourites(this));
            ui.post(() -> {
                apps = a; chapters = ch; renderGrid(); renderResults(); renderFavourites(open, kept);
                if (plateViews.isEmpty()) revealGrid();
                else ui.postDelayed(this::revealGrid, 2500);       // in case the plates are slow: never leave Home half-hidden
            });
        });
    }

    /** The apps kept on Home (Settings, Home and look): one tap each, two to a row, one to a row at big sizes. None: nothing shows. */
    private void renderFavourites(List<Apps.App> open, java.util.Map<String, android.content.pm.ShortcutInfo> kept) {
        if (favBox == null) return;
        favBox.removeAllViews();
        java.util.Map<String, Apps.App> byKey = new java.util.HashMap<>();
        for (Apps.App x : open) byKey.put(x.key(), x);            // only what may open now (Clausus), and only what is still on the phone
        List<TextView> buttons = new ArrayList<>();
        java.util.Set<String> openPkgs = new java.util.HashSet<>();
        for (Apps.App x : open) openPkgs.add(x.pkg);
        for (String k : Apps.favourites(this)) {
            android.content.pm.ShortcutInfo sc = kept.get(k);
            if (sc != null && openPkgs.contains(sc.getPackage())) {        // one of an app's own shortcuts ("Maps: Home")
                String l = Daily.homeLabel(this, sc);
                TextView b = Ui.button(this, t, l, v -> Daily.start(this, sc, v));
                Ui.ellipsize(b, 1); b.setContentDescription(l); buttons.add(b);
                continue;
            }
            Apps.App a = byKey.get(k);
            if (a == null) continue;
            TextView b = Ui.button(this, t, a.label, v -> Apps.launch(this, a, v));
            Ui.ellipsize(b, 1); b.setContentDescription("Open " + a.label);
            buttons.add(b);
        }
        for (int i = 0; i < buttons.size(); i++) {
            int top = i == 0 ? 0 : t.sdp(8);
            if (t.large() || i + 1 == buttons.size()) { favBox.addView(buttons.get(i), Ui.wide(top)); continue; }
            favBox.addView(Ui.sideBySide(this, t, buttons.get(i), buttons.get(i + 1)), Ui.wide(top)); i++;
        }
        favBox.setVisibility(buttons.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private void renderGrid() {
        if (grid == null) return;
        grid.removeAllViews(); plateViews.clear();
        int cols = grid.getColumnCount();
        if (cols == 1) { renderIndex(); return; }
        int W = getResources().getDisplayMetrics().widthPixels - t.dp(28) - 2 * t.side(0);   // (the column Home sits in; narrower than the screen on a tablet)
        int cellW = W / cols, gap = t.dp(cols == 1 ? 40 : 6);
        int plateW = Math.min(cellW - gap * 2, t.dp(cols == 1 ? 220 : 400));
        List<TextView> names = new ArrayList<>();
        for (int i = 0; i < chapters.size(); i++) {
            Apps.Chapter c = chapters.get(i);
            LinearLayout cell = Ui.column(this); cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(gap, t.sdp(8), gap, t.sdp(8));
            ImageView img = new ImageView(this);
            // the plate, with the chapter's seal at its foot (a handset, a coin, a book…), so it's recognised at a glance
            FrameLayout plate = new FrameLayout(this);
            plate.addView(img, new FrameLayout.LayoutParams(plateW, Math.round(plateW * 320f / 200f)));
            int seal = Math.round(plateW * .3f);
            FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(seal, seal, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL); sp.bottomMargin = Math.round(plateW * .04f);
            plate.addView(Glyph.seal(this, t, c.name), sp);
            cell.addView(plate, Ui.lp(plateW, Math.round(plateW * 320f / 200f)));
            TextView name = Ui.centered(Ui.caps(this, t, c.name, 17, t.ink));
            Ui.ellipsize(name, 1);
            names.add(name);
            TextView n = Ui.centered(Ui.text(this, t, c.apps.size() + (c.apps.size() == 1 ? " app" : " apps"), 14, t.sepia, Theme.regular));
            cell.addView(name, Ui.wide(t.sdp(4))); cell.addView(n, Ui.wide(t.sdp(2)));
            GridLayout.LayoutParams gp = new GridLayout.LayoutParams(); gp.width = cellW; gp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            grid.addView(cell, gp);
            final int idx = i;
            Steady.tap(cell, t, v -> openChapter(idx));
            cell.setContentDescription(c.name + ", " + c.apps.size() + " apps");
            plateViews.add(img);
        }
        // every name whole on one line ("READING & TV", not "READING & …"), and all of them the same size
        float fit = 1f;
        for (TextView nm : names) { float w = nm.getPaint().measureText(nm.getText().toString()); if (w > 0) fit = Math.min(fit, (cellW - gap * 2) / w); }
        if (fit < 1f) {
            float px = Math.max(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 11, getResources().getDisplayMetrics()), (float) Math.floor(names.get(0).getTextSize() * fit * .97f));
            for (TextView nm : names) nm.setTextSize(TypedValue.COMPLEX_UNIT_PX, px);
        }
        drawPlates(plateW);
    }

    /** At big text sizes the chapters become an index: a small engraved plate beside each name, read like a list. */
    private void renderIndex() {
        int W = getResources().getDisplayMetrics().widthPixels - t.dp(28) - 2 * t.side(0);
        int thumb = t.dp(62);
        for (int i = 0; i < chapters.size(); i++) {
            Apps.Chapter c = chapters.get(i);
            LinearLayout row = Ui.row(this); row.setPadding(t.dp(14), t.dp(10), t.dp(10), t.dp(10));
            row.setMinimumHeight(t.target(80));
            ImageView img = new ImageView(this);
            LinearLayout.LayoutParams ip = Ui.lp(thumb, Math.round(thumb * 1.6f)); ip.rightMargin = t.dp(16);
            FrameLayout plate = new FrameLayout(this);
            plate.addView(img, new FrameLayout.LayoutParams(thumb, Math.round(thumb * 1.6f)));
            int seal = Math.round(thumb * .62f);
            FrameLayout.LayoutParams sp = new FrameLayout.LayoutParams(seal, seal, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            plate.addView(Glyph.seal(this, t, c.name), sp);
            row.addView(plate, ip);
            LinearLayout words = Ui.column(this);
            TextView nm = Ui.text(this, t, c.name, 24, t.ink, Theme.semi);
            // one line, shrinking only as much as it must (never below a comfortably large size), so no word is ever split
            nm.setMaxLines(1);
            nm.setAutoSizeTextTypeUniformWithConfiguration(Math.round(Math.min(t.sp(24), 26)), Math.round(t.sp(24)), 1, TypedValue.COMPLEX_UNIT_SP);
            words.addView(nm, Ui.wide());
            words.addView(Ui.text(this, t, c.apps.size() + (c.apps.size() == 1 ? " app" : " apps"), 16, t.sepia, Theme.italic), Ui.wide(t.dp(2)));
            row.addView(words, Ui.weight());
            row.addView(Ui.text(this, t, "›", 30, t.gold, Theme.regular));
            View rule = Ui.rule(this, t);
            LinearLayout cell = Ui.column(this); cell.addView(row, Ui.wide());
            LinearLayout.LayoutParams rp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, t.dp(1)); rp.leftMargin = t.dp(20); rp.rightMargin = t.dp(20);
            cell.addView(rule, rp);
            GridLayout.LayoutParams gp = new GridLayout.LayoutParams(); gp.width = W; gp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            grid.addView(cell, gp);
            final int idx = i;
            Steady.tap(row, t, v -> openChapter(idx));
            row.setContentDescription(c.name + ", " + c.apps.size() + " apps");
            plateViews.add(img);
        }
        drawPlates(thumb);
    }

    /** Draw the plates off the main thread; reuse today's from disk if they're already drawn. */
    /** The plates and the Settings button fade in together, once the first row of plates is drawn (no names without pictures). */
    private void revealGrid() {
        for (View v : new View[]{grid, settingsButton}) if (v != null && v.getAlpha() < 1f && v.animate() != null) v.animate().alpha(1f).setDuration(240).start();
    }

    private void drawPlates(int w) {
        final Theme th = t; final Engraving.Look look = Engraving.look(this);
        final String k = (th.night ? "n" : "d") + Engraving.dayNumber() + "-" + w + "-" + th.contrast + "-" + look.key();
        final int n = plateViews.size();
        final int[] which = new int[n];
        for (int i = 0; i < n && i < chapters.size(); i++) which[i] = Apps.plateIndex(chapters.get(i).name);
        plates.execute(() -> {
            File dir = new File(Theme.cache(this), "plates"); dir.mkdirs();
            for (int i = 0; i < n; i++) {
                File f = new File(dir, k + "-" + which[i] + ".png");
                Bitmap b = f.exists() ? BitmapFactory.decodeFile(f.getPath()) : null;
                if (b == null) {
                    b = Engraving.plate(which[i], w, th, true, look);
                    try (FileOutputStream o = new FileOutputStream(f)) { b.compress(Bitmap.CompressFormat.PNG, 100, o); } catch (Exception x) { Problems.note("HomeActivity.drawPlates", x); }
                }
                final Bitmap fb = b; final int fi = i;
                ui.post(() -> {
                    if (fi < plateViews.size()) plateViews.get(fi).setImageBitmap(fb);
                    if (fi == Math.min(n, 3) - 1) revealGrid();      // the first row is ready
                });
            }
            File[] old = dir.listFiles();
            if (old != null) for (File f : old) if (!f.getName().startsWith(k)) f.delete();
        });
    }

    private View appRow(Apps.App a) {
        LinearLayout r = Ui.row(this);
        r.setMinimumHeight(t.target(64)); r.setPadding(t.dp(26), t.dp(10), t.dp(26), t.dp(10));
        TextView mono = Ui.caps(this, t, a.letter(), 17, t.sepia); mono.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(); g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(t.paperHi); g.setStroke(t.dp(1), t.sepia); mono.setBackground(g);
        int ms = t.large() ? t.dp(48) : t.sdp(40);
        r.addView(mono, Ui.lp(ms, ms));
        if (t.large()) mono.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        TextView label = Ui.body(this, t, a.label, 22); Ui.ellipsize(label, 2);
        if (t.large()) {   // one line that shrinks just enough, so a word is never split
            label.setMaxLines(1);
            label.setAutoSizeTextTypeUniformWithConfiguration(24, Math.round(t.sp(22)), 1, TypedValue.COMPLEX_UNIT_SP);
        }
        LinearLayout.LayoutParams lp = Ui.weight(); lp.leftMargin = t.large() ? t.dp(16) : t.sdp(16);
        r.addView(label, lp);
        r.setTag(a);
        r.setContentDescription(a.label);
        Steady.tap(r, t, v -> Apps.launch(this, a, r));
        return r;
    }

    private void liftSeek(View wrap) {
        homeScroll.postDelayed(() -> {
            int to = Math.max(0, wrap.getTop() - t.dp(56));
            if (Math.abs(homeScroll.getScrollY() - to) > t.dp(8)) homeScroll.smoothScrollTo(0, to);
        }, 150);
    }

    private void renderResults() {
        if (results == null || seek == null) return;
        String q = seek == null ? "" : seek.getText().toString().trim().toLowerCase(Locale.ROOT);
        boolean seeking = !q.isEmpty();
        grid.setVisibility(seeking ? View.GONE : View.VISIBLE);
        results.setVisibility(seeking ? View.VISIBLE : View.GONE);
        results.removeAllViews();
        results.setMinimumHeight(seeking ? getResources().getDisplayMetrics().heightPixels : 0);   // room to lift the search line
        if (!seeking) return;
        List<Apps.App> hits = new ArrayList<>();
        for (Apps.App a : apps) if (a.label.toLowerCase(Locale.ROOT).contains(q)) hits.add(a);
        hits.sort((a, b) -> { int d = a.label.toLowerCase(Locale.ROOT).indexOf(q) - b.label.toLowerCase(Locale.ROOT).indexOf(q); return d != 0 ? d : a.label.compareToIgnoreCase(b.label); });
        if (hits.isEmpty()) { TextView e = Ui.text(this, t, "No app by that name.", 19, t.sepia, Theme.regular); e.setPadding(t.dp(26), t.sdp(20), t.dp(26), 0); results.addView(e); }
        for (Apps.App a : hits) {
            View r = appRow(a);
            if (!State.appAllowed(this, a.pkg)) {
                r.setAlpha(.5f);
                TextView nn = Ui.caps(this, t, "Not now", 13, t.sepia);
                ((LinearLayout) r).addView(nn);
                r.setContentDescription(a.label + ", not now: Clausus is on");
                Steady.tap(r, t, v -> startActivity(new Intent(this, NotNowActivity.class).putExtra("pkg", a.pkg)));
            }
            results.addView(r, Ui.wide());
        }
        if (q.length() >= 3 && !Care.on(this) && Daily.allowed(this, Daily.WIKIPEDIA)) {         // not an app? the encyclopedia may know it
            String typed = seek.getText().toString().trim();
            TextView look = Ui.button(this, t, "Look up \u201c" + typed + "\u201d in the encyclopedia", v -> startActivity(new Intent(this, EncyclopediaActivity.class).putExtra("q", typed)));
            Ui.ellipsize(look, 2);
            LinearLayout.LayoutParams lp = Ui.wide(t.sdp(16)); lp.leftMargin = lp.rightMargin = t.dp(26);
            results.addView(look, lp);
        }
    }

    // ------------------------------------------------------------------ the notification summary
    // ------------------------------------------------------------------ Caretaken mode
    private LinearLayout careBox, peoplePage;

    /** Calls to return, favourites and the three apps on Home; everyone on the People page. */
    /** The Calls and Messages pages (read off the main thread). */
    private void renderPages() {
        if (callsPage != null) HomePages.fillCalls(this, t, callsPage, bg, ui);
        if (messagesPage != null) HomePages.fillMessages(this, t, messagesPage, bg, ui);
    }

    // ---- Caretaken Home is always seen whole: at big text sizes it steps the size down until everything fits
    private static final float FIT_STEP = .25f;
    /** The theme Home is drawn with: the person's own, or in Caretaken mode the largest size that fits. */
    private Theme themeNow() {
        Theme base = Theme.get(this);
        if (!Care.on(this) || base.large()) return base;      // big sizes: the compact Caretaken Home fits at the real size
        android.content.SharedPreferences p = Theme.prefs(this);
        if (p.getFloat("careFitBase", 0) != base.scale) return base;       // the person changed the text size: start again
        float fit = p.getFloat("careFit", 0);
        return fit > 0 ? base.withScale(this, Math.max(fit, base.scale * .5f)) : base;
    }
    private boolean careDrawn, summaryDrawn; private int careItems, summaryItems;
    /** Once the calls, favourites and summary are all on screen: too tall? one step smaller. Less to show than last time? start again. */
    private void checkCareFit() {
        if (!Care.on(this) || t.large() || homeScroll == null || homeScroll.getChildCount() == 0 || !careDrawn || !summaryDrawn) return;
        ui.postDelayed(() -> {
            if (homeScroll == null || homeScroll.getChildCount() == 0 || homeScroll.getHeight() == 0) return;
            android.content.SharedPreferences p = Theme.prefs(this);
            Theme base = Theme.get(this);
            int sig = careItems * 100 + summaryItems;      // what there is to show (calls, favourites, summary lines), not how it's drawn
            int savedSig = p.getInt("careFitSig", -1);
            if (savedSig != -1 && sig < savedSig && t.scale < base.scale) {         // fewer things now: try the person's own size again
                p.edit().putFloat("careFit", 0).putInt("careFitSig", sig).apply(); build(); return;
            }
            int content = homeScroll.getChildAt(0).getHeight() - t.dp(104), room = homeScroll.getHeight() - t.dp(104);   // (the tabs' room is in both)
            float floor = Math.max(1f, base.scale * .5f);        // never below half of the person's size: past that, the page is drawn a little smaller instead
            if (content > room + t.dp(2) && t.scale > floor + .01f) {
                p.edit().putFloat("careFitBase", base.scale).putFloat("careFit", Math.max(floor, t.scale - FIT_STEP)).putInt("careFitSig", sig).apply();
                build();
            } else if (sig != savedSig) p.edit().putInt("careFitSig", sig).apply();
        }, 60);
    }

    /** Texts from people that are waiting for him (unanswered, not put away, not older than a week unless unread). */
    private List<Texts.Conv> waitingTexts() {
        List<Texts.Conv> out = new ArrayList<>();
        if (!Texts.isDefault(this)) return out;
        java.util.Set<String> mine = MmsWork.myNumbers(this);
        try {
            for (Texts.Conv v : Texts.conversations(this)) {
                if (v.pile != Sorter.PEOPLE || v.answered || HomePages.putAway(this, v)) continue;
                if (!v.group && !v.addresses.isEmpty() && mine.contains(Sorter.key(v.addresses.get(0)))) continue;
                if (System.currentTimeMillis() - v.date > 7 * 86_400_000L && v.unread == 0) continue;
                out.add(v);
                if (out.size() >= 8) break;
            }
        } catch (Exception x) { Problems.note("HomeActivity.waitingTexts", x); }
        return out;
    }

    /** As many letters as fit on the screen whole; the rest are counted underneath. */
    private void fitLetters(LinearLayout box) {
        box.post(() -> {
            if (careBox != box || homeScroll == null || homeScroll.getChildCount() == 0) return;
            View content = homeScroll.getChildAt(0);
            if (content.getHeight() > homeScroll.getHeight() && CarePages.dropLetter(box)) fitLetters(box);
        });
    }

    private void renderCare() {
        if (careBox != null) {
            final LinearLayout box = careBox;
            bg.execute(() -> {          // the call log and contacts are read off the main thread (a cold provider can take seconds)
                List<Missed.Call> w = Missed.waiting(this); List<CarePages.Person> f = CarePages.starred(this);
                final List<Texts.Conv> letters = t.large() ? waitingTexts() : new ArrayList<>();
                if (t.large()) {
                    ui.post(() -> { if (careBox == box && !isDestroyed()) {
                        CarePages.fillFeed(this, t, box, this::renderCare, () -> deck.go(CALLS, true), w, f, letters, () -> deck.go(MESSAGES, true));
                        fitLetters(box);
                    } });
                    return;
                }
                ui.post(() -> { if (careBox == box && !isDestroyed()) { CarePages.fill(this, t, box, this::renderCare, () -> deck.go(CALLS, true), w, f); careItems = w.size() * 10 + f.size(); careDrawn = true; checkCareFit(); } });
            });
        }
        if (peoplePage != null) CarePages.fillPeople(this, t, peoplePage);
    }

    private void renderSummary() {
        if (summaryCard == null) return;
        if (!Notes.enabled(this)) { summaryCard.removeAllViews(); return; }   // set up from Accessibility
        final LinearLayout card = summaryCard;
        bg.execute(() -> {           // reads the call log and contacts: never on the main thread
            Summary s = Summary.of(this);
            ui.post(() -> { if (summaryCard == card && !isDestroyed()) { showSummary(s); summaryItems = s.headline.split("\n").length; summaryDrawn = true; checkCareFit(); } });
        });
    }

    private void showSummary(Summary s) {
        summaryCard.removeAllViews();
        TextView h = Ui.text(this, t, s.styled(t), 20, t.ink, Theme.regular);
        if (Care.on(this) && t.large()) {
            h.setText(s.oneLine()); h.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(15)); h.setMaxLines(2); h.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        if (s.first.isEmpty() && s.quieter.isEmpty()) Ui.centered(h);
        summaryCard.addView(h, Ui.wide());
        if (s.first.isEmpty() && s.quieter.isEmpty()) return;
        TextView read = Ui.button(this, t, "Read it to me", v -> speak(Summary.of(this).spoken()));
        TextView see = Ui.button(this, t, "See them all", v -> openNotes());
        read.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(14)); see.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.btn(14));
        if (Care.on(this) && t.large()) {      // no buttons: the lines open the list (Read it to me is there)
            Steady.tap(h, t, v -> openNotes()); h.setContentDescription(s.spoken() + ". Tap to see them all.");
        } else if (Summary.canSpeak(this)) summaryCard.addView(Care.on(this) ? Ui.sideBySide(this, t, read, see) : Ui.pair(this, t, read, see), Ui.wide(t.sdp(10)));
        else summaryCard.addView(see, Ui.wide(t.sdp(10)));
    }

    private void speak(String text) {
        if (ttsReady) { tts.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "summary"); return; }
        ttsWaiting = text;                       // spoken the moment the voice is ready
        warmVoice();
    }

    private boolean ttsReady; private String ttsWaiting;

    /** Start the voice early (when the screen opens), so the first "Read it to me" speaks at once. */
    private void warmVoice() {
        if (tts != null || !Summary.canSpeak(this)) return;
        tts = new android.speech.tts.TextToSpeech(this, st -> {
            if (st != android.speech.tts.TextToSpeech.SUCCESS) return;
            tts.setSpeechRate(.9f); ttsReady = true;
            if (ttsWaiting != null) { tts.speak(ttsWaiting, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "summary"); ttsWaiting = null; }
        });
    }

    /** Everything Herbarium is holding, grouped: what needs the person first, then what can wait. */
    private void openNotes() {
        sheet.removeAllViews();
        Steady.Scroll sc = new Steady.Scroll(this, t);
        LinearLayout col = Ui.column(this); col.setPadding(t.side(22), t.dp(48), t.side(22), t.dp(60));
        Summary s = Summary.of(this);
        col.addView(Ui.centered(Ui.caps(this, t, "Letters", 30, t.ink)));
        lettersHeadline = Ui.text(this, t, s.styled(t), 19, t.ink, Theme.regular);
        col.addView(lettersHeadline, Ui.wide(t.sdp(8)));
        TextView back = Ui.button(this, t, "‹ Back", v -> closeSheet());
        TextView read = Ui.button(this, t, "Read it to me", v -> speak(Summary.of(this).spoken()));
        if (Summary.canSpeak(this)) col.addView(Ui.pair(this, t, back, read), Ui.wide(t.sdp(14)));
        else col.addView(back, Ui.wide(t.sdp(14)));
        if (!s.first.isEmpty()) { View h = Ui.heading(this, t, Summary.FIRST); h.setTag("heading"); col.addView(h); for (Summary.Group g : s.first) col.addView(noteCard(g), Ui.wide(t.sdp(8))); }
        if (!s.quieter.isEmpty()) { View h = Ui.heading(this, t, Summary.LATER); h.setTag("heading"); col.addView(h); for (Summary.Group g : s.quieter) col.addView(noteCard(g), Ui.wide(t.sdp(8))); }
        if (s.resting > 0) col.addView(Ui.text(this, t, s.restingLine(), 16, t.sepia, Theme.italic), Ui.wide(t.sdp(18)));
        if (!s.first.isEmpty() || !s.quieter.isEmpty())
            col.addView(Ui.confirming(this, t, "Clear them all", "Yes, clear them", () -> {
                // only what this page showed: anything that arrived while it was open stays for the person to see
                for (Summary.Group g : s.first) for (Notes.Note x : g.notes) Notes.dismiss(this, x.key);
                for (Summary.Group g : s.quieter) for (Notes.Note x : g.notes) Notes.dismiss(this, x.key);
                closeSheet(); renderSummary(); }), Ui.wide(t.sdp(22)));
        sc.addView(col, Ui.wide());
        sheet.addView(sc, Ui.fill());
        sheet.setVisibility(View.VISIBLE);
        sheet.setTranslationY(getResources().getDisplayMetrics().heightPixels);
        sheet.animate().translationY(0).setDuration(Motion.ms(this, 320)).setInterpolator(SHEET_IN).start();
    }

    private TextView lettersHeadline;

    /** "Clear": just this note fades and folds away; the rest stay where they are (no reload). */
    private void putAway(View card) {
        ViewGroup col = (ViewGroup) card.getParent();
        if (col == null) return;
        card.setEnabled(false);
        int h = card.getHeight();
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(1f, 0f).setDuration(280);
        a.addUpdateListener(an -> {
            float f = (float) an.getAnimatedValue();
            card.setAlpha(f);
            ViewGroup.LayoutParams lp = card.getLayoutParams(); lp.height = Math.max(1, Math.round(h * f)); card.setLayoutParams(lp);
        });
        a.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator an) {
                int at = col.indexOfChild(card);
                col.removeView(card);
                // a section heading with no notes left under it goes too
                if (at > 0 && col.getChildAt(at - 1) != null && "heading".equals(col.getChildAt(at - 1).getTag())
                        && (at >= col.getChildCount() || !"note".equals(col.getChildAt(at).getTag()))) col.removeViewAt(at - 1);
                Summary s = Summary.of(HomeActivity.this);
                boolean any = !s.first.isEmpty() || !s.quieter.isEmpty();
                if (lettersHeadline != null) lettersHeadline.setText(any ? s.styled(t) : "All read.");
                renderSummary();
                // with nothing left the sheet says "All read." and stays until Back (it used to close by itself)
            }
        });
        a.start();
    }

    private View noteCard(Summary.Group g) {
        LinearLayout card = Ui.column(this);
        android.graphics.drawable.GradientDrawable bgd = new android.graphics.drawable.GradientDrawable(); bgd.setCornerRadius(t.sdp(16));
        bgd.setColor(t.night ? 0x332c3870 : 0x66f3ecda); bgd.setStroke(t.dp(1), 0x556e5d45); card.setBackground(bgd);
        card.setPadding(t.sdp(16), t.sdp(12), t.sdp(16), t.sdp(12));
        card.setTag("note");
        Notes.Note n = g.latest();
        card.addView(Ui.caps(this, t, n.app + "  ·  " + NuntiusPage.hhmm(n.when), 13, t.sepia));
        card.addView(Ui.body(this, t, g.cardLine(), 21), Ui.wide(t.sdp(4)));
        String d = g.cardDetail();
        if (!d.isEmpty()) card.addView(Ui.ellipsize(Ui.text(this, t, d, 18, t.sepia, Theme.regular), 4), Ui.wide(t.sdp(4)));
        TextView open = Ui.button(this, t, g.latest().key.startsWith(Notes.MISSED) ? "Call back" : "Open", v -> { Notes.open(this, n); for (Notes.Note x : g.notes) Notes.dismiss(this, x.key); closeSheet(); });
        boolean read = Daily.on(this, Daily.REPLY) && Notes.canMarkRead(n) && Daily.allowed(this, n.pkg);
        TextView done = Ui.button(this, t, read ? "Mark read" : "Clear", v -> { if (read) Notes.markRead(this, n); for (Notes.Note x : g.notes) Notes.dismiss(this, x.key); putAway(card); });
        card.addView(Ui.pair(this, t, open, done), Ui.wide(t.sdp(10)));
        if (Daily.on(this, Daily.REPLY) && Notes.canReply(this, n) && Daily.allowed(this, n.pkg)) {     // answer here, through the app's own Reply
            LinearLayout box = Ui.column(this); box.setVisibility(View.GONE);
            android.widget.EditText words = new android.widget.EditText(this);
            words.setHint("Your reply"); words.setHintTextColor(t.sepia); words.setTextColor(t.ink); words.setTypeface(Theme.regular);
            words.setTextSize(TypedValue.COMPLEX_UNIT_SP, t.sp(20));
            words.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            words.setTypeface(Theme.regular);          // (setInputType resets it)
            box.addView(words, Ui.wide());
            TextView said = Ui.text(this, t, "", 16, t.ochre, Theme.regular);
            TextView send = Ui.primary(this, t, "Send", v -> {
                if (Notes.reply(this, n, words.getText().toString())) { Notes.markRead(this, n); for (Notes.Note x : g.notes) Notes.dismiss(this, x.key); hideKeyboard(); putAway(card); }
                else said.setText(words.getText().toString().trim().isEmpty() ? "Type the reply first." : "It didn't go. Open " + n.app + " to answer there.");
            });
            box.addView(send, Ui.wide(t.sdp(8))); box.addView(said, Ui.wide(t.sdp(4)));
            TextView reply = Ui.button(this, t, "Reply to " + (n.person == null || n.person.isEmpty() ? n.app : n.person), v -> {
                v.setVisibility(View.GONE); box.setVisibility(View.VISIBLE); words.requestFocus();
                getSystemService(android.view.inputmethod.InputMethodManager.class).showSoftInput(words, 0);
            });
            Ui.ellipsize(reply, 1);
            card.addView(reply, Ui.wide(t.sdp(8)));
            card.addView(box, Ui.wide(t.sdp(8)));
        }
        return card;
    }

    /** A "More" button at the end of an app's row; it opens the app's own shortcuts underneath, one tap each. */
    private void addShortcuts(LinearLayout holder, List<android.content.pm.ShortcutInfo> list) {
        if (holder == null || holder.getChildCount() == 0) return;
        LinearLayout row = (LinearLayout) holder.getChildAt(0);
        LinearLayout more = Ui.column(this); more.setVisibility(View.GONE);
        more.setPadding(t.dp(t.large() ? 26 : 82), 0, t.dp(26), t.sdp(8));
        for (android.content.pm.ShortcutInfo s : list) {
            String l = s.getShortLabel().toString();
            TextView b = Ui.button(this, t, l, v -> Daily.start(this, s, v)); Ui.ellipsize(b, 1);
            more.addView(b, Ui.wide(t.sdp(6)));
        }
        TextView toggle = Ui.text(this, t, "More", 15, t.gold, Theme.semi);
        toggle.setGravity(Gravity.CENTER); toggle.setMinHeight(t.target(48)); toggle.setPadding(t.dp(12), 0, t.dp(4), 0);
        toggle.setContentDescription("More from this app");
        Steady.tap(toggle, t, v -> { boolean open = more.getVisibility() != View.VISIBLE; more.setVisibility(open ? View.VISIBLE : View.GONE); toggle.setText(open ? "Less" : "More"); });
        row.addView(toggle);
        holder.addView(more, Ui.wide());
    }

    // ------------------------------------------------------------------ a chapter's page
    private void openChapter(int i) {
        Apps.Chapter c = chapters.get(i);
        sheet.removeAllViews();
        Steady.Scroll sc = new Steady.Scroll(this, t);
        LinearLayout col = Ui.column(this); col.setPadding(0, t.dp(48), 0, t.dp(60));
        ImageView img = new ImageView(this);
        int pw = t.dp(t.large() ? 70 : 92);   // the plate stays modest, so the apps come first at big sizes
        LinearLayout.LayoutParams ip = Ui.lp(pw, Math.round(pw * 1.6f)); ip.gravity = Gravity.CENTER_HORIZONTAL;
        col.addView(img, ip);
        final int pi = Apps.plateIndex(c.name); final Engraving.Look look = Engraving.look(this);
        bg.execute(() -> { Bitmap b = Engraving.plate(pi, pw, t, false, look); ui.post(() -> img.setImageBitmap(b)); });
        col.addView(Ui.centered(Ui.caps(this, t, c.name, 30, t.ink)), Ui.wide(t.sdp(4)));
        col.addView(Ui.centered(Ui.text(this, t, Engraving.flowerFor(pi, look)[1] + " · " + Engraving.skyFor(pi, look).name, 16, t.sepia, Theme.italic)), Ui.wide(t.sdp(4)));
        TextView back = Ui.button(this, t, "‹ Back", v -> closeSheet());
        LinearLayout.LayoutParams bp = Ui.lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT); bp.gravity = Gravity.CENTER_HORIZONTAL; bp.topMargin = t.sdp(12);
        col.addView(back, bp);
        View rule = Ui.rule(this, t); LinearLayout.LayoutParams rp = Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, t.dp(1)); rp.setMargins(t.dp(26), t.sdp(14), t.dp(26), t.sdp(6));
        col.addView(rule, rp);
        if (c.apps.isEmpty()) { TextView e = Ui.text(this, t, "Nothing here right now.", 19, t.sepia, Theme.regular); e.setPadding(t.dp(26), t.sdp(16), t.dp(26), 0); col.addView(e); }
        java.util.Map<String, LinearLayout> rows = new java.util.HashMap<>();
        for (Apps.App a : c.apps) {
            LinearLayout holder = Ui.column(this);
            holder.addView(appRow(a), Ui.wide());
            col.addView(holder, Ui.wide());
            rows.put(a.key(), holder);
        }
        if (Daily.on(this, Daily.SHORTCUTS)) bg.execute(() -> {         // each app's own shortcuts ("Directions home", "New chat"), a tap away
            java.util.Map<String, List<android.content.pm.ShortcutInfo>> all = new java.util.HashMap<>();
            for (Apps.App a : c.apps) if (!Apps.SELF.equals(a.pkg)) { List<android.content.pm.ShortcutInfo> l = Daily.shortcuts(this, a.pkg, 4); if (!l.isEmpty()) all.put(a.key(), l); }
            ui.post(() -> { for (java.util.Map.Entry<String, List<android.content.pm.ShortcutInfo>> e : all.entrySet()) addShortcuts(rows.get(e.getKey()), e.getValue()); });
        });
        // move an app to another chapter, hide one, or keep one on Home (Settings, Home and look)
        TextView arrange = Ui.button(this, t, "Arrange this chapter", v -> startActivity(new Intent(this, AccessActivity.class)
                .putExtra("page", AccessActivity.LOOK).putExtra("chapter", c.name)));
        LinearLayout.LayoutParams ap = Ui.wide(t.sdp(22)); ap.leftMargin = ap.rightMargin = t.dp(26);
        col.addView(arrange, ap);
        sc.addView(col, Ui.wide());
        sheet.addView(sc, Ui.fill());
        sheet.setVisibility(View.VISIBLE);
        sheet.setTranslationY(getResources().getDisplayMetrics().heightPixels);
        sheet.animate().translationY(0).setDuration(Motion.ms(this, 320)).setInterpolator(SHEET_IN).start();
    }

    private void closeSheet() {
        sheet.animate().translationY(getResources().getDisplayMetrics().heightPixels).setDuration(Motion.ms(this, 240)).setInterpolator(SHEET_OUT)
                .withEndAction(() -> { sheet.setVisibility(View.GONE); sheet.removeAllViews(); }).start();
    }

    // ------------------------------------------------------------------ time, weather, strip
    /**
     * The line under the clock: the date, or (Settings, Home and look) the time in words, "Ten past four, Tuesday
     * afternoon". Never two lines: when the words won't fit they shorten to "Tuesday afternoon", then to the short date.
     */
    private String dateLine(Calendar d) {
        String shortDate = DAYS[d.get(Calendar.DAY_OF_WEEK) - 1] + " " + d.get(Calendar.DAY_OF_MONTH) + " " + MONTHS[d.get(Calendar.MONTH)];
        String plain = t.huge() || (Care.on(this) && t.large()) ? shortDate : longDate();
        if (!"words".equals(Theme.prefs(this).getString("dateLine", "date"))) return plain;
        String day = DAYS[d.get(Calendar.DAY_OF_WEEK) - 1]; int h = d.get(Calendar.HOUR_OF_DAY);
        int room = date.getWidth() - date.getPaddingLeft() - date.getPaddingRight();
        if (room <= 0) { date.post(() -> { if (date.getWidth() > 0) date.setText(dateLine(Calendar.getInstance())); }); return plain; }   // not laid out yet: the date, then the words once it has its width
        for (String s : new String[]{Clock.line(h, d.get(Calendar.MINUTE), day), Clock.dayAndPart(h, day)})
            if (date.getPaint().measureText(s) <= room) return s;
        return shortDate;
    }

    private static final String[] MONTHS = {"January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"};
    private static final String[] DAYS = {"Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday"};
    /** "Tuesday, the 24th of November" */
    static String longDate() {
        Calendar d = Calendar.getInstance();
        return DAYS[d.get(Calendar.DAY_OF_WEEK) - 1] + ", the " + ord(d.get(Calendar.DAY_OF_MONTH)) + " of " + MONTHS[d.get(Calendar.MONTH)];
    }
    static String ord(int n) { int m = n % 100; return n + ((m >= 11 && m <= 13) ? "th" : (n % 10 == 1 ? "st" : n % 10 == 2 ? "nd" : n % 10 == 3 ? "rd" : "th")); }

    private void tickNow() {
        Calendar d = Calendar.getInstance();
        int h = d.get(Calendar.HOUR) == 0 ? 12 : d.get(Calendar.HOUR);
        String hm = h + ":" + String.format(Locale.US, "%02d", d.get(Calendar.MINUTE));
        if (time != null) time.setText(hm);
        if (date != null) date.setText(dateLine(d));
        if (greeting != null) {
            String n = Theme.prefs(this).getString("name", ""); int hh = d.get(Calendar.HOUR_OF_DAY);
            greeting.setVisibility(n.isEmpty() ? View.GONE : View.VISIBLE);
            greeting.setText((hh < 5 ? "Good night, " : hh < 12 ? "Good morning, " : hh < 17 ? "Good afternoon, " : "Good evening, ") + n);
        }
        if (season != null) season.setText(Engraving.SEASON_NAMES[Engraving.season(d)].toUpperCase(Locale.ROOT));
        if (stripTime != null) stripTime.setText(hm);
        if (!themeKey.equals(key(themeNow()))) build();   // sunset, sunrise or a new day
    }

    private void updateStrip() {
        if (stripRight == null) return;
        stripRight.setText((State.locked(this) ? "🔒  " : "") + (battery < 0 ? "" : (charging ? "⚡ " : "") + battery + "%"));
    }

    private void updateWeather() {
        if (weatherLine == null) return;
        weatherLine.setText(t.large() ? Weather.line(this) : Weather.line(this).toUpperCase(Locale.ROOT));
        renderWeatherPage();
    }

    private Planner.Plan plan;
    private boolean planOpen;       // "Change the times" was tapped: the steppers stay open across redraws          // tomorrow, from the calendar (read off the main thread in onResume)

    /** Tomorrow's plan on the Weather page: the first thing in the calendar, when to leave, be up and be in bed. */
    private void planCard() {
        if (Care.on(this)) return;
        weatherPage.addView(Ui.heading(this, t, "Tomorrow"));
        if (checkSelfPermission(android.Manifest.permission.READ_CALENDAR) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            weatherPage.addView(Ui.button(this, t, "Plan tomorrow from the calendar", v -> requestPermissions(new String[]{android.Manifest.permission.READ_CALENDAR}, 41)), Ui.wide(t.sdp(6)));
            return;
        }
        weatherPage.addView(Ui.text(this, t, plan == null ? "Nothing in the calendar tomorrow." : Planner.words(plan), 18, plan == null ? t.sepia : t.ink, Theme.regular), Ui.wide(t.sdp(4)));
        android.content.SharedPreferences p = Theme.prefs(this);
        LinearLayout times = Ui.column(this);
        TextView change = Ui.button(this, t, "Change the times", v -> { planOpen = true; renderWeatherPage(); });
        if (!planOpen) { weatherPage.addView(change, Ui.wide(t.sdp(8))); return; }
        {
            String[][] rows = {{"planTravel", "The way there", "min", "5", "180", "5"}, {"planReady", "Getting ready", "min", "15", "180", "15"}};
            for (String[] r : rows) {
                int[] val = {p.getInt(r[0], r[0].equals("planTravel") ? 30 : 60)};
                TextView said = Ui.text(this, t, r[1] + ": " + val[0] + " " + r[2], 17, t.ink, Theme.regular);
                int lo = Integer.parseInt(r[3]), hi = Integer.parseInt(r[4]), step = Integer.parseInt(r[5]);
                TextView less = Steady.repeatable(Ui.button(this, t, "Less", x -> { val[0] = Math.max(lo, val[0] - step); p.edit().putInt(r[0], val[0]).apply(); said.setText(r[1] + ": " + val[0] + " " + r[2]); readPlan(); }));
                TextView more = Steady.repeatable(Ui.button(this, t, "More", x -> { val[0] = Math.min(hi, val[0] + step); p.edit().putInt(r[0], val[0]).apply(); said.setText(r[1] + ": " + val[0] + " " + r[2]); readPlan(); }));
                times.addView(said, Ui.wide(t.sdp(10))); times.addView(Ui.sideBySide(this, t, less, more), Ui.wide(t.sdp(4)));
            }
            float[] sl = {p.getFloat("planSleep", 8f)};
            TextView said = Ui.text(this, t, "Sleep: " + Summary.hours(sl[0]), 17, t.ink, Theme.regular);
            TextView less = Steady.repeatable(Ui.button(this, t, "Less", x -> { sl[0] = Math.max(5f, sl[0] - .5f); p.edit().putFloat("planSleep", sl[0]).apply(); said.setText("Sleep: " + Summary.hours(sl[0])); readPlan(); }));
            TextView more = Steady.repeatable(Ui.button(this, t, "More", x -> { sl[0] = Math.min(11f, sl[0] + .5f); p.edit().putFloat("planSleep", sl[0]).apply(); said.setText("Sleep: " + Summary.hours(sl[0])); readPlan(); }));
            times.addView(said, Ui.wide(t.sdp(10))); times.addView(Ui.sideBySide(this, t, less, more), Ui.wide(t.sdp(4)));
        }
        weatherPage.addView(times, Ui.wide());
    }

    @Override public void onRequestPermissionsResult(int req, String[] perms, int[] res) { if (req == 41) readPlan(); }

    private void readPlan() { bg.execute(() -> { Planner.Plan p = Planner.tomorrow(this); ui.post(() -> { plan = p; if (weatherPage != null) renderWeatherPage(); }); }); }

    private void renderWeatherPage() {
        weatherPage.removeAllViews();
        JSONObject j = Weather.cached(this), cur = j.optJSONObject("current");
        weatherPage.addView(Ui.centered(Ui.caps(this, t, "Weather", 30, t.ink)));
        weatherPage.addView(Ui.centered(Ui.text(this, t, Weather.place(this), 17, t.sepia, Theme.italic)), Ui.wide(t.sdp(4)));
        if (cur == null) { weatherPage.addView(Ui.centered(Ui.text(this, t, "Looking at the sky…", 19, t.sepia, Theme.regular)), Ui.wide(t.sdp(30))); return; }
        LinearLayout now = Ui.row(this); now.setGravity(Gravity.CENTER);
        now.addView(Ui.text(this, t, Math.round(cur.optDouble("temperature_2m")) + "°", 72, t.ink, Theme.regular));
        LinearLayout what = Ui.column(this); what.setPadding(t.sdp(14), 0, 0, 0);
        TextView sky = Ui.body(this, t, Weather.words(cur.optInt("weather_code")), 22);
        TextView feels = Ui.text(this, t, "feels " + Math.round(cur.optDouble("apparent_temperature")) + "° · wind " + Math.round(cur.optDouble("wind_speed_10m")) + " mph", 16, t.sepia, Theme.regular);
        what.addView(sky); what.addView(feels);
        if (t.large()) {   // big text: the temperature, then the words under it (side by side they broke as "over / cast")
            now.setOrientation(LinearLayout.VERTICAL); what.setPadding(0, 0, 0, 0); what.setGravity(Gravity.CENTER_HORIZONTAL);
            Ui.centered(sky); Ui.centered(feels);
        }
        now.addView(what);
        weatherPage.addView(now, Ui.wide(t.sdp(18)));
        planCard();

        weatherPage.addView(Ui.heading(this, t, "The next hours"));
        JSONObject hr = j.optJSONObject("hourly");
        JSONArray ht = Weather.arr(hr, "time"), htemp = Weather.arr(hr, "temperature_2m"), hp = Weather.arr(hr, "precipitation_probability");
        LinearLayout hours = Ui.row(this);
        int shown = 0;
        int maxHours = t.huge() ? 3 : t.large() ? 4 : 6;
        for (int i = 0; i < ht.length() && shown < maxHours; i += (t.huge() ? 4 : t.large() ? 3 : 2), shown++) {
            LinearLayout c = Ui.column(this); c.setGravity(Gravity.CENTER_HORIZONTAL);
            String ts = ht.optString(i); int hh = Integer.parseInt(ts.substring(11, 13));
            c.addView(Ui.centered(Ui.text(this, t, (hh % 12 == 0 ? 12 : hh % 12) + (hh < 12 ? "a" : "p"), 15, t.sepia, Theme.regular)));
            c.addView(Ui.centered(Ui.text(this, t, Math.round(htemp.optDouble(i)) + "°", 19, t.ink, Theme.semi)), Ui.wide(t.sdp(4)));
            c.addView(Ui.centered(Ui.text(this, t, hp.optInt(i) > 10 ? hp.optInt(i) + "%" : " ", 14, t.sage, Theme.regular)), Ui.wide(t.sdp(2)));
            hours.addView(c, Ui.weight());
        }
        weatherPage.addView(hours, Ui.wide());

        weatherPage.addView(Ui.heading(this, t, "The week"));
        JSONObject dl = j.optJSONObject("daily");
        JSONArray dt = Weather.arr(dl, "time"), mx = Weather.arr(dl, "temperature_2m_max"), mn = Weather.arr(dl, "temperature_2m_min"),
                code = Weather.arr(dl, "weather_code"), rain = Weather.arr(dl, "precipitation_probability_max");
        for (int i = 0; i < dt.length(); i++) {
            LinearLayout r = Ui.row(this); r.setMinimumHeight(t.sdp(44));
            if (t.large()) {   // big text: the day on its own line, then the sky and the temperatures
                String dayName;
                try { Calendar c = Calendar.getInstance(); c.setTime(new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dt.getString(i))); dayName = i == 0 ? "Today" : DAYS[c.get(Calendar.DAY_OF_WEEK) - 1]; }
                catch (Exception e) { dayName = ""; }
                weatherPage.addView(Ui.text(this, t, dayName, 20, t.ink, Theme.semi), Ui.wide(t.sdp(10)));
                weatherPage.addView(Ui.text(this, t, Math.round(mx.optDouble(i)) + "° / " + Math.round(mn.optDouble(i)) + "° · " + Weather.words(code.optInt(i))
                        + (rain.optInt(i) >= 30 ? " · rain " + rain.optInt(i) + "%" : ""), 18, t.sepia, Theme.regular), Ui.wide(t.dp(2)));
                continue;
            }
            String day;
            try { Calendar c = Calendar.getInstance(); c.setTime(new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dt.getString(i))); day = i == 0 ? "Today" : DAYS[c.get(Calendar.DAY_OF_WEEK) - 1]; }
            catch (Exception e) { day = ""; }
            TextView dn = Ui.body(this, t, day, 19); r.addView(dn, Ui.lp(t.sdp(118), ViewGroup.LayoutParams.WRAP_CONTENT));
            r.addView(Ui.text(this, t, Weather.words(code.optInt(i)), 17, t.sepia, Theme.regular), Ui.weight());
            r.addView(Ui.text(this, t, Math.round(mx.optDouble(i)) + "° / " + Math.round(mn.optDouble(i)) + "°", 19, t.ink, Theme.regular));
            weatherPage.addView(r, Ui.wide());
            if (rain.optInt(i) >= 30) weatherPage.addView(Ui.text(this, t, "   rain " + rain.optInt(i) + "%", 15, t.sage, Theme.regular));
        }
    }

    private void hideKeyboard() {
        InputMethodManager im = getSystemService(InputMethodManager.class);
        if (seek == null) return;
        if (im != null) im.hideSoftInputFromWindow(seek.getWindowToken(), 0);
        seek.clearFocus();
    }

    // ------------------------------------------------------------------ the pages, side by side
    /** Pages you can swipe between (or reach with the tabs at the bottom). A small, deliberate swipe is needed. */
    final class Deck extends FrameLayout {
        final List<View> pages = new ArrayList<>(); int page = 0;
        private float x0, y0, offset; private boolean dragging; private VelocityTracker vt;
        private ValueAnimator settling;
        /** One wide sheet: the paper, with Nuntius, Home and Weather laid on it side by side. Swiping moves only this. */
        private final FrameLayout board;
        private final int pageW, margin;

        Deck(Context c, ImageView paper, int screenW, int sheetW) {
            super(c);
            pageW = screenW; margin = Math.round(screenW * PAPER_MARGIN);
            board = new FrameLayout(c);
            board.addView(paper, new FrameLayout.LayoutParams(sheetW, ViewGroup.LayoutParams.MATCH_PARENT));
            addView(board, new FrameLayout.LayoutParams(sheetW, ViewGroup.LayoutParams.MATCH_PARENT));
            setClipChildren(true);
        }

        void addPage(View v) {
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(pageW, ViewGroup.LayoutParams.MATCH_PARENT);
            lp.leftMargin = margin + pages.size() * pageW;            // its place on the sheet
            pages.add(v); board.addView(v, lp); layoutPages();
        }

        /** Where the deck is, in pages (1.0 = Home exactly, 1.4 = most of the way to Weather): the tab mark follows this. */
        float position() { int w = Math.max(1, getWidth()); return page - offset / w; }

        private void layoutPages() {
            // the whole sheet moves as one (a single transform: nothing is redrawn, shown or hidden while it moves)
            float x = -margin - page * pageW + offset;
            float min = pageW - board.getLayoutParams().width;
            board.setTranslationX(Math.max(min, Math.min(0, x)));
            if (deck == this) tabsFollow(position());   // an old sheet (before a rebuild) never colours the new tabs
        }

        private void layers(boolean on) { /* moving one view's transform needs no extra layers */ }

        void go(int p, boolean anim) { go(p, anim, 0); }

        /** Settle on page p, carrying the finger's speed (px/s) so the glide continues the swipe instead of jumping. */
        void go(int p, boolean anim, float velocity) {
            if (settling != null) { settling.cancel(); settling = null; }
            int w = getWidth(); int was = page; page = Math.max(0, Math.min(pages.size() - 1, p));
            // keep the sheet exactly where the finger left it: the same place, measured from the new page
            float start = offset + (page - was) * w; offset = start;
            if (deck == this) tabColours(page);
            if (velocity == 0 && Motion.calm(getContext())) anim = false;      // calmer motion: a tapped page appears in place (a swipe still glides on)
            if (!anim || w == 0) { offset = 0; layoutPages(); layers(false); settled(); return; }
            final float distance = Math.abs(start), dir = start > 0 ? -1 : 1;   // the sheet travels toward rest (offset 0)
            // the finger's speed along the way it's going (px/ms; a flick the other way carries nothing), then the glide (Motion)
            final Motion.Glide glide = Motion.plan(distance, velocity * dir / 1000f, w);
            final float from = start;
            settling = ValueAnimator.ofFloat(0f, 1f);
            settling.setDuration(glide.ms);
            settling.setInterpolator(new android.view.animation.LinearInterpolator());
            settling.addUpdateListener(an -> { offset = from + dir * Motion.travelled(glide, distance, (float) an.getAnimatedValue(), calm); layoutPages(); });
            settling.addListener(new android.animation.AnimatorListenerAdapter() {
                boolean cancelled;
                @Override public void onAnimationCancel(android.animation.Animator a) { cancelled = true; }
                @Override public void onAnimationEnd(android.animation.Animator a) { if (cancelled) return; settling = null; offset = 0; layoutPages(); layers(false); settled(); }
            });
            settling.start();
            settling.setCurrentPlayTime(Math.min(glide.ms, 11));   // no held frame at the release: the glide carries straight on from the finger
        }

        private final android.view.animation.PathInterpolator calm = new android.view.animation.PathInterpolator(.33f, 0f, .2f, 1f);

        /** Work that waits until a page has settled, so it never stutters the glide. */
        private void settled() { if (deck == this) showTab(page); }

        @Override public boolean onInterceptTouchEvent(MotionEvent e) {
            // the page follows almost at once (a sticky start felt like nothing was happening); a trembling finger
            // still can't change pages: that takes a third of the screen or a deliberate flick
            float slop = t.steady ? t.dp(14) : t.dp(10);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    x0 = e.getX(); y0 = e.getY(); dragging = false;
                    if (vt != null) vt.recycle(); vt = VelocityTracker.obtain(); vt.addMovement(e);
                    if (settling != null) {                       // caught mid-glide: hold it where it is and follow the finger from there
                        settling.cancel(); settling = null; dragging = true; x0 = e.getX() - offset; layers(true); return true;
                    }
                    return false;
                case MotionEvent.ACTION_MOVE:
                    if (vt != null) vt.addMovement(e);
                    float dx = e.getX() - x0, dy = e.getY() - y0;
                    if (sheet.getVisibility() != VISIBLE && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.3f) {
                        dragging = true; x0 = e.getX() - offset; layers(true); return true;
                    }
                    return false;
                default: return false;
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (!dragging) return super.onTouchEvent(e);
            if (vt != null) vt.addMovement(e);
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN: x0 = e.getX() - offset; return true;
                case MotionEvent.ACTION_MOVE: {
                    float raw = e.getX() - x0;
                    // past the first or last page the deck resists, more the further it's pulled
                    boolean edge = (page == 0 && raw > 0) || (page == pages.size() - 1 && raw < 0);
                    float w = getWidth();
                    if (edge) offset = Math.signum(raw) * w * .18f * (1f - (float) Math.exp(-Math.abs(raw) / (w * .5f)));
                    else {
                        // one page at most: past 80% of the way the page slows under the finger and stops exactly on the
                        // next page, so the page after it never shows (a long swipe used to carry on past and spring back)
                        float a = Math.abs(raw), soft = w * .8f;
                        offset = Math.signum(raw) * (a <= soft ? a : soft + (w - soft) * (1f - (float) Math.exp(-(a - soft) / (w - soft))));
                    }
                    layoutPages(); return true;
                }
                case MotionEvent.ACTION_UP: case MotionEvent.ACTION_CANCEL: {
                    float v = 0;
                    if (vt != null) { vt.computeCurrentVelocity(1000); v = vt.getXVelocity(); }
                    int target = page;
                    // a short deliberate flick changes page; a tremble doesn't (too little, too back-and-forth)
                    float fling = t.dp(300), moved = t.dp(24);
                    if (v < -fling && offset < -moved) target = page + 1;
                    else if (v > fling && offset > moved) target = page - 1;
                    else if (offset < -getWidth() / 4f) target = page + 1;
                    else if (offset > getWidth() / 4f) target = page - 1;
                    dragging = false;
                    go(target, true, target == page ? 0 : v);
                    return true;
                }
            }
            return true;
        }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { super.onSizeChanged(w, h, ow, oh); layoutPages(); keepEdges(w, h); }

        /**
         * Android's "back" swipe from the screen edges would catch a page swipe that starts at the edge (and back means
         * nothing on Home). Android lets an app take back at most 200 dp of each edge, so Herbarium takes the middle
         * band, where a thumb starts a sideways swipe; the top and bottom of each edge still work as back.
         */
        private void keepEdges(int w, int h) {
            int band = Math.round(200 * getResources().getDisplayMetrics().density), edge = t.dp(40), mid = h / 2;
            List<android.graphics.Rect> r = new ArrayList<>();
            r.add(new android.graphics.Rect(0, mid - band / 2, edge, mid + band / 2));
            r.add(new android.graphics.Rect(w - edge, mid - band / 2, w, mid + band / 2));
            setSystemGestureExclusionRects(r);
        }
    }
}
