package com.jobseeker.application;

import java.util.List;

/** Everything needed to apply. Approval covers exactly this content; any change to it needs a new approval. */
public record ApplicationPackage(
        String company,
        String jobTitle,
        String applyUrl,
        String originalResume,
        TailoredResume tailoredResume,
        String coverLetter,
        List<Answer> answers,
        List<String> removedClaims,
        String preparedBy) {

    /** value is null when only the user can answer. */
    public record Answer(String question, String value) {}

    public record TailoredResume(String headline, String summary, List<String> skills, List<Role> experience,
                                 List<String> certifications, List<String> education) {}

    public record Role(String employer, String title, String period, List<String> bullets) {}

    public ApplicationPackage withCoverLetter(String text) {
        return new ApplicationPackage(company, jobTitle, applyUrl, originalResume, tailoredResume, text, answers, removedClaims, preparedBy);
    }

    public List<String> openQuestions() {
        return answers.stream().filter(a -> a.value() == null).map(Answer::question).toList();
    }
}
