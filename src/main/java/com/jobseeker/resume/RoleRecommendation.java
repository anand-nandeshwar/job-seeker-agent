package com.jobseeker.resume;

import java.util.List;

public record RoleRecommendation(
        String title,
        Fit fit,
        int matchPercent,
        String why,
        List<String> relevantExperience,
        List<String> missingSkills,
        String preparation,
        String responsibilities,
        String growth) {

    public enum Fit {
        BEST_FIT("Best fit"), ADJACENT_FIT("Adjacent fit"), GROWTH_OPPORTUNITY("Growth opportunity"),
        STRETCH_ROLE("Stretch role"), NOT_SUITABLE("Not suitable");

        public final String label;

        Fit(String label) {
            this.label = label;
        }
    }
}
