package com.jobseeker.application;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Append-only audit trail. */
@Entity
@Getter
@NoArgsConstructor
public class ApplicationEvent {
    @Id
    private UUID id;
    private UUID applicationId;
    private Instant occurredAt;
    private String actor;
    @Enumerated(EnumType.STRING)
    private ApplicationStatus fromStatus;
    @Enumerated(EnumType.STRING)
    private ApplicationStatus toStatus;
    private String detail;

    ApplicationEvent(UUID applicationId, Instant occurredAt, String actor, ApplicationStatus from, ApplicationStatus to, String detail) {
        this.id = UUID.randomUUID();
        this.applicationId = applicationId;
        this.occurredAt = occurredAt;
        this.actor = actor;
        this.fromStatus = from;
        this.toStatus = to;
        this.detail = detail;
    }
}
