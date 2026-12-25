package com.jobseeker.job;

import com.jobseeker.common.Json;
import com.jobseeker.company.Company;
import com.jobseeker.match.JobAnalysis;
import com.jobseeker.match.ScoreCard;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.ManyToOne;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class JobPosting {
    public enum Status {
        /** Seen in the employer's own feed. */
        OPEN("Open"),
        /** Found by web search or added by hand; not confirmed with the employer. */
        UNVERIFIED("Not verified"),
        CLOSED("Closed");

        public final String label;

        Status(String label) {
            this.label = label;
        }
    }

    @Id
    private UUID id = UUID.randomUUID();
    @ManyToOne(fetch = FetchType.EAGER, optional = false)
    private Company company;
    /** Board provider name, portal name, WEB or MANUAL. */
    private String source;
    private String externalId;
    private String boardSlug;
    private String title;
    private String location;
    private boolean remote;
    private String url;
    private String description;
    /** False for jobs known only from an alert email. Those are never scored or prepared. */
    private boolean descriptionComplete = true;
    private String contentHash;
    private String fingerprint;
    private UUID duplicateOf;
    private String salaryText;
    private Double salaryMinLpa;
    private Double salaryMaxLpa;
    private Instant postedAt;
    private Instant firstSeenAt;
    private Instant lastVerifiedAt;
    @Enumerated(EnumType.STRING)
    private Status status;
    private String analysisJson;
    private String analysisHash;
    private String analysisEngine;
    private Double matchScore;
    private Double overallScore;
    private String scoreJson;
    private UUID scoredResumeId;
    /** What the last report said about this job, so it is only repeated when something changed. */
    private String reportedState;
    private Instant firstReportedAt;

    /** Whether the description on file is only the start of the real one. Enough for a rough score, never for an application. */
    public boolean isExcerpt() {
        return !descriptionComplete && AdzunaClient.SOURCE.equals(source);
    }

    public JobAnalysis analysis() {
        return Json.read(analysisJson, JobAnalysis.class);
    }

    public ScoreCard scoreCard() {
        return Json.read(scoreJson, ScoreCard.class);
    }

    /** Imported by the user from an alert email or a job list. */
    public boolean fromAlerts() {
        return switch (source) {
            case "LINKEDIN", "NAUKRI", "INDEED", "OTHER" -> true;
            default -> false;
        };
    }

    /** Pasted in by the user, one job at a time. */
    public boolean addedByHand() {
        return "MANUAL".equals(source);
    }

    public String sourceLabel() {
        return switch (source) {
            case "WEB" -> "Web search";
            case AdzunaClient.SOURCE -> "Adzuna";
            case "MANUAL" -> "Added by you";
            case "LINKEDIN", "NAUKRI", "INDEED", "OTHER" -> PortalFileReader.Portal.valueOf(source).label + ", imported by you";
            default -> company.getName() + " careers (" + BoardProvider.valueOf(source).label + ")";
        };
    }
}
