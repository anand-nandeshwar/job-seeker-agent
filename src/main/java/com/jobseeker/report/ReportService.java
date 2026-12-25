package com.jobseeker.report;

import com.jobseeker.application.ApplicationStatus;
import com.jobseeker.application.JobApplication;
import com.jobseeker.application.JobApplicationRepository;
import com.jobseeker.company.BusinessModel;
import com.jobseeker.company.Company;
import com.jobseeker.company.CompanyRepository;
import com.jobseeker.company.CompanyResearcher.QualityScore;
import com.jobseeker.config.AgentProperties;
import com.jobseeker.job.JobPosting;
import com.jobseeker.job.JobPosting.Status;
import com.jobseeker.job.JobPostingRepository;
import com.jobseeker.match.JobAnalysis;
import com.jobseeker.match.Ranking;
import com.jobseeker.match.ScoreCard;
import com.jobseeker.resume.CandidateProfile;
import com.jobseeker.resume.ResumeVersion;
import com.jobseeker.resume.RoleRecommendation;
import com.jobseeker.resume.SkillLevel;
import com.jobseeker.search.RunLog.Coverage;
import com.jobseeker.search.RunLog.Reach;
import com.jobseeker.search.RunLog.Stats;
import com.jobseeker.search.SearchRun;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Writes the run report in Markdown: a daily summary, then sections A to H. */
@Service
public class ReportService {
    private static final double RELEVANT = 60;

    private final JobPostingRepository jobs;
    private final CompanyRepository companies;
    private final JobApplicationRepository applications;
    private final Clock clock;
    private final AgentProperties properties;
    private final Ranking ranking;

    public ReportService(JobPostingRepository jobs, CompanyRepository companies, JobApplicationRepository applications, Clock clock, AgentProperties properties,
                         Ranking ranking) {
        this.jobs = jobs;
        this.companies = companies;
        this.applications = applications;
        this.clock = clock;
        this.properties = properties;
        this.ranking = ranking;
    }

    /** The facts that make a job worth mentioning again when they change. */
    public static String state(JobPosting j) {
        return j.getStatus() + "|" + (j.getSalaryText() == null ? "" : j.getSalaryText());
    }

    public String write(SearchRun run, ResumeVersion resume, Stats stats, List<Coverage> coverage) {
        List<JobPosting> live = jobs.findLive();
        List<JobPosting> relevant = live.stream().filter(j -> j.getMatchScore() != null && j.getMatchScore() >= RELEVANT)
                .sorted(ranking.bestFirst()).toList();
        List<JobPosting> fresh = relevant.stream().filter(j -> j.getFirstReportedAt() == null).toList();
        List<JobPosting> changed = relevant.stream().filter(j -> j.getFirstReportedAt() != null && !state(j).equals(j.getReportedState())).toList();
        List<JobPosting> repeated = relevant.stream().filter(j -> j.getFirstReportedAt() != null && state(j).equals(j.getReportedState())).toList();
        boolean firstReport = relevant.stream().noneMatch(j -> j.getFirstReportedAt() != null);
        int size = firstReport ? properties.search().initialReportSize() : properties.search().dailyReportSize();
        List<JobPosting> top = fresh.stream().limit(size).toList();
        List<JobApplication> apps = applications.findAllByOrderByUpdatedAtDesc();
        List<Company> all = companies.findAllByOrderByPriorityDescNameAsc();

        Md md = new Md();
        md.line("# Job search report, " + date(run.getStartedAt()));
        summary(md, run, stats, live, relevant, fresh, apps);
        profile(md, resume);
        roles(md, resume.roles());
        companySummary(md, run, all, stats);
        md.line("## D. Best job opportunities");
        md.line("Ranked by Overall Opportunity Score, with postings older than 30 days moved down. Factors nobody could verify are left out of a score and named next to it.");
        if (top.isEmpty()) md.line("No new relevant openings in this run.");
        if (!top.isEmpty()) table(md, top);
        top.forEach(j -> detail(md, j));
        if (!changed.isEmpty()) {
            md.line("### Changed since the last report");
            table(md, changed.stream().limit(size).toList());
        }
        if (!repeated.isEmpty()) {
            md.line("### Reported before and still open");
            md.line(repeated.size() + " in total. The best ten:");
            table(md, repeated.stream().limit(10).toList());
        }
        companyResults(md, all, relevant);
        recommendations(md, all, stats);
        applicationAdvice(md, relevant, live, apps);
        coverage(md, coverage, stats);

        // Only what the report really showed counts as reported.
        Instant now = clock.instant();
        for (JobPosting j : concat(top, changed.stream().limit(size).toList())) {
            if (j.getFirstReportedAt() == null) j.setFirstReportedAt(now);
            j.setReportedState(state(j));
            jobs.save(j);
        }
        return md.toString();
    }

    private void summary(Md md, SearchRun run, Stats s, List<JobPosting> live, List<JobPosting> relevant, List<JobPosting> fresh, List<JobApplication> apps) {
        Predicate<JobPosting> product = j -> j.getCompany().getBusinessModel().product;
        Predicate<JobPosting> service = j -> j.getCompany().getBusinessModel().service();
        LocalDate today = LocalDate.now(clock.withZone(zone()));
        Instant day = clock.instant().minus(Duration.ofDays(1));
        md.line("## Summary");
        md.row("Measure", "Count").rule(2);
        md.row("Open engineering jobs on file", live.size());
        md.row("New in this run", s.added());
        md.row("Posted in the last 24 hours", live.stream().filter(j -> j.getPostedAt() != null && j.getPostedAt().isAfter(day)).count());
        md.row("Relevant (Resume Match 60 or more)", relevant.size());
        md.row("Relevant and not reported before", fresh.size());
        md.row("Relevant at product-based companies", relevant.stream().filter(product).count());
        md.row("Relevant at service-based companies", relevant.stream().filter(service).count());
        for (int t = 1; t <= 4; t++) {
            int tier = t;
            md.row("Relevant at Tier " + t + " companies", relevant.stream().filter(j -> Integer.valueOf(tier).equals(j.getCompany().getTier())).count());
        }
        md.row("Relevant at companies whose tier is not verified", relevant.stream().filter(j -> j.getCompany().getTier() == null).count());
        md.row("Resume Match 85 or more", relevant.stream().filter(j -> j.getMatchScore() >= 85).count());
        md.row("Newly discovered companies", s.newCompanies());
        md.row("Applications prepared in this run", s.prepared());
        md.row("Applications submitted, in total", apps.stream().filter(a -> a.getAppliedAt() != null).count());
        md.row("Applications awaiting approval", count(apps, ApplicationStatus.APPROVAL_PENDING));
        md.row("Recruiter contacts", count(apps, ApplicationStatus.RECRUITER_CONTACTED));
        md.row("Interviews", count(apps, ApplicationStatus.INTERVIEW_SCHEDULED));
        List<JobApplication> due = apps.stream().filter(a -> a.getFollowUpOn() != null && !a.getFollowUpOn().isAfter(today) && a.getStatus().submitted()).toList();
        md.row("Follow-ups due", due.size());
        md.end();
        due.forEach(a -> md.line("- Follow up: " + Md.esc(a.getJob().getTitle()) + " at " + Md.esc(a.getJob().getCompany().getName()) + ", due " + a.getFollowUpOn()));
        md.line("Mode: " + (run.getMode() == SearchRun.Mode.PRIORITY_LIST ? "your company list first, then independent discovery" : "independent discovery") + ".");
    }

    private void profile(Md md, ResumeVersion resume) {
        CandidateProfile p = resume.profile();
        md.line("## A. Candidate profile");
        md.line("Source: " + Md.esc(resume.getOriginalFilename()) + ". Analysis: " + p.engine() + ".");
        if (p.headline() != null) md.line(Md.esc(p.headline()));
        md.line("- Total experience: " + (p.totalYears() == null ? "not stated in the resume" : p.totalYears() + " years"));
        for (SkillLevel level : SkillLevel.values()) {
            String names = p.skills().stream().filter(s -> s.level() == level).map(CandidateProfile.SkillEvidence::skill).collect(Collectors.joining(", "));
            if (!names.isEmpty()) md.line("- " + level.label + ": " + Md.esc(names));
        }
        if (!p.domains().isEmpty()) md.line("- Domains: " + Md.esc(String.join(", ", p.domains())));
        md.line("- Leadership evidence: " + p.leadership().size() + " statements. Architecture evidence: " + p.architecture().size() + " statements.");
        md.line("The full skill matrix with evidence is on the Profile page.");
    }

    private void roles(Md md, List<RoleRecommendation> roles) {
        md.line("## B. Recommended job positions");
        md.row("Position", "Suitability", "Match", "Why", "Gaps", "Preparation").rule(6);
        roles.stream().filter(r -> r.fit() != RoleRecommendation.Fit.NOT_SUITABLE).forEach(r -> md.row(r.title(), r.fit().label, r.matchPercent() + "%", r.why(),
                r.missingSkills().isEmpty() ? "None" : String.join(", ", r.missingSkills()), r.preparation()));
        md.end();
    }

    private void companySummary(Md md, SearchRun run, List<Company> all, Stats stats) {
        List<Company> listed = all.stream().filter(Company::isPriority).toList();
        md.line("## C. Company discovery");
        if (!listed.isEmpty()) {
            md.line("### Your list");
            counts(md, listed);
        }
        md.line(listed.isEmpty() ? "### All employers, found independently" : "### Other employers");
        counts(md, all.stream().filter(c -> !c.isPriority()).toList());
    }

    private static void counts(Md md, List<Company> list) {
        md.row("Measure", "Count").rule(2);
        md.row("Companies", list.size());
        Map<BusinessModel, Long> models = list.stream().collect(Collectors.groupingBy(Company::getBusinessModel, TreeMap::new, Collectors.counting()));
        models.forEach((m, n) -> md.row(m.label, n));
        Map<String, Long> tiers = list.stream().collect(Collectors.groupingBy(Company::tierLabel, TreeMap::new, Collectors.counting()));
        tiers.forEach((t, n) -> md.row("Tier: " + t, n));
        md.row("Successfully searched", list.stream().filter(c -> "Searched".equals(c.getLastSearchStatus())).count());
        md.row("With relevant vacancies", list.stream().filter(c -> c.getLastMatchCount() > 0).count());
        md.row("Searched, no relevant vacancy", list.stream().filter(c -> "Searched".equals(c.getLastSearchStatus()) && c.getLastMatchCount() == 0).count());
        md.row("Need verification (business model or job feed)", list.stream().filter(c -> !c.isModelVerified() || c.hasBoard() && !c.isBoardVerified()).count());
        md.end();
    }

    private void table(Md md, List<JobPosting> list) {
        md.row("#", "Company", "Position", "Type", "Tier (confidence)", "Quality", "Match", "Overall", "Location", "Experience", "Salary", "Posted", "Source", "Application").rule(14);
        int i = 1;
        for (JobPosting j : list) {
            Company c = j.getCompany();
            ScoreCard card = j.scoreCard();
            md.raw(String.valueOf(i++), Md.esc(c.getName()), Md.link(j.getTitle(), j.getUrl()), c.modelLabel(),
                    c.tierLabel() + (c.getTier() == null ? "" : " (" + title(c.getTierConfidence().name()) + ")"), number(c.getQualityScore()),
                    number(j.getMatchScore()), number(j.getOverallScore()) + (card.coverage() < 1 ? " (" + Math.round(card.coverage() * 100) + "% known)" : ""),
                    Md.esc(orUnknown(j.getLocation())), j.analysis().experienceLabel(), Md.esc(j.getSalaryText() == null ? "Not disclosed" : j.getSalaryText()),
                    j.getPostedAt() == null ? "Unknown" : date(j.getPostedAt()), Md.esc(j.sourceLabel()),
                    applications.findByFingerprint(j.getFingerprint()).map(a -> a.getStatus().label).orElse(ApplicationStatus.DISCOVERED.label));
        }
        md.end();
    }

    private void detail(Md md, JobPosting j) {
        Company c = j.getCompany();
        ScoreCard card = j.scoreCard();
        JobAnalysis a = j.analysis();
        md.line("### " + Md.esc(j.getTitle()) + ", " + Md.esc(c.getName()));
        String quality = c.getQualityScore() == null ? "Not researched yet, so there is no quality score." : QualityScore.label(c.getQualityScore()) + " quality ("
                + number(c.getQualityScore()) + ", based on " + Math.round(c.getQualityCoverage() * 100) + "% of the criteria). " + orUnknown(c.getTierJustification());
        md.line("- **Company:** " + Md.esc(quality));
        md.line("- **Match:** " + card.match().label() + ". " + Md.esc(card.match().experience()) + "."
                + (card.match().limit() == null ? "" : " " + card.match().limit()));
        md.line("- **Matching skills:** " + Md.esc(orNone(card.match().matching())));
        md.line("- **Missing must-haves:** " + Md.esc(orNone(card.match().missingMandatory())));
        md.line("- **Missing extras:** " + Md.esc(orNone(card.match().missingOptional())));
        if (!a.responsibilities().isEmpty()) md.line("- **Responsibilities:** " + Md.esc(String.join("; ", a.responsibilities().stream().limit(4).toList())));
        md.line("- **Career growth:** " + (card.careerGrowth() == null ? "Unknown" : "Rated " + number(card.careerGrowth()) + " of 100 from company research"));
        md.line("- **Nature of work:** " + (a.workNature() == JobAnalysis.WorkNature.UNCLEAR ? "Not stated; company type is " + c.modelLabel() : a.workNature().label));
        md.line("- **Risks:** " + Md.esc(risks(j)));
        if (!card.unknownFactors().isEmpty()) md.line("- **" + card.unknownLabel() + "**");
    }

    private String risks(JobPosting j) {
        List<String> out = new java.util.ArrayList<>(j.analysis().risks());
        if (j.getStatus() == Status.UNVERIFIED) out.add("Not confirmed with the employer");
        if (!j.getCompany().isBoardVerified() && j.getStatus() == Status.OPEN) out.add("Job feed matched by company name only");
        if (j.getPostedAt() != null && j.getPostedAt().isBefore(clock.instant().minus(Duration.ofDays(properties.search().freshDays())))) {
            out.add("Posted more than " + properties.search().freshDays() + " days ago, though still open");
        }
        if (j.getCompany().assessment() != null && !j.getCompany().assessment().recentLayoffs().isBlank()) out.add("Layoffs: " + j.getCompany().assessment().recentLayoffs());
        return out.isEmpty() ? "None seen in the posting" : String.join("; ", out);
    }

    private void companyResults(Md md, List<Company> all, List<JobPosting> relevant) {
        Map<UUID, List<JobPosting>> byCompany = relevant.stream().collect(Collectors.groupingBy(j -> j.getCompany().getId()));
        md.line("## E. Results by company");
        md.row("Company", "Priority", "Search status", "Relevant openings", "Best match").rule(5);
        all.stream().sorted(Comparator.comparing((Company c) -> !c.isPriority()).thenComparing(c -> -c.getLastMatchCount()).thenComparing(Company::getName)).forEach(c -> {
            List<JobPosting> mine = byCompany.getOrDefault(c.getId(), List.of());
            md.raw(Md.esc(c.getName()), c.isPriority() ? "Yes" : "", Md.esc(c.getLastSearchStatus() == null ? "Not searched" : c.getLastSearchStatus()),
                    String.valueOf(mine.size()), mine.stream().max(Comparator.comparing(JobPosting::getMatchScore))
                            .map(j -> Md.link(j.getTitle(), j.getUrl()) + " (" + number(j.getMatchScore()) + ")").orElse(""));
        });
        md.end();
    }

    private void recommendations(Md md, List<Company> all, Stats stats) {
        md.line("## F. New employers");
        List<Company> found = all.stream().filter(c -> stats.newCompanyIds().contains(c.getId())).toList();
        if (found.isEmpty()) md.line("No new employers in this run.");
        found.forEach(c -> md.line("- **" + Md.esc(c.getName()) + "** (" + c.modelLabel() + "): " + Md.esc(orUnknown(c.getDiscoveryReason()))));
        if (!stats.leads().isEmpty()) {
            md.line("### Openings seen on the web, not verified or scored");
            stats.leads().forEach(l -> md.line("- " + Md.link(l.title() + " at " + l.company(), l.url()) + ", " + Md.esc(l.location())));
        }
    }

    private void applicationAdvice(Md md, List<JobPosting> relevant, List<JobPosting> live, List<JobApplication> apps) {
        Map<String, JobApplication> byJob = apps.stream().collect(Collectors.toMap(JobApplication::getFingerprint, Function.identity()));
        List<JobPosting> open = relevant.stream().filter(j -> !byJob.containsKey(j.getFingerprint())).toList();
        int bar = properties.application().autoPrepareMinMatch();
        md.line("## G. Application recommendations");
        bullets(md, "Apply first (approved or strongest match)", concat(
                apps.stream().filter(a -> a.getStatus() == ApplicationStatus.READY_TO_APPLY).map(JobApplication::getJob).toList(),
                open.stream().filter(j -> j.getMatchScore() >= bar && j.scoreCard().match().missingMandatory().isEmpty()).toList()));
        bullets(md, "Worth a tailored resume", open.stream().filter(j -> j.getMatchScore() >= 70 && (j.getMatchScore() < bar || !j.scoreCard().match().missingMandatory().isEmpty())).toList());
        bullets(md, "Prepare first", open.stream().filter(j -> j.getMatchScore() < 70).toList());
        bullets(md, "Waiting for your approval", apps.stream().filter(a -> a.getStatus() == ApplicationStatus.APPROVAL_PENDING).map(JobApplication::getJob).toList());
        bullets(md, "Already submitted", apps.stream().filter(a -> a.getAppliedAt() != null).map(JobApplication::getJob).toList());
        md.line("**Not recommended:** " + live.stream().filter(j -> j.getMatchScore() != null && j.getMatchScore() < RELEVANT).count()
                + " openings scored below 60. **Not enough information to score:** " + live.stream().filter(j -> j.getMatchScore() == null).count() + ".");
    }

    private static void bullets(Md md, String title, List<JobPosting> list) {
        md.line("**" + title + ":** " + (list.isEmpty() ? "none" : list.size()));
        list.stream().limit(10).forEach(j -> md.line("- " + Md.link(j.getTitle(), j.getUrl()) + " at " + Md.esc(j.getCompany().getName()) + ", match " + number(j.getMatchScore())));
    }

    private void coverage(Md md, List<Coverage> list, Stats s) {
        md.line("## H. Search coverage");
        for (Reach reach : Reach.values()) {
            List<Coverage> part = list.stream().filter(c -> c.reach() == reach).toList();
            if (part.isEmpty()) continue;
            md.line("### " + switch (reach) {
                case SEARCHED -> "Searched and verified";
                case FAILED -> "Could not be reached";
                case NOT_SEARCHED -> "Not searched by the agent";
            });
            md.row("Source", "Kind", "Result").rule(3);
            part.forEach(c -> md.raw(c.link() == null ? Md.esc(c.source()) : Md.link(c.source(), c.link()), c.kind(), Md.esc(c.detail())));
            md.end();
        }
        if (!s.limits().isEmpty()) {
            md.line("### Incomplete steps");
            s.limits().forEach(l -> md.line("- " + Md.esc(l)));
        }
        md.line("AI read " + s.analysedByAi() + " job descriptions and researched " + s.researched() + " companies in this run, using "
                + String.format(Locale.ENGLISH, "%,d", s.tokens()) + " tokens and " + s.webSearches() + " web searches.");
    }

    private static <T> List<T> concat(Collection<T> a, Collection<T> b) {
        return java.util.stream.Stream.concat(a.stream(), b.stream()).distinct().toList();
    }

    private static long count(List<JobApplication> apps, ApplicationStatus s) {
        return apps.stream().filter(a -> a.getStatus() == s).count();
    }

    private ZoneId zone() {
        return ZoneId.of(properties.search().zone());
    }

    private String date(Instant i) {
        return DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH).withZone(zone()).format(i);
    }

    private static String number(Double d) {
        return d == null ? "Unknown" : d % 1 == 0 ? String.valueOf(d.longValue()) : d.toString();
    }

    private static String title(String s) {
        return s.charAt(0) + s.substring(1).toLowerCase();
    }

    private static String orUnknown(String s) {
        return s == null || s.isBlank() ? "Not stated" : s;
    }

    private static String orNone(List<String> l) {
        return l.isEmpty() ? "none" : String.join(", ", l);
    }
}
