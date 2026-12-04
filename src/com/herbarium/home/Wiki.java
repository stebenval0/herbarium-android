package com.herbarium.home;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The encyclopedia (Wikipedia's open articles, read in Herbarium's type): where to ask, and an article's plain text
 * turned into headings and paragraphs. Pure (checked in tests/Checks.java); EncyclopediaActivity does the fetching.
 */
final class Wiki {
    private Wiki() {}

    /** (URLEncoder's Charset form is Android 13+; the named form works everywhere) */
    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8"); } catch (java.io.UnsupportedEncodingException e) { return s; }
    }

    static String searchUrl(String q) {
        return "https://en.wikipedia.org/w/rest.php/v1/search/title?limit=10&q=" + enc(q.trim());
    }
    static String articleUrl(String title) {
        return "https://en.wikipedia.org/w/api.php?action=query&format=json&formatversion=2&prop=extracts&explaintext=1&redirects=1&titles="
                + enc(title);
    }
    static String pageUrl(String title) { return "https://en.wikipedia.org/wiki/" + enc(title.replace(' ', '_')).replace("%2F", "/"); }

    /** The parts at the end that are lists of sources rather than reading; the article stops at the first of them. */
    private static final Set<String> END = new HashSet<>(Arrays.asList("see also", "references", "notes", "external links", "further reading",
            "bibliography", "sources", "citations", "footnotes", "works cited", "notes and references"));

    /** One piece of an article: a heading (level 2 to 4) or a paragraph (level 0). */
    static final class Part {
        final int level; final String text;
        Part(int level, String text) { this.level = level; this.text = text; }
        @Override public String toString() { return (level > 0 ? "#" + level + " " : "") + text; }
    }

    /** "== Description ==" lines become headings; the rest, paragraphs; empty sections are left out. */
    static List<Part> parts(String extract) {
        List<Part> out = new ArrayList<>();
        if (extract == null) return out;
        List<Part> pending = new ArrayList<>();          // headings waiting for something under them
        for (String raw : extract.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("==") && line.endsWith("==")) {
                int level = 0; while (level < line.length() && line.charAt(level) == '=') level++;
                String h = line.replaceAll("^=+|=+$", "").trim();
                if (END.contains(h.toLowerCase(java.util.Locale.ROOT))) break;
                final int lv = Math.min(4, level);
                pending.removeIf(p -> p.level >= lv);       // an empty section before this one goes
                if (!h.isEmpty()) pending.add(new Part(lv, h));
                continue;
            }
            out.addAll(pending); pending.clear();
            out.add(new Part(0, line));
        }
        return out;
    }
}
