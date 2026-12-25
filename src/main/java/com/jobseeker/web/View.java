package com.jobseeker.web;

import com.jobseeker.config.AgentProperties;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Formatting used by the templates as {@code @view}. */
@Component("view")
public class View {
    private final ZoneId zone;

    public View(AgentProperties properties) {
        this.zone = ZoneId.of(properties.search().zone());
    }

    public String date(Instant i) {
        return i == null ? "Unknown" : DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(zone).format(i);
    }

    public String time(Instant i) {
        return i == null ? "" : DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH).withZone(zone).format(i);
    }

    public String number(Double d) {
        return d == null ? "Unknown" : d % 1 == 0 ? String.valueOf(d.longValue()) : d.toString();
    }

    public String words(Object constant) {
        if (constant == null) return "";
        String s = constant.toString().replace('_', ' ').toLowerCase(Locale.ENGLISH);
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
