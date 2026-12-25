package com.jobseeker.application;

import com.jobseeker.common.Json;
import com.jobseeker.job.JobPosting;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Version;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;

@Entity
@Getter
@Setter
public class JobApplication {
    @Id
    private UUID id = UUID.randomUUID();
    @OneToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "job_id")
    private JobPosting job;
    private String fingerprint;
    @Enumerated(EnumType.STRING)
    private ApplicationStatus status;
    private String packageJson;
    private String packageHash;
    private UUID resumeVersionId;
    private String tailoredResumePath;
    private Instant approvedAt;
    private String approvedBy;
    private String approvedHash;
    private Instant appliedAt;
    private String confirmation;
    private String recruiterDetails;
    private String interviewDetails;
    private String notes;
    private LocalDate followUpOn;
    private Instant createdAt;
    private Instant updatedAt;
    @Version
    private long version;

    public ApplicationPackage pack() {
        return Json.read(packageJson, ApplicationPackage.class);
    }
}
