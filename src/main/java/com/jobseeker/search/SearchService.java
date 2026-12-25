package com.jobseeker.search;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiUnavailableException;
import com.jobseeker.application.ApplicationService;
import com.jobseeker.application.JobApplicationRepository;
import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.company.BusinessModel;
import com.jobseeker.company.Company;
import com.jobseeker.company.Company.Origin;
import com.jobseeker.company.CompanyRepository;
import com.jobseeker.company.CompanyResearcher;
import com.jobseeker.company.CompanyService;
import com.jobseeker.config.AgentProperties;
import com.jobseeker.config.UserPreferences;
import com.jobseeker.job.AdzunaClient;
import com.jobseeker.job.BoardClient;
import com.jobseeker.job.BoardProvider;
import com.jobseeker.job.JobIntake;
import com.jobseeker.job.JobPosting;
import com.jobseeker.job.JobPosting.Status;
import com.jobseeker.job.JobPostingRepository;
import com.jobseeker.job.RawJob;
import com.jobseeker.match.Ranking;
import com.jobseeker.match.ScoringService;
import com.jobseeker.report.ReportService;
import com.jobseeker.resume.CandidateProfile;
import com.jobseeker.resume.JobTargets;
import com.jobseeker.resume.ResumeService;
import com.jobseeker.resume.ResumeVersion;
import com.jobseeker.search.RunLog.Coverage;
import com.jobseeker.search.RunLog.Lead;
import com.jobseeker.search.RunLog.Phase;
import com.jobseeker.search.RunLog.PhaseStatus;
import com.jobseeker.search.RunLog.Reach;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Runs the search from start to finish. One run at a time; a failing source is reported and never stops the rest. */
@Service
public class SearchService {
    private static final Logger log = LoggerFactory.getLogger(SearchService.class);
    /** From this Resume Match upwards an opening counts as relevant for a company. */
    public static final double RELEVANT = 60;
    private static final int MOST_SEARCH_TITLES = 6;
    private static final int MOST_SEARCH_CITIES = 3;
    private static final Duration BOARD_LOOKUP_TTL = Duration.ofDays(7);

    private final ResumeService resumes;
    private final CompanyService companies;
    private final CompanyRepository companyRepository;
    private final CompanyResearcher researcher;
    private final EmployerDiscovery discovery;
    private final BoardClient boards;
    private final JobIntake intake;
    private final JobPostingRepository jobs;
    private final ScoringService scoring;
    private final ApplicationService applications;
    private final JobApplicationRepository applicationRepository;
    private final ReportService reports;
    private final SearchRunRepository runs;
    private final AiClient ai;
    private final Clock clock;
    private final AgentProperties properties;
    private final UserPreferences user;
    private final Ranking ranking;
    private final JobTargets targets;
    private final AdzunaClient adzuna;
    private final AtomicBoolean busy = new AtomicBoolean();
    private final AtomicBoolean rescoreWanted = new AtomicBoolean();

    public SearchService(ResumeService resumes, CompanyService companies, CompanyRepository companyRepository, CompanyResearcher researcher,
                         EmployerDiscovery discovery, BoardClient boards, JobIntake intake, JobPostingRepository jobs, ScoringService scoring,
                         ApplicationService applications, JobApplicationRepository applicationRepository, ReportService reports,
                         SearchRunRepository runs, AiClient ai, Clock clock, AgentProperties properties,
                         UserPreferences user, Ranking ranking, JobTargets targets, AdzunaClient adzuna) {
        this.resumes = resumes;
        this.companies = companies;
        this.companyRepository = companyRepository;
        this.researcher = researcher;
        this.discovery = discovery;
        this.boards = boards;
        this.intake = intake;
        this.jobs = jobs;
        this.scoring = scoring;
        this.applications = applications;
        this.applicationRepository = applicationRepository;
        this.reports = reports;
        this.runs = runs;
        this.ai = ai;
        this.clock = clock;
        this.properties = properties;
        this.user = user;
        this.ranking = ranking;
        this.targets = targets;
        this.adzuna = adzuna;
    }

    @EventListener(ApplicationReadyEvent.class)
    void closeInterruptedRuns() {
        for (SearchRun run : runs.findByStatus(SearchRun.Status.RUNNING)) {
            run.setStatus(SearchRun.Status.INTERRUPTED);
            run.setFinishedAt(clock.instant());
            run.setError("The application stopped during this run");
            runs.save(run);
        }
    }

    @Scheduled(cron = "${agent.search.cron}", zone = "${agent.search.zone}")
    void daily() {
        if (!properties.search().scheduleEnabled()) return;
        if (resumes.active().isEmpty()) {
            log.info("Daily search skipped: no resume has been uploaded");
            return;
        }
        try {
            start(SearchRun.Trigger.DAILY);
        } catch (UserFacingException e) {
            log.info("Daily search skipped: {}", e.getMessage());
        }
    }

    public Optional<SearchRun> latest() {
        return runs.findFirstByOrderByStartedAtDesc();
    }

    /** Starts a run in the background. */
    public SearchRun start(SearchRun.Trigger trigger) {
        ResumeVersion resume = resumes.requireActive();
        if (targets.current().empty()) {
            throw new UserFacingException("I could not tell from your resume which jobs to look for. Please add job titles under Settings, then search again."
                    + (ai.enabled() ? "" : " Without AI I only recognise software work. For any other profession, also turn on AI there and upload your resume again."));
        }
        if (!busy.compareAndSet(false, true)) throw new UserFacingException("A search is already running.");
        SearchRun run;
        try {
            run = new SearchRun();
            run.setTriggerType(trigger);
            run.setMode(companyRepository.findByPriorityTrue().isEmpty() ? SearchRun.Mode.INTELLIGENCE : SearchRun.Mode.PRIORITY_LIST);
            run.setStatus(SearchRun.Status.RUNNING);
            run.setStartedAt(clock.instant());
            run = runs.save(run);
        } catch (RuntimeException e) {
            busy.set(false);
            throw e;
        }
        SearchRun started = run;
        Thread.ofVirtual().name("search-run").start(() -> {
            try {
                execute(started, resume);
            } finally {
                busy.set(false);
                rescoreIfWanted();
            }
        });
        return run;
    }

    /**
     * Scores every job again after the settings changed. A run and a rescore would overwrite each other's work, so during a
     * run this waits until the run has ended.
     *
     * @return false when it has to wait
     */
    public boolean rescore() {
        rescoreWanted.set(true);
        return rescoreIfWanted();
    }

    private boolean rescoreIfWanted() {
        while (rescoreWanted.get()) {
            if (!busy.compareAndSet(false, true)) return false;
            try {
                if (rescoreWanted.getAndSet(false)) resumes.active().ifPresent(scoring::rescoreAll);
            } finally {
                busy.set(false);
            }
        }
        return true;
    }

    private void execute(SearchRun run, ResumeVersion resume) {
        RunLog out = new RunLog();
        try {
            ai.startMeter();
            search(run, resume, out);
            run.setStatus(SearchRun.Status.COMPLETED);
        } catch (RuntimeException e) {
            log.error("Search run failed", e);
            run.setStatus(SearchRun.Status.FAILED);
            run.setError("The run stopped because of an unexpected error. Details are in the log file.");
        }
        run.setFinishedAt(clock.instant());
        save(run, out);
    }

    private void search(SearchRun run, ResumeVersion resume, RunLog out) {
        CandidateProfile profile = resume.profile();
        done(run, out, 1, "Read the resume", resume.getOriginalFilename());
        done(run, out, 2, "Build the candidate profile", profile.engine());
        done(run, out, 3, "Create the skill matrix", profile.skills().size() + " skills with evidence");
        done(run, out, 4, "Find suitable job titles", "Collecting jobs for: " + String.join(", ", targets.current().titles()));

        List<Company> priority = companyRepository.findByPriorityTrue();
        done(run, out, 5, "Check for a company list", priority.isEmpty() ? "None; discovering employers independently" : priority.size() + " priority companies");

        if (priority.isEmpty()) {
            phase(run, out, 6, "Search the listed companies first", PhaseStatus.SKIPPED, "No list uploaded");
        } else {
            begin(run, out, 6, "Search the listed companies first");
            locateBoards(priority);
            searchBoards(priority, out);
            done(run, out, 6, "Search the listed companies first", "Done");
        }

        begin(run, out, 7, "Discover more employers");
        phase(run, out, 7, "Discover more employers", ai.enabled() && ai.searchesWeb() ? PhaseStatus.DONE : PhaseStatus.PARTIAL, discover(profile, out));

        // Employers first seen in a job alert may publish the full posting on a feed I can read.
        locateBoards(companyRepository.findAll().stream().filter(c -> c.getOrigin() == Origin.PORTAL && !c.isPriority()).toList());

        phase(run, out, 8, "Search career pages and portals", PhaseStatus.RUNNING, "Reading the job feeds. This can take a few minutes");
        searchBoards(companyRepository.findAllByOrderByPriorityDescNameAsc().stream().filter(c -> !c.isPriority()).toList(), out);
        searchService(out);
        String topRole = targets.current().titles().getFirst();
        Portals.links(topRole).forEach((name, link) -> out.coverage.add(new Coverage(name, "Portal", Reach.NOT_SEARCHED,
                "No public feed for candidates. Import its job alert emails, or open the link and paste interesting jobs into the agent", link)));
        phase(run, out, 8, "Search career pages and portals", PhaseStatus.PARTIAL,
                out.found + " suitable openings found; portals need your own sign-in");

        begin(run, out, 9, "Extract and verify job descriptions");
        List<JobPosting> live = jobs.findLive();
        scoring.rescoreAll(resume);
        done(run, out, 9, "Extract and verify job descriptions", live.size() + " open positions on file");

        begin(run, out, 10, "Classify companies and assign tiers");
        analyse(resume, out);
        research(out);
        PhaseStatus aiStatus = !ai.enabled() || !ai.searchesWeb() ? PhaseStatus.SKIPPED : out.limits.isEmpty() ? PhaseStatus.DONE : PhaseStatus.PARTIAL;
        String aiNote = !ai.enabled() ? "Needs AI; tiers stay \"Not verified\""
                : ai.searchesWeb() ? out.researched + " companies researched this run" : "The free model cannot search the web; tiers stay \"Not verified\"";
        phase(run, out, 10, "Classify companies and assign tiers", aiStatus, aiNote);
        phase(run, out, 11, "Research company quality", aiStatus, aiNote);

        scoring.rescoreAll(resume);
        done(run, out, 12, "Calculate resume match", out.analysed + " descriptions read by AI, the rest by rules");
        done(run, out, 13, "Calculate overall opportunity", "Unknown factors are left out and disclosed");
        done(run, out, 14, "Remove duplicate and closed jobs", out.closed + " closed or no longer matching your job titles since the last run");
        List<JobPosting> ranked = ranked();
        countMatches(ranked);
        done(run, out, 15, "Rank and shortlist", ranked.stream().filter(j -> j.getMatchScore() >= RELEVANT).count() + " relevant positions");

        begin(run, out, 16, "Prepare applications");
        prepare(ranked, out);
        done(run, out, 16, "Prepare applications", out.prepared + " prepared, waiting for your approval");
        phase(run, out, 17, "Approve and submit", PhaseStatus.SKIPPED, "Always yours: approve, apply on the employer's page, record the confirmation");
        done(run, out, 18, "Update the tracker", applicationRepository.count() + " applications tracked");
        done(run, out, 19, "Write the report", "Ready");
        run.setReportMarkdown(reports.write(run, resume, out.stats(tokens(), ai.usage().webSearches()), out.coverage));
    }

    /** Best first. Jobs without a score are left out: there is nothing to rank them on. */
    private List<JobPosting> ranked() {
        return jobs.findLive().stream().filter(j -> j.getOverallScore() != null)
                .sorted(ranking.bestFirst()).toList();
    }

    private void locateBoards(List<Company> list) {
        Instant retry = clock.instant().minus(BOARD_LOOKUP_TTL);
        inParallel(list.stream().filter(c -> !c.hasBoard() && (c.getLastSearchedAt() == null || c.getLastSearchedAt().isBefore(retry))).toList(), c -> {
            companies.locateBoard(c);
            return null;
        });
    }

    private record Feed(List<RawJob> jobs, String problem) {}

    private void searchBoards(List<Company> list, RunLog out) {
        Map<Company, Feed> feeds = new LinkedHashMap<>();
        // A job the user applied for or is considering stays on file even when the job titles have changed since.
        Set<String> tracked = applicationRepository.findAll().stream().map(a -> a.getJob().getCompany().getId() + a.getJob().getTitle()).collect(Collectors.toSet());
        // Different platforms at the same time, but only one request at a time to each.
        Map<BoardProvider, List<Company>> byProvider = list.stream().filter(Company::hasBoard)
                .collect(Collectors.groupingBy(Company::getBoardProvider, LinkedHashMap::new, Collectors.toList()));
        inParallel(new ArrayList<>(byProvider.values()), group -> {
            Map<Company, Feed> part = new LinkedHashMap<>();
            for (Company c : group) {
                try {
                    part.put(c, new Feed(boards.fetch(c.getBoardProvider(), c.getBoardSlug(), (title, place) -> intake.wanted(title, place) || tracked.contains(c.getId() + title) && intake.suitablePlace(place)), null));
                } catch (BoardClient.BoardException e) {
                    part.put(c, new Feed(null, e.missing() ? "The job feed no longer exists" : e.getMessage()));
                }
            }
            return part;
        }).forEach(feeds::putAll);

        for (Company c : list) {
            Feed feed = feeds.get(c);
            c.setLastSearchedAt(clock.instant());
            if (feed == null) {
                if (c.getLastSearchStatus() == null) c.setLastSearchStatus("No public job feed known; check its careers page");
                out.coverage.add(new Coverage(c.getName(), "Employer", Reach.NOT_SEARCHED, c.getLastSearchStatus(), c.getCareersUrl()));
            } else if (feed.problem() != null) {
                c.setLastSearchStatus(feed.problem());
                out.coverage.add(new Coverage(c.getName(), "Employer job feed", Reach.FAILED, feed.problem(), c.getCareersUrl()));
            } else {
                JobIntake.Synced synced = intake.sync(c, feed.jobs());
                out.newJobs.addAll(synced.added());
                synced.live().stream().filter(j -> j.getReportedState() != null && !j.getReportedState().equals(ReportService.state(j)))
                        .forEach(j -> out.changedJobs.add(j.getId()));
                out.found += synced.live().size();
                out.closed += synced.closed();
                c.setLastSearchStatus("Searched");
                out.coverage.add(new Coverage(c.getName(), "Employer job feed (" + c.getBoardProvider().label + ")", Reach.SEARCHED,
                        synced.live().size() + " suitable openings in India" + (c.isBoardVerified() ? "" : "; the feed matches by name only, please verify the employer"), null));
            }
            companyRepository.save(c);
        }
    }

    private String discover(CandidateProfile profile, RunLog out) {
        boolean first = companyRepository.count() == companyRepository.findByPriorityTrue().size();
        companies.ensureStarters();
        String starters = first ? "Starter employers added. " : "";
        if (!ai.enabled()) return starters + "Web discovery needs AI, so only known employers were searched";
        if (!ai.searchesWeb()) return starters + "The free model cannot search the web, so only known employers were searched";
        try {
            EmployerDiscovery.Found found = discovery.discover(profile, targets.current().titles(), user.current().locations(),
                    companyRepository.findAll().stream().map(Company::getName).toList());
            for (EmployerDiscovery.Employer e : found.employers()) {
                long before = companyRepository.count();
                Company c = companies.findOrCreate(e.name(), Origin.DISCOVERED);
                if (companyRepository.count() > before) {
                    out.newCompanies.add(c.getId());
                    c.setDiscoveryReason(e.reason());
                    c.setBusinessModel(e.businessModel() == null ? BusinessModel.UNKNOWN : e.businessModel());
                    Texts.safeUrl(e.careersUrl()).ifPresent(c::setCareersUrl);
                    companyRepository.save(c);
                }
                companies.attachBoard(c, e.jobBoardUrl());
                companies.attachBoard(c, e.careersUrl());
                if (!c.hasBoard()) companies.locateBoard(c);
            }
            for (EmployerDiscovery.Opening o : found.openings()) {
                Company c = companies.findOrCreate(o.company(), Origin.DISCOVERED);
                companies.attachBoard(c, o.url());
                if (BoardProvider.fromUrl(o.url()).isEmpty()) out.leads.add(new Lead(o.company(), o.title(), o.location(), o.url()));
            }
            out.coverage.add(new Coverage("Open web", "Web search", Reach.SEARCHED, found.employers().size() + " employers and " + found.openings().size() + " openings with a source page", null));
            return starters + out.newCompanies.size() + " new employers found by web search";
        } catch (AiUnavailableException e) {
            out.limits.add("Employer discovery: " + e.getMessage());
            out.coverage.add(new Coverage("Open web", "Web search", Reach.FAILED, e.getMessage(), null));
            return starters + "Web discovery failed: " + e.getMessage();
        }
    }

    /** One request for each title and city, within a limit that suits a free plan. */
    private void searchService(RunLog out) {
        if (!adzuna.enabled()) {
            out.coverage.add(new Coverage("Adzuna", "Job search service", Reach.NOT_SEARCHED, "Add your own free Adzuna key under Settings to search jobs of every profession", null));
            return;
        }
        List<String> titles = targets.current().titles().stream().map(JobTargets::searchWords).map(t -> t.toLowerCase(java.util.Locale.ROOT)).distinct().limit(MOST_SEARCH_TITLES).toList();
        List<String> cities = user.current().locations().isEmpty() ? List.of("") : user.current().locations().stream().limit(MOST_SEARCH_CITIES).toList();
        Set<java.util.UUID> found = new java.util.HashSet<>();
        String problem = null;
        search:
        for (String title : titles) {
            for (String city : cities) {
                try {
                    for (AdzunaClient.Ad ad : adzuna.search(title, city).ads()) {
                        if (!intake.wanted(ad.job().title(), ad.job().location())) continue;
                        Company employer;
                        try {
                            employer = companies.findOrCreate(ad.company(), Origin.JOB_SEARCH);
                        } catch (UserFacingException e) {
                            continue;
                        }
                        JobIntake.Found f = intake.addFromSearch(employer, ad.job());
                        found.add(f.job().getId());
                        if (f.added() && f.job().getDuplicateOf() == null) out.newJobs.add(f.job().getId());
                    }
                } catch (AdzunaClient.SearchException e) {
                    problem = e.getMessage();
                    break search;
                }
            }
        }
        if (problem == null) out.closed += intake.closeStale(applicationRepository.findAll().stream().map(a -> a.getJob().getId()).collect(Collectors.toSet()));
        out.found += found.size();
        out.coverage.add(new Coverage("Adzuna", "Job search service", problem == null ? Reach.SEARCHED : Reach.FAILED,
                found.size() + " suitable openings in India" + (problem == null ? "" : ". Stopped early: " + problem), "https://www.adzuna.in"));
    }

    private void analyse(ResumeVersion resume, RunLog out) {
        if (!ai.enabled()) return;
        boolean general = scoring.general();
        // Outside software only AI gives scores, so there is no ranking to go by yet: the newest come first, and more of them.
        List<JobPosting> queue = (general ? jobs.findLive().stream().filter(j -> j.isDescriptionComplete() || j.isExcerpt())
                .sorted(Comparator.comparing(JobPosting::getPostedAt, Comparator.nullsLast(Comparator.reverseOrder()))) : ranked().stream())
                .filter(scoring.needsAi(resume))
                .limit(properties.ai().maxJobsAnalysedPerRun() * (general ? 2L : 1L)).toList();
        for (JobPosting job : queue) {
            try {
                scoring.analyseWithAi(job, resume);
                out.analysed++;
            } catch (AiUnavailableException e) {
                out.limits.add("Reading job descriptions: " + e.getMessage());
            }
        }
    }

    private void research(RunLog out) {
        if (!ai.enabled() || !ai.searchesWeb()) return;
        Instant stale = clock.instant().minus(Duration.ofDays(properties.search().companyResearchTtlDays()));
        List<Company> queue = ranked().stream().filter(j -> j.getMatchScore() >= RELEVANT).map(JobPosting::getCompany)
                .collect(Collectors.toMap(Company::getId, c -> c, (a, b) -> a, LinkedHashMap::new)).values().stream()
                .filter(c -> c.getResearchedAt() == null || c.getResearchedAt().isBefore(stale))
                .limit(properties.ai().maxCompaniesResearchedPerRun()).toList();
        for (Company c : queue) {
            try {
                researcher.research(c);
                companyRepository.save(c);
                out.researched++;
            } catch (AiUnavailableException e) {
                out.limits.add("Company research: " + e.getMessage());
            }
        }
    }

    private void countMatches(List<JobPosting> ranked) {
        Map<java.util.UUID, Long> counts = ranked.stream().filter(j -> j.getMatchScore() >= RELEVANT)
                .collect(Collectors.groupingBy(j -> j.getCompany().getId(), Collectors.counting()));
        for (Company c : companyRepository.findAll()) {
            c.setLastMatchCount(counts.getOrDefault(c.getId(), 0L).intValue());
            companyRepository.save(c);
        }
    }

    private void prepare(List<JobPosting> ranked, RunLog out) {
        ranked.stream()
                .filter(j -> j.getMatchScore() >= properties.application().autoPrepareMinMatch() && j.getStatus() == Status.OPEN)
                // Very old postings are often left open by mistake, so those wait for the user to ask.
                .filter(j -> !ranking.old(j.getPostedAt()))
                .filter(j -> applicationRepository.findByFingerprint(j.getFingerprint()).isEmpty())
                .limit(properties.application().maxAutoPreparedPerRun())
                .forEach(j -> {
                    try {
                        applications.prepare(j.getId(), ApplicationService.AGENT);
                        out.prepared++;
                    } catch (UserFacingException e) {
                        out.limits.add("Preparing " + j.getTitle() + " at " + j.getCompany().getName() + ": " + e.getMessage());
                    }
                });
    }

    private interface Work<A, R> {
        R run(A input);
    }

    private static <A, R> List<R> inParallel(List<A> inputs, Work<A, R> work) {
        List<R> results = new ArrayList<>();
        try (ExecutorService pool = Executors.newFixedThreadPool(4, Thread.ofVirtual().factory())) {
            List<Future<R>> futures = inputs.stream().map(i -> pool.submit(() -> work.run(i))).toList();
            for (Future<R> f : futures) {
                R r = f.get();
                if (r != null) results.add(r);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        } catch (ExecutionException e) {
            throw new IllegalStateException(e.getCause());
        }
        return results;
    }

    private long tokens() {
        return ai.usage().inputTokens() + ai.usage().outputTokens();
    }

    private void begin(SearchRun run, RunLog out, int number, String name) {
        phase(run, out, number, name, PhaseStatus.RUNNING, "");
    }

    private void done(SearchRun run, RunLog out, int number, String name, String detail) {
        phase(run, out, number, name, PhaseStatus.DONE, detail);
    }

    private void phase(SearchRun run, RunLog out, int number, String name, PhaseStatus status, String detail) {
        out.phases.removeIf(p -> p.number() == number);
        out.phases.add(new Phase(number, name, status, detail));
        save(run, out);
    }

    private void save(SearchRun run, RunLog out) {
        run.setPhasesJson(Json.write(out.phases));
        run.setCoverageJson(Json.write(out.coverage));
        run.setStatsJson(Json.write(out.stats(tokens(), ai.usage().webSearches())));
        runs.save(run);
    }
}
