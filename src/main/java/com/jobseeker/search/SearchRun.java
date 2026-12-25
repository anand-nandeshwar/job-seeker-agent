package com.jobseeker.search;

import com.jobseeker.common.Json;
import com.jobseeker.search.RunLog.Coverage;
import com.jobseeker.search.RunLog.Phase;
import com.jobseeker.search.RunLog.Stats;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
public class SearchRun {
    public enum Trigger { MANUAL, DAILY }

    public enum Mode { INTELLIGENCE, PRIORITY_LIST }

    public enum Status { RUNNING, COMPLETED, FAILED, INTERRUPTED }

    @Id
    private UUID id = UUID.randomUUID();
    @Enumerated(EnumType.STRING)
    private Trigger triggerType;
    @Enumerated(EnumType.STRING)
    private Mode mode;
    @Enumerated(EnumType.STRING)
    private Status status;
    private Instant startedAt;
    private Instant finishedAt;
    private String phasesJson;
    private String coverageJson;
    private String statsJson;
    private String reportMarkdown;
    private String error;

    public List<Phase> phases() {
        return phasesJson == null ? List.of() : Json.read(phasesJson, new TypeReference<List<Phase>>() {});
    }

    public List<Coverage> coverage() {
        return coverageJson == null ? List.of() : Json.read(coverageJson, new TypeReference<List<Coverage>>() {});
    }

    public Stats stats() {
        return Json.read(statsJson, Stats.class);
    }
}
