package com.jobseeker.resume;

/** The Resume Match criteria and their weights for backend work (they add up to 100). {@link JobField} has the weights for other fields. */
public enum SkillCategory {
    BACKEND("Programming and backend", 25),
    SPRING_MICROSERVICES("APIs, Spring and microservices", 20),
    ARCHITECTURE("Architecture and system design", 15),
    DATA_MESSAGING("Messaging, database and distributed data", 10),
    CLOUD_DEVOPS("Cloud and DevOps", 10),
    SECURITY("Security and IAM", 10),
    LEADERSHIP("Experience and leadership", 10),
    FRONTEND("Frontend", 0),
    MOBILE("Mobile apps", 0),
    DATA_ENGINEERING("Data engineering", 0),
    DATA_SCIENCE("Data science and machine learning", 0),
    TESTING("Testing", 0),
    /** For work outside software. */
    PROFESSIONAL("Professional skills", 0),
    /** Licences, registrations, certificates and degrees. */
    QUALIFICATION("Licences and qualifications", 0),
    OTHER("AI and other skills", 0);

    public final String label;
    public final int weight;

    SkillCategory(String label, int weight) {
        this.label = label;
        this.weight = weight;
    }
}
