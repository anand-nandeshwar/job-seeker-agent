package com.jobseeker.web;

import com.jobseeker.common.Texts;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.config.AgentProperties.Preferences;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The Settings page as typed, so a mistake can be corrected without entering everything again. */
public record SettingsForm(String locations, Boolean remote, String lastCtc, String expectedCtc, String minimumCtc,
                           String noticePeriod, String workAuthorization) {
    private static final int LONGEST = 200;

    public SettingsForm {
        // Browsers send nothing at all for an unticked box.
        if (remote == null) remote = false;
    }

    static SettingsForm of(Preferences p) {
        return new SettingsForm(String.join(", ", p.locations()), p.acceptRemoteIndia(), p.lastCtcLpa(), plain(p.expectedCtcLpa()),
                plain(p.preferredMinLpa()), p.noticePeriod(), p.workAuthorization());
    }

    /** @param old supplies what the page does not show */
    Preferences toPreferences(Preferences old) {
        Map<String, String> cities = new LinkedHashMap<>();
        if (locations != null) {
            Arrays.stream(locations.split("[,;\\n]")).map(String::strip).filter(s -> !s.isEmpty()).forEach(s -> cities.putIfAbsent(s.toLowerCase(java.util.Locale.ROOT), s));
        }
        Double expected = number("Expected salary", expectedCtc);
        Double minimum = number("Lowest salary you would accept", minimumCtc);
        if (expected != null && minimum != null && minimum > expected) {
            throw new UserFacingException("The lowest salary you would accept is higher than the salary you expect. Please check both.");
        }
        return new Preferences(List.copyOf(cities.values()), remote, text("Last salary", lastCtc), expected, minimum, old.preferredMaxLpa(),
                text("Notice period", noticePeriod), text("Work authorization", workAuthorization));
    }

    private static String text(String name, String value) {
        if (Texts.blank(value)) return "";
        if (value.strip().length() > LONGEST) throw new UserFacingException(name + " is too long. Please keep it under " + LONGEST + " characters.");
        return value.strip();
    }

    private static Double number(String name, String value) {
        if (Texts.blank(value)) return null;
        double d;
        try {
            d = Double.parseDouble(value.strip());
        } catch (NumberFormatException e) {
            d = Double.NaN;
        }
        // Above this it is almost certainly rupees, not lakhs.
        if (!(d > 0 && d <= 1000)) throw new UserFacingException(name + " must be a number in lakhs a year, such as 18.");
        return d;
    }

    private static String plain(Double d) {
        return d == null ? "" : d % 1 == 0 ? String.valueOf(d.longValue()) : d.toString();
    }
}
