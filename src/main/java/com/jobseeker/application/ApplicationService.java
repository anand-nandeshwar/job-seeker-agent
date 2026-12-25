package com.jobseeker.application;

import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.config.AgentProperties;
import com.jobseeker.job.BoardClient;
import com.jobseeker.job.BoardProvider;
import com.jobseeker.job.JobIntake;
import com.jobseeker.job.JobPosting;
import com.jobseeker.job.JobPostingRepository;
import com.jobseeker.resume.ResumeService;
import com.jobseeker.resume.ResumeVersion;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The application workflow. There is deliberately no code here, or anywhere else, that submits an application: the user
 * approves a package, applies on the employer's page, and records the confirmation.
 */
@Service
public class ApplicationService {
    /** The actor recorded for automatic work. Must differ from any sign-in name: this actor may never approve. */
    public static final String AGENT = "automatic search";

    private final JobApplicationRepository applications;
    private final ApplicationEventRepository events;
    private final JobPostingRepository jobs;
    private final ResumeService resumes;
    private final PackageBuilder builder;
    private final ResumeDocument documents;
    private final BoardClient boards;
    private final JobIntake intake;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final AgentProperties properties;

    public ApplicationService(JobApplicationRepository applications, ApplicationEventRepository events, JobPostingRepository jobs,
                              ResumeService resumes, PackageBuilder builder, ResumeDocument documents, BoardClient boards,
                              JobIntake intake, TransactionTemplate tx, Clock clock, AgentProperties properties) {
        this.applications = applications;
        this.events = events;
        this.jobs = jobs;
        this.resumes = resumes;
        this.builder = builder;
        this.documents = documents;
        this.boards = boards;
        this.intake = intake;
        this.tx = tx;
        this.clock = clock;
        this.properties = properties;
    }

    public JobApplication get(UUID id) {
        return applications.findById(id).orElseThrow(() -> new UserFacingException("That application no longer exists."));
    }

    public List<JobApplication> all() {
        return applications.findAllByOrderByUpdatedAtDesc();
    }

    public List<ApplicationEvent> history(UUID id) {
        return events.findByApplicationIdOrderByOccurredAtDesc(id);
    }

    /** Puts a job on the tracker without preparing anything. */
    public JobApplication track(UUID jobId, String actor) {
        JobPosting job = job(jobId);
        return applications.findByFingerprint(job.getFingerprint()).orElseGet(() -> create(job, ApplicationStatus.SHORTLISTED, actor));
    }

    /** Drafts the full package and queues it for approval. */
    public synchronized JobApplication prepare(UUID jobId, String actor) {
        JobPosting job = job(jobId);
        ResumeVersion resume = resumes.requireActive();
        JobApplication existing = applications.findByFingerprint(job.getFingerprint()).orElse(null);
        if (existing != null && existing.getStatus().submitted()) {
            throw new UserFacingException("You have already applied for this position at " + job.getCompany().getName() + ". I will not prepare a duplicate.");
        }
        if (!job.isDescriptionComplete()) throw new UserFacingException("Please add the job description first. I cannot prepare an application without it.");
        requireOpen(job);
        JobApplication app = existing == null ? create(job, ApplicationStatus.UNDER_REVIEW, actor) : existing;
        ApplicationPackage pack = builder.build(job, resume);
        app.setResumeVersionId(resume.getId());
        app.setTailoredResumePath(null);
        if (pack.tailoredResume() != null) {
            Path file = properties.dataDir().resolve("applications").resolve(app.getId().toString())
                    .resolve("resume-" + clock.instant().toEpochMilli() + ".docx");
            try {
                documents.write(pack.tailoredResume(), resume.profile(), file);
                app.setTailoredResumePath(file.toString());
            } catch (IOException e) {
                throw new UserFacingException("The tailored resume could not be saved.", e);
            }
        }
        setPackage(app, pack);
        return move(app, ApplicationStatus.APPROVAL_PENDING, actor, "Package prepared by " + pack.preparedBy());
    }

    public JobApplication editCoverLetter(UUID id, String text, String actor) {
        JobApplication app = get(id);
        requirePackage(app);
        if (app.getStatus() != ApplicationStatus.APPROVAL_PENDING && app.getStatus() != ApplicationStatus.READY_TO_APPLY) {
            throw new UserFacingException("The cover letter can only be changed before you apply.");
        }
        if (Texts.blank(text)) throw new UserFacingException("The cover letter is empty.");
        setPackage(app, app.pack().withCoverLetter(text.replace("\r\n", "\n").strip()));
        return move(app, ApplicationStatus.APPROVAL_PENDING, actor, "Cover letter edited; approval is needed again");
    }

    /**
     * Puts changed settings into every package still waiting for approval. An approved package stays exactly as approved.
     *
     * @return how many packages changed
     */
    public int refreshAnswers(String actor) {
        int changed = 0;
        for (JobApplication app : all()) {
            if (app.getStatus() != ApplicationStatus.APPROVAL_PENDING || app.getPackageJson() == null) continue;
            ApplicationPackage pack = app.pack().withAnswers(builder.settingsAnswers());
            if (pack.equals(app.pack())) continue;
            setPackage(app, pack);
            move(app, ApplicationStatus.APPROVAL_PENDING, actor, "Form answers updated from the settings");
            changed++;
        }
        return changed;
    }

    /** @param packageHash the version the user was looking at, so a later change can never be approved unseen */
    public JobApplication approve(UUID id, String packageHash, String actor) {
        JobApplication app = get(id);
        requirePackage(app);
        if (app.getStatus() != ApplicationStatus.APPROVAL_PENDING) throw new UserFacingException("This application is not waiting for approval.");
        if (AGENT.equals(actor)) throw new IllegalStateException("The agent cannot approve its own work");
        if (!app.getPackageHash().equals(packageHash)) throw new UserFacingException("This package changed after you opened it. Please review it again.");
        requireOpen(app.getJob());
        app.setApprovedAt(clock.instant());
        app.setApprovedBy(actor);
        app.setApprovedHash(packageHash);
        return move(app, ApplicationStatus.READY_TO_APPLY, actor, "Approved package " + packageHash.substring(0, 12));
    }

    /** Records an application the user has submitted. Needs the proof the portal gave them. */
    public JobApplication markApplied(UUID id, String confirmation, String actor) {
        JobApplication app = get(id);
        if (app.getStatus() != ApplicationStatus.READY_TO_APPLY || app.getApprovedHash() == null || !app.getApprovedHash().equals(app.getPackageHash())) {
            throw new UserFacingException("Please approve the package first.");
        }
        if (Texts.blank(confirmation)) throw new UserFacingException("Please enter what the portal showed you, such as a confirmation number or message.");
        app.setConfirmation(confirmation.strip());
        app.setAppliedAt(clock.instant());
        app.setFollowUpOn(LocalDate.now(clock.withZone(ZoneId.of(properties.search().zone()))).plusDays(properties.application().followUpDays()));
        return move(app, ApplicationStatus.APPLIED, actor, "Confirmation: " + confirmation.strip());
    }

    public JobApplication changeStatus(UUID id, ApplicationStatus next, String actor) {
        JobApplication app = get(id);
        if (!app.getStatus().manualNext().contains(next)) {
            throw new UserFacingException("An application cannot go from \"" + app.getStatus().label + "\" to \"" + next.label + "\" directly.");
        }
        return move(app, next, actor, null);
    }

    public JobApplication updateDetails(UUID id, String recruiter, String interview, String notes, LocalDate followUp, String actor) {
        JobApplication app = get(id);
        app.setRecruiterDetails(Texts.blankToNull(recruiter));
        app.setInterviewDetails(Texts.blankToNull(interview));
        app.setNotes(Texts.blankToNull(notes));
        app.setFollowUpOn(followUp);
        return move(app, app.getStatus(), actor, "Details updated");
    }

    /** Checks with the employer's feed when there is one; closed jobs stop here. */
    private void requireOpen(JobPosting job) {
        if (job.getStatus() == JobPosting.Status.OPEN) {
            boolean open;
            try {
                open = boards.isOpen(BoardProvider.valueOf(job.getSource()), job.getBoardSlug(), job.getExternalId());
            } catch (BoardClient.BoardException e) {
                throw new UserFacingException("I could not confirm that this job is still open. Please try again in a few minutes.", e);
            }
            if (open) {
                job.setLastVerifiedAt(clock.instant());
                jobs.save(job);
            } else {
                intake.close(job);
            }
        }
        if (job.getStatus() == JobPosting.Status.CLOSED) throw new UserFacingException("This job has been closed by the employer.");
    }

    private JobPosting job(UUID id) {
        return jobs.findById(id).orElseThrow(() -> new UserFacingException("That job no longer exists."));
    }

    private JobApplication create(JobPosting job, ApplicationStatus status, String actor) {
        JobApplication app = new JobApplication();
        app.setJob(job);
        app.setFingerprint(job.getFingerprint());
        app.setStatus(status);
        Instant now = clock.instant();
        app.setCreatedAt(now);
        app.setUpdatedAt(now);
        return save(app, new ApplicationEvent(app.getId(), now, actor, null, status, "Added to the tracker"));
    }

    private static void requirePackage(JobApplication app) {
        if (app.getPackageJson() == null) throw new UserFacingException("Please prepare the application first.");
    }

    private static void setPackage(JobApplication app, ApplicationPackage pack) {
        app.setPackageJson(Json.write(pack));
        app.setPackageHash(Texts.sha256(app.getPackageJson()));
        app.setApprovedAt(null);
        app.setApprovedBy(null);
        app.setApprovedHash(null);
    }

    private JobApplication move(JobApplication app, ApplicationStatus to, String actor, String detail) {
        ApplicationStatus from = app.getStatus();
        app.setStatus(to);
        app.setUpdatedAt(clock.instant());
        return save(app, new ApplicationEvent(app.getId(), app.getUpdatedAt(), actor, from, to, detail));
    }

    /** A change and its audit entry are stored together or not at all. */
    private JobApplication save(JobApplication app, ApplicationEvent event) {
        return tx.execute(status -> {
            JobApplication saved = applications.save(app);
            events.save(event);
            return saved;
        });
    }
}
