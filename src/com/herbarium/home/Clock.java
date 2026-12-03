package com.herbarium.home;

/**
 * The time said in words, for the line under Home's clock when "The time in words" is chosen: "Ten past four,
 * Tuesday afternoon". The digits above it stay. Pure (checked in tests/Checks.java).
 */
final class Clock {
    private Clock() {}

    private static final String[] NUM = {"twelve", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty"};

    private static String minutes(int m) {
        if (m == 1) return "one minute";
        if (m == 15) return "quarter";
        if (m <= 20) return NUM[m] + (m % 5 == 0 ? "" : " minutes");
        if (m == 25) return "twenty-five";
        return "twenty-" + NUM[m - 20] + " minutes";
    }

    /** "ten past four", "half past four", "quarter to five", "four o'clock", "midday", "midnight". h is 0 to 23. */
    static String words(int h, int m) {
        int next = (h + 1) % 24;
        if (m == 0) return h == 0 ? "midnight" : h == 12 ? "midday" : NUM[h % 12] + " o'clock";
        if (m == 30) return "half past " + hour(h);
        if (m < 30) return minutes(m) + " past " + hour(h);
        return minutes(60 - m) + " to " + hour(next);
    }

    private static String hour(int h) { return h == 0 ? "midnight" : h == 12 ? "midday" : NUM[h % 12]; }

    /** "morning", "afternoon", "evening" or "night". */
    static String partOfDay(int h) { return h < 5 ? "night" : h < 12 ? "morning" : h < 17 ? "afternoon" : h < 21 ? "evening" : "night"; }

    /** "Ten past four, Tuesday afternoon". */
    static String line(int h, int m, String day) {
        String w = words(h, m);
        return Character.toUpperCase(w.charAt(0)) + w.substring(1) + ", " + day + " " + partOfDay(h);
    }

    /** "Tuesday afternoon": what's left when the whole line won't fit. */
    static String dayAndPart(int h, String day) { return day + " " + partOfDay(h); }
}
