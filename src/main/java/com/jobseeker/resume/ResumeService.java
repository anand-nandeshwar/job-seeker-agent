package com.jobseeker.resume;

import com.jobseeker.common.DocumentText;
import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.config.AgentProperties;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ResumeService {
    public record ResumeActivated(ResumeVersion resume) {}

    private static final Set<String> TYPES = Set.of("pdf", "doc", "docx", "txt");

    private final ResumeVersionRepository repository;
    private final DocumentText documents;
    private final ResumeProfiler profiler;
    private final RoleRecommender roles;
    private final ApplicationEventPublisher events;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final Path folder;

    public ResumeService(ResumeVersionRepository repository, DocumentText documents, ResumeProfiler profiler, RoleRecommender roles,
                         ApplicationEventPublisher events, TransactionTemplate tx, Clock clock, AgentProperties properties) {
        this.repository = repository;
        this.documents = documents;
        this.profiler = profiler;
        this.roles = roles;
        this.events = events;
        this.tx = tx;
        this.clock = clock;
        this.folder = properties.dataDir().resolve("resumes");
    }

    public Optional<ResumeVersion> active() {
        return repository.findFirstByActiveTrue();
    }

    public ResumeVersion requireActive() {
        return active().orElseThrow(() -> new UserFacingException("Please upload your resume first. Everything else is built from it."));
    }

    public List<ResumeVersion> history() {
        return repository.findAllByOrderByUploadedAtDesc();
    }

    /** Stores an untouched, read-only copy, then profiles it. Uploading the same file again re-activates and re-reads it. */
    public synchronized ResumeVersion upload(String filename, byte[] content) {
        String ext = DocumentText.extension(filename, TYPES);
        String sha = Texts.sha256(content);
        Path stored = folder.resolve(sha + "." + ext);
        try {
            Files.createDirectories(folder);
            if (Files.notExists(stored)) {
                Files.write(stored, content);
                stored.toFile().setReadOnly();
            }
        } catch (IOException e) {
            throw new UserFacingException("The resume could not be saved in " + folder.toAbsolutePath(), e);
        }
        String text = documents.extract(stored);
        CandidateProfile profile = profiler.profile(text);
        List<RoleRecommendation> recommended = roles.recommend(profile);

        Optional<ResumeVersion> previous = active();
        ResumeVersion version = repository.findBySha256(sha).orElseGet(ResumeVersion::new);
        previous.filter(p -> !p.getId().equals(version.getId())).ifPresent(p -> {
            version.setChangeSummary(compare(p.profile(), profile));
            p.setActive(false);
        });
        version.setOriginalFilename(Path.of(filename.replace('\\', '/')).getFileName().toString());
        version.setSha256(sha);
        version.setStoredPath(stored.toString());
        version.setTextContent(text);
        version.setProfileJson(Json.write(profile));
        version.setRolesJson(Json.write(recommended));
        version.setActive(true);
        version.setUploadedAt(clock.instant());
        ResumeVersion saved = tx.execute(status -> {
            previous.filter(p -> !p.isActive()).ifPresent(repository::save);
            return repository.save(version);
        });
        events.publishEvent(new ResumeActivated(saved));
        return saved;
    }

    static String compare(CandidateProfile before, CandidateProfile after) {
        Map<String, SkillLevel> old = levels(before);
        Map<String, SkillLevel> now = levels(after);
        List<String> changes = new ArrayList<>();
        String added = now.keySet().stream().filter(s -> !old.containsKey(s)).sorted().collect(Collectors.joining(", "));
        String removed = old.keySet().stream().filter(s -> !now.containsKey(s)).sorted().collect(Collectors.joining(", "));
        String changed = now.entrySet().stream().filter(e -> old.containsKey(e.getKey()) && old.get(e.getKey()) != e.getValue())
                .map(e -> e.getKey() + " (" + old.get(e.getKey()).label + " to " + e.getValue().label + ")").sorted()
                .collect(Collectors.joining(", "));
        if (!added.isEmpty()) changes.add("New skills: " + added);
        if (!removed.isEmpty()) changes.add("No longer in the resume: " + removed);
        if (!changed.isEmpty()) changes.add("Changed level: " + changed);
        if (before.totalYears() != null && after.totalYears() != null && !before.totalYears().equals(after.totalYears())) {
            changes.add("Experience: " + before.totalYears() + " to " + after.totalYears() + " years");
        }
        return changes.isEmpty() ? "No change in skills or experience" : String.join(". ", changes);
    }

    private static Map<String, SkillLevel> levels(CandidateProfile p) {
        return p.skills().stream().collect(Collectors.toMap(CandidateProfile.SkillEvidence::skill, CandidateProfile.SkillEvidence::level, (a, b) -> a));
    }
}
