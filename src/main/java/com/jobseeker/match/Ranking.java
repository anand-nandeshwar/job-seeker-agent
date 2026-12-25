package com.jobseeker.match;

import com.jobseeker.job.JobPosting;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import org.springframework.stereotype.Component;

/**
 * The order of every job list: the overall score, less a deduction for postings that have been open for long. The score
 * itself never changes, and a job without a posting date keeps its place.
 */
@Component
public class Ranking {
    /** Postings this old are often left open by mistake. */
    private static final Duration OLD = Duration.ofDays(180);

    private final Clock clock;

    public Ranking(Clock clock) {
        this.clock = clock;
    }

    public boolean old(Instant postedAt) {
        return postedAt != null && postedAt.isBefore(clock.instant().minus(OLD));
    }

    static int deduction(Instant postedAt, Instant now) {
        if (postedAt == null) return 0;
        Duration age = Duration.between(postedAt, now);
        if (age.compareTo(OLD) > 0) return 20;
        return age.toDays() > 90 ? 10 : age.toDays() > 30 ? 5 : 0;
    }

    /** Best first. Every job must have an overall score. */
    public Comparator<JobPosting> bestFirst() {
        Instant now = clock.instant();
        return Comparator.comparingDouble((JobPosting j) -> j.getOverallScore() - deduction(j.getPostedAt(), now)).reversed();
    }
}
