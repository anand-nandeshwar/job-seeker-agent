package com.jobseeker.report;

import java.util.Arrays;
import java.util.stream.Collectors;

/** Minimal Markdown writer. Text from job postings is escaped so it cannot add links, images or structure. */
final class Md {
    private final StringBuilder out = new StringBuilder();

    Md line(String s) {
        boolean list = s.startsWith("- ");
        int n = out.length();
        // Consecutive list items stay together; everything else is its own block.
        boolean afterList = out.lastIndexOf("\n- ") >= 0 && out.lastIndexOf("\n- ") == out.lastIndexOf("\n", n - 2);
        if (n > 0 && !(list && afterList)) out.append('\n');
        out.append(s).append('\n');
        return this;
    }

    Md row(Object... cells) {
        return raw(Arrays.stream(cells).map(c -> esc(String.valueOf(c))).toArray(String[]::new));
    }

    Md raw(String... cells) {
        if (!out.toString().endsWith("|\n")) out.append('\n');
        out.append(Arrays.stream(cells).collect(Collectors.joining(" | ", "| ", " |"))).append('\n');
        return this;
    }

    Md rule(int columns) {
        out.append("|").append(" --- |".repeat(columns)).append('\n');
        return this;
    }

    Md end() {
        out.append('\n');
        return this;
    }

    static String esc(String s) {
        return s == null ? "" : s.replaceAll("\\s+", " ").replaceAll("([\\\\`*_\\[\\]<>|#!])", "\\\\$1").strip();
    }

    static String link(String text, String url) {
        return "[" + esc(text) + "](<" + url.replaceAll("[<>\\s]", "") + ">)";
    }

    @Override
    public String toString() {
        return out.toString().replaceAll("\\n{3,}", "\n\n").strip() + "\n";
    }
}
