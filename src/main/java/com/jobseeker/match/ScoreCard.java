package com.jobseeker.match;

import com.jobseeker.resume.SkillCategory;
import java.util.List;

/** Every number shown for a job, with what it was built from. A null factor means "unknown", never zero. */
public record ScoreCard(
        Match match,
        Double company,
        Double compensation,
        Double careerGrowth,
        Double location,
        Double overall,
        /** Share of the overall weights (0 to 1) that could be evaluated. */
        double coverage,
        List<String> unknownFactors) {

    public record Match(
            Double score,
            String label,
            boolean lowConfidence,
            /** Why the score was held down, in words for the user; null when it was not. */
            String limit,
            List<Criterion> criteria,
            List<String> matching,
            List<String> missingMandatory,
            List<String> missingOptional,
            String experience,
            int penalty) {}

    /** weight is null on cards saved before fields had their own weights. */
    public record Criterion(SkillCategory category, Integer weight, Double score, String detail) {
        public int share() {
            return weight == null ? category.weight : weight;
        }
    }

    public String unknownLabel() {
        return unknownFactors.isEmpty() ? "" : "Not known: " + String.join(", ", unknownFactors);
    }
}
