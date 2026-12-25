package com.jobseeker.match;

import com.jobseeker.resume.SkillCategory;
import java.util.List;

public record JobAnalysis(
        List<Requirement> requirements,
        Integer minYears,
        Integer maxYears,
        List<String> responsibilities,
        List<String> architectureResponsibilities,
        List<String> domains,
        WorkNature workNature,
        List<String> risks) {

    /** Satisfied by any one of the listed skills. */
    public record Requirement(List<String> anyOf, SkillCategory category, boolean mandatory, String quote) {
        public String label() {
            return String.join(" or ", anyOf);
        }
    }

    public enum WorkNature {
        PRODUCT("Product engineering"), CLIENT("Client projects"), UNCLEAR("Not stated");

        public final String label;

        WorkNature(String label) {
            this.label = label;
        }
    }

    public String experienceLabel() {
        if (minYears == null) return "Not stated";
        return maxYears == null ? minYears + "+ years" : minYears + "-" + maxYears + " years";
    }
}
