package com.jobseeker.match;

import com.jobseeker.TestSupport;
import com.jobseeker.job.Locations;
import com.jobseeker.resume.CandidateProfile;
import com.jobseeker.resume.JobTargets;

/** Lets tests in other packages score one posting without a database. */
public final class ScorerAccess {
    private ScorerAccess() {}

    public static ScoreCard.Match match(String title, JobAnalysis analysis, CandidateProfile profile, Locations locations, JobTargets targets) {
        return new Scorer(TestSupport.catalog(), locations, TestSupport.preferences(), targets).match(title, analysis, profile);
    }
}
