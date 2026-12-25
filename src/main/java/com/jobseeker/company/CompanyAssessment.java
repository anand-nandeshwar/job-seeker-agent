package com.jobseeker.company;

import java.util.List;

/** Research result. A criterion without a source the search really returned has no score. */
public record CompanyAssessment(
        List<Rating> ratings,
        List<Fact> facts,
        List<String> opinions,
        List<String> products,
        String indiaPresence,
        String recentLayoffs,
        List<String> sources) {

    public record Rating(QualityCriterion criterion, Integer score, String rationale, List<String> sourceUrls) {}

    public record Fact(String statement, String sourceUrl) {}

    public Integer score(QualityCriterion c) {
        return ratings.stream().filter(r -> r.criterion() == c && r.score() != null).map(Rating::score).findFirst().orElse(null);
    }
}
