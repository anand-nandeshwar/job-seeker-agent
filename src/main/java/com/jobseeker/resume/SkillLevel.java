package com.jobseeker.resume;

public enum SkillLevel {
    EXPERT("Expert", 1.0),
    STRONG("Strong", 0.95),
    WORKING("Working knowledge", 0.8),
    BASIC("Basic familiarity", 0.45),
    MENTIONED("Mentioned, no demonstrated use", 0.35);

    public final String label;
    /** How much of a requirement this level satisfies. */
    public final double credit;

    SkillLevel(String label, double credit) {
        this.label = label;
        this.credit = credit;
    }
}
