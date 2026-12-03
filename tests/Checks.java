package com.herbarium.home;

/**
 * Plain checks of the rules that matter most, run on the computer by build.sh (no phone needed).
 * A failure stops the build. Add a line whenever a rule changes.
 */
public class Checks {
    private static int failed, passed;

    private static void check(String what, boolean ok) {
        if (ok) passed++; else { failed++; System.err.println("FAILED: " + what); }
    }
    private static void same(String what, Object got, Object want) {
        check(what + " (got " + got + ", want " + want + ")", want == null ? got == null : want.equals(got));
    }

    private static String hop(String from, String loc, int hops) {
        try { return Updater.nextHop(from, loc, hops); } catch (Exception e) { return "refused: " + e.getMessage(); }
    }

    public static void main(String[] a) {
        // ---- who may ring
        check("screening off: anyone rings", Calls.decide(false, false, false, false, "2255550100", false));
        check("a contact rings", Calls.decide(true, false, true, true, "2255550100", false));
        check("a stranger is turned away", !Calls.decide(true, false, false, true, "2255550100", false));
        check("a stranger's second try within 3 min rings", Calls.decide(true, false, false, true, "2255550100", true));
        check("...but not with the second-try rule off", !Calls.decide(true, false, false, false, "2255550100", true));
        check("a hidden number rings on a second try", Calls.decide(true, false, false, true, "", true));
        check("a hidden number's first try doesn't ring", !Calls.decide(true, false, false, true, "", false));
        check("after an emergency call, a stranger rings", Calls.decide(true, true, false, false, "5550000", false));
        check("after an emergency call, a hidden number rings", Calls.decide(true, true, false, false, "", false));

        // ---- matching numbers
        same("norm strips +1 and punctuation", Calls.norm("+1 (225) 555-0100"), "2255550100");
        same("norm keeps short numbers", Calls.norm("911"), "911");
        same("norm of nothing", Calls.norm(null), "");
        { java.util.Calendar k = java.util.Calendar.getInstance(); k.set(2026, java.util.Calendar.NOVEMBER, 26, 15, 0, 0);   // a Thursday afternoon
          java.util.Calendar n = java.util.Calendar.getInstance(); n.setTimeInMillis(Report.next(k.getTimeInMillis()));
          check("the report goes the next Friday at 6 pm", n.get(java.util.Calendar.DAY_OF_WEEK) == java.util.Calendar.FRIDAY && n.get(java.util.Calendar.HOUR_OF_DAY) == 18 && n.get(java.util.Calendar.DAY_OF_MONTH) == 27);
          k.set(2026, java.util.Calendar.NOVEMBER, 27, 18, 0, 1); n.setTimeInMillis(Report.next(k.getTimeInMillis()));
          check("...and just after one, the Friday after", n.get(java.util.Calendar.DAY_OF_MONTH) == 4 && n.get(java.util.Calendar.MONTH) == java.util.Calendar.DECEMBER); }
        same("a new contact", NewContact.text(java.util.Arrays.asList(new String[][]{{"Sam", "(225) 555-0100"}})), "Herbarium Alert: new contact saved on his phone: Sam, (225) 555-0100. Check it isn't a scam.");
        same("two new contacts", NewContact.text(java.util.Arrays.asList(new String[][]{{"Sam", "(225) 555-0100"}, {"", "2255550111"}})), "Herbarium Alert: new contacts saved on his phone: Sam, (225) 555-0100; 2255550111. Check they aren't a scam.");
        same("the evening report", Report.text(1, 2), "Herbarium Report: 1 blocked spam call, 2 spam messages; ur welcome <3");
        same("the evening report, more", Report.text(3, 5), "Herbarium Report: 3 blocked spam calls, 5 spam messages; ur welcome <3");
        check("the same person, written two ways", Calls.norm("225.555.0100").equals(Calls.norm("+12255550100")));

        // ---- undo after Done / Not now: exactly what was there comes back
        { java.util.Map<String, Long> m = new java.util.HashMap<>(); m.put("2255550100", 5L); m.put("8", 4L);
          Undo.restore(m, "2255550100", null);
          check("undo takes out a key that wasn't there before", !m.containsKey("2255550100"));
          same("undo leaves other cards alone", m.get("8"), 4L);
          Undo.restore(m, "8", 3L);
          same("undo puts back the older value", m.get("8"), 3L); }

        // ---- saying who is calling: a name, or a short phrase, never digits read out
        same("a known caller", Announce.phrase("Sam Jones", true, false), "Sam Jones is calling.");
        same("a number with no name", Announce.phrase("(225) 555-0100", false, false), "Someone is calling.");
        same("a hidden number", Announce.phrase(null, false, true), "A hidden number is calling.");

        // ---- people and the check-in
        same("a person needs a name", People.check(" ", "2255550100"), "Type a name.");
        same("...and a number", People.check("Sam", "12"), "Type the phone number.");
        same("a fine person", People.check("Sam", "(225) 555-0100"), "");
        same("check-in, well", CheckIn.text("Ann", "well"), "Herbarium check-in: Ann says they're well today.");
        same("check-in, call me", CheckIn.text("Ann", "call"), "Herbarium check-in: Ann asks you to call.");
        same("check-in, no answer", CheckIn.text("", "none"), "Herbarium check-in: no answer today.");
        same("check-in with no name set", CheckIn.text(null, "well"), "Herbarium check-in: They say they're well today.");

        same("the helper hears of an emergency call", InCall.emergencyText("Ann", "911"), "Herbarium: Ann just called 911 (emergency).");

        // ---- Acta Diurna: feeds and article text
        { java.util.List<Acta.Paper> ps = Acta.papers("# papers\nWorld | https://example.org/rss\nbroken line\nAtom | https://example.org/atom\n");
          same("two papers read", ps.size(), 2); same("paper name", ps.get(0).name, "World");
          String rss = "<rss><channel><title>Paper</title><item><title><![CDATA[Rain &amp; wind]]></title><link>https://example.org/a</link><description>&lt;p&gt;Wet.&lt;/p&gt;</description></item>"
                  + "<item><title>No link</title></item></channel></rss>";
          java.util.List<Acta.Story> st = Acta.stories(rss, 10);
          same("rss stories", st.size(), 1); same("rss title", st.get(0).title, "Rain & wind"); same("rss summary", st.get(0).summary, "Wet.");
          String atom = "<feed><entry><title>Atom story</title><link rel=\"alternate\" href=\"https://example.org/b\"/><summary>Short.</summary></entry></feed>";
          same("atom link", Acta.stories(atom, 10).get(0).link, "https://example.org/b");
          String page = "<html><nav><p>Home News Sport Weather and many other menu words here</p></nav><article><p>The first real sentence of the story is long enough to count here.</p>"
                  + "<p>Caption</p><p class=\"x\">A second sentence, also long enough to be read as part of the article text.</p></article></html>";
          same("article paragraphs", Acta.paragraphs(page).size(), 2); }

        { long nine = 9 * 3_600_000L;
          Planner.Plan pl = Planner.plan("Lab", "Main Hall", nine, 30, 60, 8f);
          same("leave before the drive", pl.leave, nine - 30 * 60_000L);
          same("up before getting ready", pl.up, nine - 90 * 60_000L);
          same("eight hours of sleep", pl.bed, nine - 90 * 60_000L - 8 * 3_600_000L);
          same("no place, no leaving time", Planner.plan("Call", "", nine, 30, 60, 8f).leave, 0L); }

        { byte[] d = new byte[32]; d[0] = (byte) 0xab; d[31] = 1;
          String hex = "ab" + "00".repeat(30) + "01";
          check("the paired computer's certificate matches", Link.matches(hex, d));
          check("another certificate doesn't", !Link.matches("cd" + hex.substring(2), d));
          check("no pin, no trust", !Link.matches("", d)); }

        // ---- words people read
        same("numbers in words", Summary.number(7), "seven");
        same("teens", Summary.number(11), "eleven");
        same("tens", Summary.number(40), "forty");
        same("compound", Summary.number(23), "twenty-three");
        same("too many", Summary.number(140), "many");
        same("one reminder", Summary.count(1, "reminder"), "a reminder");
        same("an alert", Summary.count(1, "alert"), "an alert");
        same("several", Summary.count(3, "message"), "three messages");

        // ---- notice cards: the heading names the app, so the line must not repeat it
        Notes.Note cal = new Notes.Note(); cal.app = "Calendar"; cal.pkg = "cal"; cal.title = "Leave the House"; cal.text = "From yesterday";
        cal.category = ""; cal.person = "";
        Summary.Group one = new Summary.Group("Calendar", false); one.notes.add(cal);
        same("card line is the notice's title", one.cardLine(), "Leave the House");
        same("card detail is its text", one.cardDetail(), "From yesterday");
        Notes.Note bare = new Notes.Note(); bare.app = "Clock"; bare.pkg = "clk"; bare.title = "Clock"; bare.text = "Alarm at 7:00";
        bare.category = ""; bare.person = "";
        Summary.Group two = new Summary.Group("Clock", false); two.notes.add(bare);
        same("title that is just the app's name gives way to the text", two.cardLine(), "Alarm at 7:00");
        same("...and the text isn't shown twice", two.cardDetail(), "");
        two.notes.add(bare);
        same("several notices from one app", two.cardLine(), "Two notices");
        // ---- the headline names every source, one line per kind
        java.util.List<Notes.Note> pile = new java.util.ArrayList<>();
        pile.add(note("k1", "dialer", "Phone", "Mom", "Missed call", "", false, true, true, android.app.Notification.CATEGORY_MISSED_CALL));
        pile.add(note("k2", "sms", "Messages", "Anna", "Coming at six?", "Anna", true, false, true, ""));
        pile.add(note("k3", "sms", "Messages", "Anna", "Bring bread", "Anna", true, false, true, ""));
        pile.add(note("k4", "cal", "Calendar", "Dentist at 3", "Dr Lee", "", false, false, true, android.app.Notification.CATEGORY_REMINDER));
        pile.add(note("k5", "gm", "Gmail", "Delta", "Your trip", "", false, false, false, ""));
        pile.add(note("k6", "gm", "Gmail", "CVS", "Ready", "", false, false, false, ""));
        pile.add(note("k7", "sms", "Messages", "22395", "Code 4821", "22395", true, false, true, ""));
        pile.add(note("k8", "rd", "Reddit", "r/all", "Hot", "", false, false, false, ""));
        Summary sum = Summary.build(pile, new java.util.HashSet<>(java.util.Arrays.asList("rd")), w -> false);
        same("headline", sum.headline, "Missed call: Mom\nMessages: Anna (2)\nReminder: Dentist at 3\nCan wait: Gmail (2), Unknown numbers");
        check("blocked apps only counted", sum.resting == 1);
        same("nothing", Summary.build(new java.util.ArrayList<>(), new java.util.HashSet<>(), w -> false).headline, "Nothing new.");
        check("spoken has no separators", !sum.spoken().contains("·") && sum.spoken().startsWith("Mom called."));
        java.util.List<Notes.Note> many = new java.util.ArrayList<>();
        for (String w : new String[]{"Ann", "Ben", "Cy", "Di", "Ed"}) many.add(note("m" + w, "sms", "Messages", w, "hi", w, true, false, true, ""));
        same("long lists are capped", Summary.build(many, new java.util.HashSet<>(), w -> true).headline, "Messages: Ann, Ben, Cy +2");

        same("first name for the call-back button", Missed.first("Ruth Ellis"), "Ruth");
        same("a number stays whole", Missed.first("(225) 555-0100"), "(225) 555-0100");

        // ---- voice typing
        same("I gets its capital", Keys.tidy("i think i'm late"), "I think I'm late");
        same("words with i inside are left alone", Keys.tidy("it is raining in iowa"), "it is raining in iowa");

        // ---- sorting texts
        check("a contact is people, whatever they say", Sorter.sort(true, false, "2255550100", "your code is 123456") == Sorter.PEOPLE);
        check("someone written to is people", Sorter.sort(false, true, "2255550100", "on my way") == Sorter.PEOPLE);
        check("a bank's short code you replied to is not people", Sorter.sort(false, true, "227898", "Hi, it's Capital One. Did you just try to make this purchase?") != Sorter.PEOPLE);
        check("a sign-in code", Sorter.sort(false, false, "22395", "Your Chase verification code is 482913. Don't share it.") == Sorter.CODES);
        check("a code, number first", Sorter.sort(false, false, "87892", "482913 is your Google verification code") == Sorter.CODES);
        check("an offer with STOP", Sorter.sort(false, false, "30458", "FLASH SALE! 40% off everything today. Reply STOP to opt out") == Sorter.OFFERS);
        check("a pharmacy update", Sorter.sort(false, false, "28767", "CVS Pharmacy: your prescription is ready for pickup.") == Sorter.UPDATES);
        check("a named sender", Sorter.sort(false, false, "AMAZON", "Delivered: your package was left at the front door.") == Sorter.UPDATES);
        check("a stranger's plain text", Sorter.sort(false, false, "5045550123", "hey is this still your number?") == Sorter.UNKNOWN);
        check("a stranger with a delivery link is an update", Sorter.sort(false, false, "5045550123", "USPS: your package is held, update at usps-track.co/x1") == Sorter.UPDATES);
        check("short code", Sorter.business("28767") && !Sorter.business("2255550100") && Sorter.business("CVS"));
        same("links come out (Caretaken)", Sorter.withoutLinks("Pay now at https://bit.ly/3xYz or you lose it"), "Pay now at (a link: ask a helper) or you lose it");
        same("bare domains too", Sorter.withoutLinks("visit amazon-refund.com/claim today"), "visit (a link: ask a helper) today");
        check("ordinary words are not links", !Sorter.hasLink("I'll be there at 5. See you soon."));
        check("a decimal is not a link", !Sorter.hasLink("It was 3.50 for the bread"));
        same("the code itself", Sorter.code("Your code is 482913."), "482913");
        same("codes are spaced for reading", MessagesActivity.spaced("482913"), "482 913");

        // ---- Home's glide: never past the page, never backwards, always lands on it
        boolean ok = true;
        for (float d : new float[]{60, 360, 720}) for (int k = 0; k <= 100; k++) {
            float v = k * 0.08f;                                     // 0 to 8 px/ms: a still release up to a very hard flick
            Motion.Glide g = Motion.plan(d, v, 720);
            float last = 0;
            for (int i = 0; i <= 200; i++) {
                float x = Motion.travelled(g, d, i / 200f, null);
                if (x > d + 0.01f || x < last - 0.01f) ok = false;   // past the page, or moving backwards
                last = x;
            }
            if (Math.abs(Motion.travelled(g, d, 1f, null) - d) > 0.01f) ok = false;   // must land exactly on the page
            if (g.ms < 320 || g.ms > 650) ok = false;
        }
        check("the glide never passes the page, never goes back, always lands", ok);
        check("a flick leaves at the finger's speed (when it can stop in time)", Math.abs(Motion.plan(720, 2f, 720).speed - 2f) < 0.01f);
        check("a slow release uses the calm ease", Motion.plan(720, 0.1f, 720).speed == 0);

        // ---- the problem record: trims at the cap, never throws, keeps numbers out
        try {
            java.io.File dir = java.nio.file.Files.createTempDirectory("problems").toFile(), f = new java.io.File(dir, "p.txt");
            String l = Problems.line(0, "9.9", "Test.where", new RuntimeException("text from Sam: see you at 5, call +1 (225) 555-0100"));
            check("a problem line keeps what failed out (numbers, names, words)", !l.contains("555") && !l.contains("Sam") && l.contains("Test.where") && l.contains("RuntimeException"));
            for (int i = 0; i < 4000; i++) Problems.append(f, l, 20_000);
            check("the record stays under its cap", f.length() <= 20_000 + l.length());
            check("...and starts on a whole line", new String(java.nio.file.Files.readAllBytes(f.toPath())).startsWith("1970") || new String(java.nio.file.Files.readAllBytes(f.toPath())).matches("(?s)^\\d{4}-.*"));
            Problems.append(null, l, 100); Problems.append(new java.io.File("/proc/no/such/dir/p.txt"), l, 100);
            check("a null or unwritable place doesn't throw", true);
            Problems.note("Test", null); Problems.note(null, new Exception());
            check("noting before init or with nothing doesn't throw", true);
            check("a line with no exception", Problems.line(0, "1", "W", null).endsWith("(nothing thrown)\n"));
        } catch (Throwable e) { check("the problem record threw " + e, false); }
        // ---- the updater only follows https
        String gh = "https://github.com/stebenval0/herbarium-android/releases/latest/download/Herbarium.apk";
        same("an https redirect is followed", hop(gh, "https://objects.githubusercontent.com/x.apk", 0), "https://objects.githubusercontent.com/x.apk");
        same("a relative redirect stays on https", hop(gh, "/stebenval0/x.apk", 0), "https://github.com/stebenval0/x.apk");
        check("a redirect to http is refused", hop(gh, "http://example.com/x.apk", 0).startsWith("refused"));
        check("a redirect with no Location is refused", hop(gh, null, 0).startsWith("refused"));
        check("an empty Location is refused", hop(gh, "", 0).startsWith("refused"));
        check("the fifth redirect is still followed", !hop(gh, "https://a.example/x", 4).startsWith("refused"));
        check("a sixth redirect is refused", hop(gh, "https://a.example/x", 5).startsWith("refused"));
        // ---- the page after a call
        same("a short call", CallActivity.talked(12_000), "Talked for 12 seconds");
        same("a minute", CallActivity.talked(75_000), "Talked for 1 minute");
        same("minutes, rounded", CallActivity.talked(4 * 60_000 + 40_000), "Talked for 5 minutes");
        same("hardly at all", CallActivity.talked(500), "Talked for a moment");
        // ---- arranging Home: the layout, saving it whole, hiding, the apps on Home
        {
            java.util.List<String> keys = java.util.Arrays.asList("bank", "maps", "kindle", "fdroid", "camera", "game");
            java.util.Map<String, String> fb = new java.util.HashMap<>();
            fb.put("bank", "Money"); fb.put("maps", "Travel"); fb.put("kindle", "Reading & TV"); fb.put("camera", "Camera"); fb.put("game", "Other");
            java.util.Set<String> builtin = new java.util.HashSet<>(java.util.Collections.singletonList("fdroid"));
            java.util.Set<String> none = new java.util.HashSet<>();
            java.util.Map<String, java.util.List<String>> first = Apps.layout(keys, new java.util.HashMap<>(), none, builtin, fb);
            same("chapters come in the usual order", String.join(",", first.keySet()), "Money,Travel,Reading & TV,Camera,Other");
            check("a built-in hidden app stays off unless placed", !first.toString().contains("fdroid"));
            check("no empty chapters", !first.containsValue(new java.util.ArrayList<String>()));
            java.util.Map<String, String> saved = new java.util.HashMap<>(); saved.put("bank", "Banking"); saved.put("gone", "Travel");
            java.util.Map<String, java.util.List<String>> old = Apps.layout(keys, saved, none, builtin, fb);
            check("an old chapter name lands on the plain one", old.get("Money") != null && old.get("Money").contains("bank") && !old.containsKey("Banking"));
            java.util.Map<String, String> snap = Apps.snapshot(first, saved);
            same("saving it whole changes nothing", Apps.layout(keys, snap, none, builtin, fb).toString(), first.toString());
            check("saving keeps apps that aren't on the phone now", "Travel".equals(snap.get("gone")));
            snap.put("game", "Money");
            java.util.Map<String, java.util.List<String>> moved = Apps.layout(keys, snap, none, builtin, fb);
            check("a moved app is in its new chapter", moved.get("Money").contains("game") && !moved.containsKey("Other"));
            same("and nothing else moves", moved.get("Travel").toString(), first.get("Travel").toString());
            snap.put("fdroid", "Other");
            check("a placed built-in hidden app shows", Apps.layout(keys, snap, none, builtin, fb).get("Other").contains("fdroid"));
            java.util.Set<String> hid = new java.util.HashSet<>(java.util.Collections.singletonList("camera"));
            // hidden, then another app moved (the layout saved whole, hidden apps included), then shown again: back in its own chapter
            java.util.Map<String, String> mine = new java.util.HashMap<>(); mine.put("camera", "House");
            java.util.Map<String, java.util.List<String>> withHidden = Apps.layout(keys, mine, none, builtin, fb);
            java.util.Map<String, String> after = Apps.snapshot(withHidden, new java.util.HashMap<>()); after.put("game", "Money");
            check("a hidden app keeps its chapter through a move", Apps.layout(keys, after, none, builtin, fb).get("House").contains("camera"));
            check("a hidden app leaves its chapter", !Apps.layout(keys, snap, hid, builtin, fb).containsKey("Camera"));
            java.util.List<String> favs = new java.util.ArrayList<>();
            for (String k : new String[]{"a", "b", "c", "d", "e"}) favs = Apps.toggle(favs, k, 4);
            same("at most four on Home", String.join(",", favs), "a,b,c,d");
            same("taking one off keeps the order", String.join(",", Apps.toggle(favs, "b", 4)), "a,c,d");
            check("each chapter keeps its plate wherever it sits", Apps.plateIndex("Money") == 2 && Apps.plateIndex("Other") == 10);
            check("another name has a steady plate", Apps.plateIndex("School") == Apps.plateIndex("School") && Apps.plateIndex("School") >= 11);
            same("Herbarium's own screens are told apart", Apps.key(Apps.SELF, "x.Acta") + " " + Apps.key("org.x", "x.Main"), Apps.SELF + "/x.Acta org.x");
        }
        // ---- the apps used most: a score that grows with each opening and halves each week unused
        {
            check("one more opening, same day", Math.abs(Daily.bump(2, 100, 100) - 3) < 1e-9);
            check("a week unused halves it", Math.abs(Daily.decayed(4, 100, 107) - 2) < 1e-9);
            java.util.Map<String, double[]> m = new java.util.HashMap<>();
            m.put("maps", new double[]{6, 100}); m.put("music", new double[]{9, 100}); m.put("once", new double[]{1, 100}); m.put("old", new double[]{8, 60});
            same("the most used first, rarely used and long unused left out", String.join(",", Daily.top(m, 100, new java.util.HashSet<>(), 5)), "music,maps");
            same("what's already on Home is skipped", String.join(",", Daily.top(m, 100, java.util.Collections.singleton("music"), 5)), "maps");
            java.util.Map<String, double[]> back = Daily.parse(Daily.write(m, 100));
            check("saved and read back", back.containsKey("maps") && Math.abs(back.get("maps")[0] - 6) < 1e-6 && (long) back.get("maps")[1] == 100);
            check("long unused is forgotten when saved", !back.containsKey("old") || Daily.decayed(back.get("old")[0], (long) back.get("old")[1], 100) >= .05);
            check("a damaged line is dropped", Daily.parse("x=abc@1\n=2@3\ny=1.5@9").size() == 1);
            check("Herbarium's own screens count by screen", Daily.parse(Daily.write(java.util.Collections.singletonMap(Apps.SELF + "/a.B", new double[]{2, 5}), 5)).containsKey(Apps.SELF + "/a.B"));
            same("a kept shortcut's app", Daily.pkgOf("s:com.google.android.apps.maps/home"), "com.google.android.apps.maps");
            same("an app's own key is its package", Daily.pkgOf("org.wikipedia"), "org.wikipedia");
            check("directions are a live line", Daily.liveWorthy("x.y", "navigation") && Daily.liveWorthy("me.lyft.android", ""));
            check("a music app's ongoing notice isn't", !Daily.liveWorthy("com.google.android.apps.youtube.music", "transport"));
        }
        // ---- the encyclopedia's articles as headings and paragraphs
        {
            String ex = "Magnolia is a genus.\nIt is old.\n\n== Description ==\nLarge flowers.\n== Taxonomy ==\n=== History ===\n==== Early ====\nPlumier named it.\n=== Empty ===\n== Uses ==\nGardens.\n== See also ==\nList of magnolias\n== References ==\n1. A book";
            same("headings and paragraphs, empty sections and the lists at the end left out", Wiki.parts(ex).toString(),
                    "[Magnolia is a genus., It is old., #2 Description, Large flowers., #2 Taxonomy, #3 History, #4 Early, Plumier named it., #2 Uses, Gardens.]");
            check("nothing in, nothing out", Wiki.parts(null).isEmpty() && Wiki.parts("== Notes ==\nx").isEmpty());
            check("a search is https and encoded", Wiki.searchUrl("Baton Rouge & co").startsWith("https://en.wikipedia.org/") && Wiki.searchUrl("Baton Rouge & co").endsWith("q=Baton+Rouge+%26+co"));
        }
        // ---- the time in words
        same("on the hour", Clock.words(16, 0), "four o'clock");
        same("noon", Clock.words(12, 0), "midday");
        same("midnight", Clock.words(0, 0), "midnight");
        same("past", Clock.words(16, 10), "ten past four");
        same("quarter past", Clock.words(9, 15), "quarter past nine");
        same("half past", Clock.words(16, 30), "half past four");
        same("to the next hour", Clock.words(16, 45), "quarter to five");
        same("odd minutes", Clock.words(16, 7), "seven minutes past four");
        same("one minute", Clock.words(16, 59), "one minute to five");
        same("twenty-odd", Clock.words(16, 23), "twenty-three minutes past four");
        same("twenty-five to", Clock.words(23, 35), "twenty-five to midnight");
        same("past noon", Clock.words(12, 20), "twenty past midday");
        same("the whole line", Clock.line(16, 10, "Tuesday"), "Ten past four, Tuesday afternoon");
        same("late at night", Clock.dayAndPart(2, "Wednesday"), "Wednesday night");
        same("evening", Clock.partOfDay(19), "evening");

        System.out.println("checks: " + passed + " passed" + (failed > 0 ? ", " + failed + " FAILED" : ""));
        if (failed > 0) System.exit(1);
    }
    static Notes.Note note(String key, String pkg, String app, String title, String text, String person, boolean msg, boolean call, boolean imp, String cat) {
        Notes.Note n = new Notes.Note(); n.key = key; n.pkg = pkg; n.app = app; n.title = title; n.text = text; n.person = person;
        n.message = msg; n.call = call; n.important = imp; n.category = cat; return n;
    }
}
