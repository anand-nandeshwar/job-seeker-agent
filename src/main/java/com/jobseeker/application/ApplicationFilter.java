package com.jobseeker.application;

import java.util.function.Predicate;

/** The tabs on the Applications page. They overlap on purpose: "Applied" holds everything ever applied for. */
public enum ApplicationFilter {
    ALL("All", a -> true),
    WAITING("Waiting for you", a -> a.getStatus() == ApplicationStatus.APPROVAL_PENDING || a.getStatus() == ApplicationStatus.READY_TO_APPLY),
    SHORTLISTED("Shortlisted", a -> a.getStatus() == ApplicationStatus.DISCOVERED || a.getStatus() == ApplicationStatus.UNDER_REVIEW
            || a.getStatus() == ApplicationStatus.SHORTLISTED),
    APPLIED("Applied", a -> a.getAppliedAt() != null),
    INTERVIEW("Interview", a -> a.getStatus() == ApplicationStatus.INTERVIEW_SCHEDULED || a.getStatus() == ApplicationStatus.OFFER_RECEIVED),
    CLOSED("Closed", a -> a.getStatus() == ApplicationStatus.REJECTED || a.getStatus() == ApplicationStatus.ON_HOLD);

    public final String label;
    private final Predicate<JobApplication> test;

    ApplicationFilter(String label, Predicate<JobApplication> test) {
        this.label = label;
        this.test = test;
    }

    public boolean matches(JobApplication a) {
        return test.test(a);
    }

    /** Anything unknown shows the full list. */
    public static ApplicationFilter of(String name) {
        for (ApplicationFilter f : values()) if (f.name().equalsIgnoreCase(name)) return f;
        return ALL;
    }
}
