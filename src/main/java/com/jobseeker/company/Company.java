package com.jobseeker.company;

import com.jobseeker.common.Json;
import com.jobseeker.job.BoardProvider;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class Company {
    public enum Origin { UPLOADED, STARTER, DISCOVERED, MANUAL, PORTAL, JOB_SEARCH }

    @Id
    private UUID id = UUID.randomUUID();
    private String name;
    private String normalizedName;
    @Enumerated(EnumType.STRING)
    private Origin origin;
    private String sourceReferences;
    private boolean priority;
    @Enumerated(EnumType.STRING)
    private BusinessModel businessModel = BusinessModel.UNKNOWN;
    private boolean modelVerified;
    private Integer tier;
    private String tierJustification;
    @Enumerated(EnumType.STRING)
    private Confidence tierConfidence = Confidence.LOW;
    private Double qualityScore;
    private double qualityCoverage;
    private String assessmentJson;
    private String parentCompany;
    private String website;
    private String careersUrl;
    @Enumerated(EnumType.STRING)
    private BoardProvider boardProvider;
    private String boardSlug;
    private boolean boardVerified;
    private String discoveryReason;
    private Instant firstSeenAt;
    private Instant researchedAt;
    private String lastSearchStatus;
    private Instant lastSearchedAt;
    private int lastMatchCount;

    public CompanyAssessment assessment() {
        return Json.read(assessmentJson, CompanyAssessment.class);
    }

    public boolean hasBoard() {
        return boardProvider != null && boardSlug != null;
    }

    public String tierLabel() {
        return tier == null ? "Not verified" : "Tier " + tier;
    }

    public String modelLabel() {
        return businessModel.label + (modelVerified || businessModel == BusinessModel.UNKNOWN ? "" : " (unverified)");
    }
}
