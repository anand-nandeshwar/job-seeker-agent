package com.jobseeker.company;

public enum QualityCriterion {
    ENGINEERING_CULTURE("Engineering and technology culture", 20),
    PRODUCT_OWNERSHIP("Product ownership and engineering complexity", 20),
    COMPENSATION("Compensation competitiveness", 15),
    STABILITY("Business stability", 15),
    CAREER_GROWTH("Career growth", 15),
    WORK_LIFE_BALANCE("Work-life balance", 10),
    BRAND("Brand and market reputation", 5);

    public final String label;
    public final int weight;

    QualityCriterion(String label, int weight) {
        this.label = label;
        this.weight = weight;
    }
}
