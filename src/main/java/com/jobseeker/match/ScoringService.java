package com.jobseeker.match;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiUnavailableException;
import com.jobseeker.common.Json;
import com.jobseeker.job.JobPosting;
import com.jobseeker.job.JobPostingRepository;
import com.jobseeker.resume.CandidateProfile;
import com.jobseeker.resume.ResumeService.ResumeActivated;
import com.jobseeker.resume.ResumeVersion;
import java.util.List;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
public class ScoringService {
    /** Goes up when the skills list changes, so that descriptions already on file are read again. */
    private static final String RULES = "Rules, version 2";
    private static final String ANY_RULES = "Rules";

    private final AiClient ai;
    private final JobAnalyzer analyzer;
    private final Scorer scorer;
    private final JobPostingRepository jobs;

    public ScoringService(AiClient ai, JobAnalyzer analyzer, Scorer scorer, JobPostingRepository jobs) {
        this.ai = ai;
        this.analyzer = analyzer;
        this.scorer = scorer;
        this.jobs = jobs;
    }

    /** Scores with the analysis on file, creating a rule-based one when the description is new or has changed. */
    public JobPosting score(JobPosting job, ResumeVersion resume) {
        return score(job, resume, resume.profile());
    }

    private JobPosting score(JobPosting job, ResumeVersion resume, CandidateProfile profile) {
        if (!job.isDescriptionComplete()) return job;
        boolean outdated = job.getAnalysisEngine() != null && job.getAnalysisEngine().startsWith(ANY_RULES) && !RULES.equals(job.getAnalysisEngine());
        if (outdated || !job.getContentHash().equals(job.getAnalysisHash())) store(job, analyzer.byRules(job.getDescription()), RULES);
        ScoreCard card = scorer.score(job, job.analysis(), profile, job.getCompany());
        job.setScoreJson(Json.write(card));
        job.setMatchScore(card.match().score());
        job.setOverallScore(card.overall());
        job.setScoredResumeId(resume.getId());
        return jobs.save(job);
    }

    public boolean needsAi(JobPosting job) {
        return job.getAnalysisEngine() == null || job.getAnalysisEngine().startsWith(ANY_RULES) || !job.getContentHash().equals(job.getAnalysisHash());
    }

    /** @throws AiUnavailableException when the model gives no usable answer; the rule-based score stays in place */
    public void analyseWithAi(JobPosting job, ResumeVersion resume) {
        JobAnalysis analysis = analyzer.withAi(job);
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
