package com.jobseeker.resume;

/** The Resume Match criteria and their weights (they add up to 100). */
public enum SkillCategory {
    BACKEND("Core Java and backend", 25),
    SPRING_MICROSERVICES("Spring Boot and microservices", 20),
    ARCHITECTURE("Architecture and system design", 15),
    DATA_MESSAGING("Messaging, database and distributed data", 10),
    CLOUD_DEVOPS("Cloud and DevOps", 10),
    SECURITY("Security and IAM", 10),
    LEADERSHIP("Experience and leadership", 10),
    OTHER("Other skills", 0);

    public final String label;
    public final int weight;

    SkillCategory(String label, int weight) {
        this.label = label;
        this.weight = weight;
    }
}
