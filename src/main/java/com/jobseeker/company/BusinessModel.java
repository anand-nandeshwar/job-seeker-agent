package com.jobseeker.company;

public enum BusinessModel {
    PRODUCT("Product", true), SAAS("SaaS", true), FINTECH("Fintech", true), CYBERSECURITY("Cybersecurity", true),
    STARTUP("Startup", true), GCC("Global Capability Center", false), SERVICES("Services", false),
    CONSULTING("Consulting", false), UNKNOWN("Not verified", false);

    public final String label;
    public final boolean product;

    BusinessModel(String label, boolean product) {
        this.label = label;
        this.product = product;
    }

    public boolean service() {
        return this == SERVICES || this == CONSULTING;
    }
}
