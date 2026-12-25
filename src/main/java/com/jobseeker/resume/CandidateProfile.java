package com.jobseeker.resume;

import java.util.List;

/** Everything here is backed by a passage of the resume; see {@link ResumeProfiler}. */
public record CandidateProfile(
        String engine,
        String name,
        String email,
        String phone,
        String headline,
        Double totalYears,
        List<SkillEvidence> skills,
        List<Employment> employment,
        List<Evidence> leadership,
        List<Evidence> architecture,
        List<Evidence> achievements,
        List<String> domains,
        List<String> certifications,
        List<String> education,
        List<String> discarded,
        /** False when AI found that this is not a software career; null when nobody judged it. */
        Boolean software) {

    public record SkillEvidence(String skill, SkillCategory category, SkillLevel level, String evidence, String section) {}

    public record Employment(String employer, String title, String period, List<String> responsibilities) {}

    public record Evidence(String summary, String quote) {}
}
