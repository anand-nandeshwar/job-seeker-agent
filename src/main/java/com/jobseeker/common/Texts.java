package com.jobseeker.common;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

public final class Texts {
    private Texts() {}

    public static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String sha256(String text) {
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }

    /** Lower-cases and reduces everything but letters, digits and a few meaningful symbols to single spaces. */
    public static String normalize(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}+#.%]+", " ").strip();
    }

    /** True when the quote really occurs in the source, ignoring whitespace, case and punctuation. */
    public static boolean containsQuote(String source, String quote) {
        String q = normalize(quote);
        return !q.isEmpty() && (" " + normalize(source) + " ").contains(" " + q + " ");
    }

    public static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    public static String blankToNull(String s) {
        return blank(s) ? null : s.strip();
    }

    /** Only absolute http(s) links are ever stored or shown. */
    public static Optional<String> safeUrl(String url) {
        if (blank(url)) return Optional.empty();
        try {
            URI uri = URI.create(url.strip());
            boolean web = "https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme());
            return web && uri.getHost() != null ? Optional.of(uri.toString()) : Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
