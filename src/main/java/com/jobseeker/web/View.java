package com.jobseeker.web;

import com.jobseeker.application.ApplicationStatus;
import com.jobseeker.config.AgentProperties;
import com.jobseeker.match.Ranking;
import com.jobseeker.search.SearchRun;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Formatting used by the templates as {@code @view}. */
@Component("view")
public class View {
    private final ZoneId zone;
    private final Clock clock;
    private final Ranking ranking;

    public View(AgentProperties properties, Clock clock, Ranking ranking) {
        this.zone = ZoneId.of(properties.search().zone());
        this.clock = clock;
        this.ranking = ranking;
    }

    public String date(Instant i) {
        return i == null ? "Unknown" : DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(zone).format(i);
    }

    public String time(Instant i) {
        return i == null ? "" : DateTimeFormatter.ofPattern("d MMM yyyy, HH:mm", Locale.ENGLISH).withZone(zone).format(i);
    }

    /** "Posted 3 days ago" for recent postings, the date for older ones. */
    public String posted(Instant i) {
        if (i == null) return "Posting date unknown";
        long days = ChronoUnit.DAYS.between(LocalDate.ofInstant(i, zone), LocalDate.now(clock.withZone(zone)));
        return days < 0 || days > 30 ? "Posted " + date(i) : days == 0 ? "Posted today" : days == 1 ? "Posted yesterday" : "Posted " + days + " days ago";
    }

    public boolean old(Instant postedAt) {
        return ranking.old(postedAt);
    }

    public String number(Double d) {
        return d == null ? "Unknown" : d % 1 == 0 ? String.valueOf(d.longValue()) : d.toString();
    }

    /** A score without decimals, for places with little room. */
    public String whole(Double d) {
        return d == null ? "?" : String.valueOf(Math.round(d));
    }

    /** Colour class for a score. The limits are the ones the match labels use. */
    public String scoreTone(Double score) {
        return score == null ? "none" : score >= 80 ? "high" : score >= 60 ? "mid" : "low";
    }

    public String statusTone(ApplicationStatus status) {
        return switch (status) {
            case APPROVAL_PENDING, READY_TO_APPLY -> "warn";
            case APPLIED, RECRUITER_CONTACTED, INTERVIEW_SCHEDULED -> "info";
            case OFFER_RECEIVED -> "good";
            case REJECTED -> "bad";
            case DISCOVERED, UNDER_REVIEW, SHORTLISTED, ON_HOLD -> "";
        };
    }

    public String runTone(SearchRun.Status status) {
        return switch (status) {
            case COMPLETED -> "good";
            case RUNNING -> "info";
            default -> "bad";
        };
    }

    /** Where an application stands: 0 prepare, 1 approve, 2 apply, 3 follow up, or -1 when it has left that path. */
    public int step(ApplicationStatus status) {
        return switch (status) {
            case DISCOVERED, UNDER_REVIEW, SHORTLISTED -> 0;
            case APPROVAL_PENDING -> 1;
            case READY_TO_APPLY -> 2;
            case APPLIED, RECRUITER_CONTACTED, INTERVIEW_SCHEDULED, OFFER_RECEIVED -> 3;
            case REJECTED, ON_HOLD -> -1;
        };
    }

    public String words(Object constant) {
        if (constant == null) return "";
        String s = constant.toString().replace('_', ' ').toLowerCase(Locale.ENGLISH);
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
