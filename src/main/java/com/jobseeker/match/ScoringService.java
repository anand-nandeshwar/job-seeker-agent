package com.jobseeker.match;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiUnavailableException;
import com.jobseeker.common.Json;
import com.jobseeker.job.JobPosting;
import com.jobseeker.job.JobPostingRepository;
import com.jobseeker.resume.CandidateProfile;
import com.jobseeker.resume.JobField;
import com.jobseeker.resume.JobTargets;
import com.jobseeker.resume.ResumeService.ResumeActivated;
import com.jobseeker.resume.ResumeVersion;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
public class ScoringService {
    /** Goes up when the skills list changes, so that descriptions already on file are read again. */
    private static final String RULES = "Rules, version 3";
    private static final String ANY_RULES = "Rules";

    private final AiClient ai;
    private final JobAnalyzer analyzer;
    private final Scorer scorer;
    private final JobPostingRepository jobs;
    private final JobTargets targets;

    public ScoringService(AiClient ai, JobAnalyzer analyzer, Scorer scorer, JobPostingRepository jobs, JobTargets targets) {
        this.ai = ai;
        this.analyzer = analyzer;
        this.scorer = scorer;
        this.jobs = jobs;
        this.targets = targets;
    }

    /** Scores with the analysis on file, creating a rule-based one when the description is new or has changed. */
    public JobPosting score(JobPosting job, ResumeVersion resume) {
        return score(job, resume, resume.profile());
    }

    private JobPosting score(JobPosting job, ResumeVersion resume, CandidateProfile profile) {
        if (!job.isDescriptionComplete() && !job.isExcerpt()) return job;
        boolean outdated = job.getAnalysisEngine() != null && job.getAnalysisEngine().startsWith(ANY_RULES) && !RULES.equals(job.getAnalysisEngine());
        if (outdated || !job.getContentHash().equals(job.getAnalysisHash())) store(job, analyzer.byRules(job.getDescription(), job.getCompany().getName()), RULES);
        if (general() && RULES.equals(job.getAnalysisEngine())) {
            // The fixed skill list knows only software, so a score from it would mean nothing here.
            job.setScoreJson(null);
            job.setMatchScore(null);
            job.setOverallScore(null);
            return jobs.save(job);
        }
        ScoreCard card = scorer.score(job, job.analysis(), profile, job.getCompany());
        job.setScoreJson(Json.write(card));
        job.setMatchScore(card.match().score());
        job.setOverallScore(card.overall());
        job.setScoredResumeId(resume.getId());
        return jobs.save(job);
    }

    public boolean general() {
        return targets.current().main() == JobField.GENERAL;
    }

    /** Which jobs AI has not read yet, or, outside software, not against this resume. */
    public Predicate<JobPosting> needsAi(ResumeVersion resume) {
        String readFor = JobAnalyzer.readFor(known(resume));
        return job -> needsAi(job) || readFor != null && !readFor.equals(job.analysis().readFor());
    }

    private Set<String> known(ResumeVersion resume) {
        return general() ? Scorer.evidence(resume.profile()) : Set.of();
    }

    private boolean needsAi(JobPosting job) {
        return job.getAnalysisEngine() == null || job.getAnalysisEngine().startsWith(ANY_RULES) || !job.getContentHash().equals(job.getAnalysisHash());
    }

    /** @throws AiUnavailableException when the model gives no usable answer; the rule-based score stays in place */
    public void analyseWithAi(JobPosting job, ResumeVersion resume) {
        JobAnalysis analysis = analyzer.withAi(job, known(resume));
        if (analysis.requirements().isEmpty()) throw new AiUnavailableException("No verifiable requirements came back");
        store(job, analysis, ai.name());
        score(job, resume);
    }

    @EventListener
    public void onNewResume(ResumeActivated event) {
        rescoreAll(event.resume());
    }

    public void rescoreAll(ResumeVersion resume) {
        CandidateProfile profile = resume.profile();
        List<JobPosting> live = jobs.findLive();
        live.forEach(j -> score(j, resume, profile));
    }

    private static void store(JobPosting job, JobAnalysis analysis, String engine) {
        job.setAnalysisJson(Json.write(analysis));
        job.setAnalysisHash(job.getContentHash());
        job.setAnalysisEngine(engine);
    }
}
