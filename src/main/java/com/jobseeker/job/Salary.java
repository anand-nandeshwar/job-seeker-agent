package com.jobseeker.job;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A disclosed yearly salary in lakhs of rupees. Other currencies are shown as text but never converted. */
public record Salary(double minLpa, double maxLpa, String text) {
    private static final String N = "(\\d{1,3}(?:\\.\\d+)?)";
    private static final Pattern LAKHS = Pattern.compile(
            "(?:₹|Rs\\.?|INR)?\\s*" + N + "\\s*(?:LPA|lakhs?|lacs?|L)?\\s*(?:-|–|—|to)\\s*(?:₹|Rs\\.?|INR)?\\s*" + N + "\\s*(?:LPA|lakhs?|lacs?|L\\b)",
            Pattern.CASE_INSENSITIVE);
    private static final String R = "(\\d{1,3}(?:,\\d{2,3})+|\\d{6,9})(?:\\.\\d+)?";
    private static final Pattern RUPEES = Pattern.compile(
            "(?:₹|Rs\\.?|INR)\\s*" + R + "\\s*(?:-|–|—|to)\\s*(?:₹|Rs\\.?|INR)?\\s*" + R, Pattern.CASE_INSENSITIVE);

    public static Optional<Salary> parse(String text) {
        if (text == null) return Optional.empty();
        Matcher m = LAKHS.matcher(text);
        while (m.find()) {
            Optional<Salary> s = of(Double.parseDouble(m.group(1)), Double.parseDouble(m.group(2)), m.group());
            if (s.isPresent()) return s;
        }
        m = RUPEES.matcher(text);
        while (m.find()) {
            Optional<Salary> s = of(rupees(m.group(1)), rupees(m.group(2)), m.group());
            if (s.isPresent()) return s;
        }
        return Optional.empty();
    }

    private static double rupees(String s) {
        return Double.parseDouble(s.replace(",", "")) / 100_000;
    }

    private static Optional<Salary> of(double min, double max, String text) {
        return min >= 2 && max >= min && max <= 500 ? Optional.of(new Salary(min, max, text.strip())) : Optional.empty();
    }
}
