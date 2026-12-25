package com.jobseeker.application;

import java.util.EnumSet;
import java.util.Set;

public enum ApplicationStatus {
    DISCOVERED("Discovered"), UNDER_REVIEW("Under review"), SHORTLISTED("Shortlisted"), APPROVAL_PENDING("Approval pending"),
    READY_TO_APPLY("Ready to apply"), APPLIED("Applied"), RECRUITER_CONTACTED("Recruiter contacted"),
    INTERVIEW_SCHEDULED("Interview scheduled"), REJECTED("Rejected"), ON_HOLD("On hold"), OFFER_RECEIVED("Offer received");

    public final String label;

    ApplicationStatus(String label) {
        this.label = label;
    }

    public boolean submitted() {
        return EnumSet.of(APPLIED, RECRUITER_CONTACTED, INTERVIEW_SCHEDULED, OFFER_RECEIVED).contains(this);
    }

    /**
     * Statuses a person may pick by hand. The three that carry weight are missing on purpose: approval, readiness and
     * "applied" are only reached through their own checked steps.
     */
    public Set<ApplicationStatus> manualNext() {
        return switch (this) {
            case DISCOVERED, UNDER_REVIEW, SHORTLISTED -> others(UNDER_REVIEW, SHORTLISTED, ON_HOLD, REJECTED);
            case APPROVAL_PENDING, READY_TO_APPLY -> EnumSet.of(SHORTLISTED, ON_HOLD, REJECTED);
            case APPLIED, RECRUITER_CONTACTED, INTERVIEW_SCHEDULED, OFFER_RECEIVED ->
                    others(RECRUITER_CONTACTED, INTERVIEW_SCHEDULED, OFFER_RECEIVED, REJECTED);
            case ON_HOLD, REJECTED -> EnumSet.of(UNDER_REVIEW, SHORTLISTED);
        };
    }

    private Set<ApplicationStatus> others(ApplicationStatus first, ApplicationStatus... rest) {
        EnumSet<ApplicationStatus> set = EnumSet.of(first, rest);
        set.remove(this);
        return set;
    }
}
