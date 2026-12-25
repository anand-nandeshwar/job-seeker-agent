package com.jobseeker.resume;

import com.jobseeker.common.Json;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.Setter;
import tools.jackson.core.type.TypeReference;

@Entity
@Getter
@Setter
public class ResumeVersion {
    @Id
    private UUID id = UUID.randomUUID();
    private String originalFilename;
    private String sha256;
    private String storedPath;
    private String textContent;
    private String profileJson;
    private String rolesJson;
    private String changeSummary;
    private boolean active;
    private Instant uploadedAt;

    public CandidateProfile profile() {
        return Json.read(profileJson, CandidateProfile.class);
    }

    public List<RoleRecommendation> roles() {
        return rolesJson == null ? List.of() : Json.read(rolesJson, new TypeReference<List<RoleRecommendation>>() {});
    }
}
