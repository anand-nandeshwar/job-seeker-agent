package com.jobseeker.match;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobseeker.job.JobPosting;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class RankingTest {
    private static final Instant NOW = Instant.parse("2026-12-25T00:00:00Z");
    private final Ranking ranking = new Ranking(Clock.fixed(NOW, ZoneOffset.UTC));

    private static Instant daysAgo(int days) {
        return NOW.minus(Duration.ofDays(days));
    }

    private static JobPosting job(String title, double overall, Instant posted) {
        JobPosting j = new JobPosting();
        j.setTitle(title);
        j.setOverallScore(overall);
        j.setPostedAt(posted);
        return j;
    }

    @Test
    void olderPostingsMoveDownWithoutChangingTheirScore() {
        JobPosting ancient = job("ancient", 82, daysAgo(800));
        assertThat(Stream.of(ancient, job("month", 76, daysAgo(45)), job("quarter", 79, daysAgo(120)), job("undated", 71.5, null), job("new", 72, daysAgo(2)))
                .sorted(ranking.bestFirst()).map(JobPosting::getTitle)).containsExactly("new", "undated", "month", "quarter", "ancient");
        assertThat(ancient.getOverallScore()).isEqualTo(82);
    }

    @Test
    void marksOnlyPostingsOlderThanSixMonths() {
        assertThat(ranking.old(daysAgo(181))).isTrue();
        assertThat(ranking.old(daysAgo(180))).isFalse();
        assertThat(ranking.old(null)).isFalse();
    }
}
