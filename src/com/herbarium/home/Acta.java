package com.herbarium.home;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Acta Diurna, the day's papers: reading RSS and Atom feeds, and pulling the plain text out of an article page.
 * Pure Java (no Android), so tests/Checks.java runs it on the computer. ActaActivity does the fetching and the pages.
 */
final class Acta {
    private Acta() {}

    static final class Paper { final String name, url; Paper(String name, String url) { this.name = name; this.url = url; } }
    static final class Story { String title = "", link = "", summary = ""; long at; }

    /** "Name | address" lines; # starts a comment. */
    static List<Paper> papers(String text) {
        List<Paper> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            line = line.trim();
            if (line.isEmpty() || line.startsWith("#") || !line.contains("|")) continue;
            String[] p = line.split("\\|", 2);
            if (p[1].trim().startsWith("http")) out.add(new Paper(p[0].trim(), p[1].trim()));
        }
        return out;
    }

    private static final Pattern ITEM = Pattern.compile("<(item|entry)[\\s>].*?</\\1>", Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    /** The stories in an RSS or Atom feed, in the feed's order (newest first, for nearly every paper). */
    static List<Story> stories(String xml, int max) {
        List<Story> out = new ArrayList<>();
        Matcher m = ITEM.matcher(xml);
        while (m.find() && out.size() < max) {
            String it = m.group();
            Story s = new Story();
            s.title = clean(tag(it, "title"));
            String link = tag(it, "link");
            if (link.isEmpty()) {           // Atom: <link href="..."/>
                Matcher h = Pattern.compile("<link[^>]*href=\"([^\"]+)\"", Pattern.CASE_INSENSITIVE).matcher(it);
                if (h.find()) link = h.group(1);
            }
            s.link = unescape(link.trim());
            String sum = tag(it, "description"); if (sum.isEmpty()) sum = tag(it, "summary");
            s.summary = clean(sum);
            if (!s.title.isEmpty() && s.link.startsWith("http")) out.add(s);
        }
        return out;
    }

    private static String tag(String xml, String name) {
        Matcher m = Pattern.compile("<" + name + "(?:\\s[^>]*)?>(.*?)</" + name + ">", Pattern.DOTALL | Pattern.CASE_INSENSITIVE).matcher(xml);
        return m.find() ? m.group(1) : "";
    }

    /** Markup and CDATA out, entities decoded, spaces tidied. */
    static String clean(String s) {
        if (s == null) return "";
        s = s.replaceAll("(?s)<!\\[CDATA\\[(.*?)]]>", "$1");
        s = s.replaceAll("(?s)<[^>]+>", " ");
        s = unescape(s).replaceAll("(?s)<[^>]+>", " ");          // summaries often carry escaped markup ("&lt;p&gt;")
        return s.replaceAll("\\s+", " ").trim();
    }

    static String unescape(String s) {
        s = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'").replace("&apos;", "'").replace("&nbsp;", " ");
        Matcher m = Pattern.compile("&#(x?)([0-9a-fA-F]+);").matcher(s);
        StringBuffer b = new StringBuffer();          // (the StringBuilder forms are Android 14+)
        while (m.find()) {
            int cp; try { cp = Integer.parseInt(m.group(2), m.group(1).isEmpty() ? 10 : 16); } catch (NumberFormatException e) { cp = '?'; }
            m.appendReplacement(b, Matcher.quoteReplacement(new String(Character.toChars(cp))));
        }
        m.appendTail(b);
        return b.toString().replace("&amp;", "&");
    }

    /**
     * The article's own paragraphs: inside <article> when the page has one, else every <p>; only ones that read like
     * sentences (long enough, with spaces, ending in punctuation), so menus and captions stay out. Empty when the page
     * gives nothing readable (a paywall or a robot check): then the reader offers the paper's own page instead.
     */
    static List<String> paragraphs(String html) {
        List<String> out = new ArrayList<>();
        if (html == null) return out;
        html = html.replaceAll("(?is)<(script|style|nav|header|footer|aside|figure)[\\s>].*?</\\1>", " ");
        Matcher art = Pattern.compile("(?is)<article[\\s>].*?</article>").matcher(html);
        StringBuilder scope = new StringBuilder();
        while (art.find()) scope.append(art.group());
        String body = scope.length() > 500 ? scope.toString() : html;
        Matcher p = Pattern.compile("(?is)<p[\\s>](.*?)</p>").matcher(body);
        while (p.find()) {
            String t = clean(p.group(1).replaceFirst("^[^>]*>", ""));
            if (t.length() >= 60 && t.contains(" ") && t.matches("(?s).*[.!?\"”’)]$")) out.add(t);
        }
        return out;
    }
}
