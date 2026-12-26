package com.jobseeker.web;

import com.jobseeker.ai.AiSettings;
import com.jobseeker.ai.AiSettings.KeyChange;
import com.jobseeker.ai.AiUnavailableException;
import com.jobseeker.ai.SwitchingAiClient;
import com.jobseeker.application.ApplicationFilter;
import com.jobseeker.application.ApplicationService;
import com.jobseeker.application.ApplicationStatus;
import com.jobseeker.application.JobApplication;
import com.jobseeker.common.DocumentText;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.company.Company;
import com.jobseeker.company.CompanyRepository;
import com.jobseeker.company.CompanyService;
import com.jobseeker.config.AgentProperties.Preferences;
import com.jobseeker.config.AgentProperties.Provider;
import com.jobseeker.config.PreferenceStore;
import com.jobseeker.job.AdzunaClient;
import com.jobseeker.job.JobIntake;
import com.jobseeker.job.JobPosting;
import com.jobseeker.job.JobPostingRepository;
import com.jobseeker.job.JobSearchSettings;
import com.jobseeker.job.PortalImport;
import com.jobseeker.match.Ranking;
import com.jobseeker.match.ScoringService;
import com.jobseeker.report.ReportRenderer;
import com.jobseeker.report.TrackerExport;
import com.jobseeker.resume.JobTargets;
import com.jobseeker.resume.ResumeService;
import com.jobseeker.search.SearchRun;
import com.jobseeker.search.SearchRunRepository;
import com.jobseeker.search.SearchService;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.Principal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
public class DashboardController {
    private final ResumeService resumes;
    private final CompanyService companies;
    private final CompanyRepository companyRepository;
    private final JobPostingRepository jobs;
    private final JobIntake intake;
    private final ScoringService scoring;
    private final ApplicationService applications;
    private final SearchService search;
    private final SearchRunRepository runs;
    private final ReportRenderer renderer;
    private final TrackerExport export;
    private final SwitchingAiClient ai;
    private final AiSettings aiSettings;
    private final JobTargets targets;
    private final JobSearchSettings jobSearch;
    private final AdzunaClient adzuna;
    private final PortalImport portals;
    private final PreferenceStore preferences;
    private final Ranking ranking;

    public DashboardController(ResumeService resumes, CompanyService companies, CompanyRepository companyRepository, JobPostingRepository jobs,
                               JobIntake intake, ScoringService scoring, ApplicationService applications, SearchService search,
                               SearchRunRepository runs, ReportRenderer renderer, TrackerExport export, SwitchingAiClient ai, AiSettings aiSettings, JobTargets targets, JobSearchSettings jobSearch, AdzunaClient adzuna, PortalImport portals,
                               PreferenceStore preferences, Ranking ranking) {
        this.resumes = resumes;
        this.companies = companies;
        this.companyRepository = companyRepository;
        this.jobs = jobs;
        this.intake = intake;
        this.scoring = scoring;
        this.applications = applications;
        this.search = search;
        this.runs = runs;
        this.renderer = renderer;
        this.export = export;
        this.ai = ai;
        this.aiSettings = aiSettings;
        this.targets = targets;
        this.jobSearch = jobSearch;
        this.adzuna = adzuna;
        this.portals = portals;
        this.preferences = preferences;
        this.ranking = ranking;
    }

    @ModelAttribute("aiOn")
    boolean aiOn() {
        return ai.enabled();
    }

    /** Shown as a number next to "Applications" on every page. */
    @ModelAttribute("waiting")
    long waiting() {
        return applications.all().stream().filter(ApplicationFilter.WAITING::matches).count();
    }

    @GetMapping("/login")
    String login() {
        return "login";
    }

    @GetMapping("/")
    String home(Model model) {
        List<JobPosting> ranked = ranked();
        List<JobApplication> apps = applications.all();
        model.addAttribute("resume", resumes.active().orElse(null));
        model.addAttribute("run", search.latest().orElse(null));
        model.addAttribute("top", ranked.stream().limit(8).toList());
        model.addAttribute("relevant", ranked.stream().filter(j -> j.getMatchScore() >= SearchService.RELEVANT).count());
        model.addAttribute("open", jobs.findLive().size());
        model.addAttribute("ready", apps.stream().filter(a -> a.getStatus() == ApplicationStatus.READY_TO_APPLY).count());
        model.addAttribute("pending", apps.stream().filter(a -> a.getStatus() == ApplicationStatus.APPROVAL_PENDING).count());
        model.addAttribute("applied", apps.stream().filter(a -> a.getAppliedAt() != null).count());
        model.addAttribute("listed", companyRepository.findByPriorityTrue().size());
        model.addAttribute("missing", preferences.current().missing());
        return "home";
    }

    @PostMapping("/resume")
    String uploadResume(@RequestParam MultipartFile file, RedirectAttributes flash) throws IOException {
        requireFile(file);
        resumes.upload(file.getOriginalFilename(), file.getBytes());
        flash.addFlashAttribute("message", "Your resume has been analysed. The original file was stored unchanged.");
        return "redirect:/profile";
    }

    @GetMapping("/profile")
    String profile(Model model) {
        resumes.active().ifPresent(r -> {
            model.addAttribute("resume", r);
            model.addAttribute("profile", r.profile());
            model.addAttribute("roles", r.roles());
            model.addAttribute("titles", targets.current().titles());
        });
        model.addAttribute("versions", resumes.history());
        return "profile";
    }

    @PostMapping("/search")
    String startSearch(RedirectAttributes flash) {
        search.start(SearchRun.Trigger.MANUAL);
        flash.addFlashAttribute("message", "The search has started. This page refreshes until it is done.");
        return "redirect:/";
    }

    @GetMapping("/jobs")
    String jobs(@RequestParam(defaultValue = "60") int minMatch, @RequestParam(defaultValue = "") String q,
                @RequestParam(required = false) Integer tier, @RequestParam(defaultValue = "0") int days, Model model) {
        String needle = q.toLowerCase(Locale.ROOT).strip();
        java.time.Instant since = java.time.Instant.now().minus(java.time.Duration.ofDays(days));
        // The same search, tier and age filters apply to every section. A minimum match would hide a job the user just added.
        java.util.function.Predicate<JobPosting> wanted = j -> (tier == null || tier.equals(j.getCompany().getTier()))
                && (days <= 0 || j.getPostedAt() != null && j.getPostedAt().isAfter(since))
                && (needle.isEmpty() || (j.getTitle() + " " + j.getCompany().getName() + " " + j.getLocation()).toLowerCase(Locale.ROOT).contains(needle));
        List<JobPosting> list = ranked().stream().filter(j -> !j.fromAlerts() && !j.addedByHand())
                .filter(j -> j.getMatchScore() >= minMatch).filter(wanted).toList();
        List<JobPosting> live = jobs.findLive().stream()
                .sorted(Comparator.comparing(JobPosting::getFirstSeenAt).reversed()).toList();
        model.addAttribute("total", list.size());
        model.addAttribute("jobs", list.stream().limit(200).toList());
        model.addAttribute("bare", live.stream().filter(j -> j.getOverallScore() == null && !j.fromAlerts() && !j.addedByHand()).limit(100).toList());
        addSection(model, "alert", live.stream().filter(JobPosting::fromAlerts).filter(wanted).toList());
        addSection(model, "hand", live.stream().filter(JobPosting::addedByHand).filter(wanted).toList());
        model.addAttribute("minMatch", minMatch);
        model.addAttribute("q", q);
        model.addAttribute("tier", tier);
        model.addAttribute("days", days);
        return "jobs";
    }

    @GetMapping("/jobs/{id}")
    String job(@PathVariable UUID id, Model model) {
        JobPosting job = jobs.findById(id).orElseThrow(() -> new UserFacingException("That job no longer exists."));
        model.addAttribute("job", job);
        model.addAttribute("card", job.scoreCard());
        model.addAttribute("analysis", job.analysis());
        model.addAttribute("assessment", job.getCompany().assessment());
        model.addAttribute("tracked", applications.all().stream().filter(a -> a.getFingerprint().equals(job.getFingerprint())).findFirst().orElse(null));
        return "job";
    }

    @PostMapping("/jobs")
    String addJob(@RequestParam String company, @RequestParam String title, @RequestParam String location, @RequestParam String url,
                  @RequestParam String description) {
        var resume = resumes.requireActive();
        Company employer = companies.findOrCreate(company, Company.Origin.MANUAL);
        companies.attachBoard(employer, url);
        JobPosting job = scoring.score(intake.addManual(employer, title, location, url, description), resume);
        return "redirect:/jobs/" + job.getId();
    }

    @PostMapping("/jobs/import")
    String importJobs(@RequestParam List<MultipartFile> files, RedirectAttributes flash) throws IOException {
        var resume = resumes.requireActive();
        PortalImport.Result total = PortalImport.nothing();
        for (MultipartFile file : files) {
            requireFile(file);
            total = total.plus(portals.load(DocumentText.extension(file.getOriginalFilename(), Set.of("eml", "pdf", "json")), file.getBytes()));
        }
        total.added().forEach(j -> scoring.score(j, resume));
        if (total.seen() == 0) throw new UserFacingException("I found no jobs in this file. Is it a job alert email from LinkedIn, Naukri or Indeed?");
        long bare = total.added().stream().filter(j -> !j.isDescriptionComplete()).count();
        flash.addFlashAttribute("message", "Jobs added: " + total.added().size() + "."
                + (bare > 0 ? " Without a description: " + bare + ", see \"From your job alert emails\" below." : "")
                + (total.known() > 0 ? " Already on file: " + total.known() + "." : "")
                + (total.unsuitable() > 0 ? " Left out because the title or place does not suit this search: " + total.unsuitable() + "." : "")
                + (total.unreadable() > 0 ? " Could not be read: " + total.unreadable() + "." : ""));
        return "redirect:/jobs";
    }

    @PostMapping("/jobs/{id}/description")
    String describe(@PathVariable UUID id, @RequestParam String description) {
        var resume = resumes.requireActive();
        JobPosting job = jobs.findById(id).orElseThrow(() -> new UserFacingException("That job no longer exists."));
        scoring.score(intake.describe(job, description), resume);
        return "redirect:/jobs/" + id;
    }

    @PostMapping("/jobs/{id}/prepare")
    String prepare(@PathVariable UUID id, Principal user) {
        return "redirect:/applications/" + applications.prepare(id, user.getName()).getId();
    }

    @PostMapping("/jobs/{id}/track")
    String track(@PathVariable UUID id, Principal user) {
        return "redirect:/applications/" + applications.track(id, user.getName()).getId();
    }

    @GetMapping("/applications")
    String applications(@RequestParam(defaultValue = "all") String show, Model model) {
        ApplicationFilter chosen = ApplicationFilter.of(show);
        List<JobApplication> all = applications.all();
        Map<ApplicationFilter, Long> counts = new EnumMap<>(ApplicationFilter.class);
        for (ApplicationFilter f : ApplicationFilter.values()) counts.put(f, all.stream().filter(f::matches).count());
        model.addAttribute("total", all.size());
        model.addAttribute("counts", counts);
        model.addAttribute("chosen", chosen);
        model.addAttribute("applications", all.stream().filter(chosen::matches).toList());
        return "applications";
    }

    @GetMapping("/applications/{id}")
    String application(@PathVariable UUID id, Model model) {
        JobApplication app = applications.get(id);
        model.addAttribute("app", app);
        model.addAttribute("pack", app.pack());
        model.addAttribute("events", applications.history(id));
        return "application";
    }

    @PostMapping("/applications/{id}/cover-letter")
    String coverLetter(@PathVariable UUID id, @RequestParam String text, Principal user, RedirectAttributes flash) {
        applications.editCoverLetter(id, text, user.getName());
        flash.addFlashAttribute("message", "Cover letter saved. Please approve the package again.");
        return "redirect:/applications/" + id;
    }

    @PostMapping("/applications/{id}/approve")
    String approve(@PathVariable UUID id, @RequestParam String packageHash, Principal user, RedirectAttributes flash) {
        applications.approve(id, packageHash, user.getName());
        flash.addFlashAttribute("message", "Approved. Now apply on the employer's page, then record the confirmation here.");
        return "redirect:/applications/" + id;
    }

    @PostMapping("/applications/{id}/applied")
    String applied(@PathVariable UUID id, @RequestParam String confirmation, Principal user, RedirectAttributes flash) {
        JobApplication app = applications.markApplied(id, confirmation, user.getName());
        flash.addFlashAttribute("message", "Recorded as applied. I will remind you to follow up on " + app.getFollowUpOn() + ".");
        return "redirect:/applications/" + id;
    }

    @PostMapping("/applications/{id}/status")
    String status(@PathVariable UUID id, @RequestParam ApplicationStatus status, Principal user) {
        applications.changeStatus(id, status, user.getName());
        return "redirect:/applications/" + id;
    }

    @PostMapping("/applications/{id}/details")
    String details(@PathVariable UUID id, @RequestParam String recruiter, @RequestParam String interview, @RequestParam String notes,
                   @RequestParam(required = false) LocalDate followUp, Principal user, RedirectAttributes flash) {
        applications.updateDetails(id, recruiter, interview, notes, followUp, user.getName());
        flash.addFlashAttribute("message", "Details saved.");
        return "redirect:/applications/" + id;
    }

    @GetMapping("/applications/{id}/resume")
    ResponseEntity<Resource> tailoredResume(@PathVariable UUID id) {
        String path = applications.get(id).getTailoredResumePath();
        if (path == null) throw new UserFacingException("There is no tailored resume for this application.");
        return download(new FileSystemResource(Path.of(path)), "tailored-resume.docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    }

    @GetMapping("/applications/export")
    ResponseEntity<Resource> exportTracker() {
        return download(new org.springframework.core.io.ByteArrayResource(export.excel(applications.all())), "application-tracker.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    }

    @GetMapping("/settings")
    String settings(Model model) {
        // After a mistake the form comes back as it was typed.
        if (!model.containsAttribute("form")) model.addAttribute("form", SettingsForm.of(preferences.current(), targets.current().titles()));
        model.addAttribute("ai", aiSettings.overview());
        model.addAttribute("jobSearch", jobSearch.overview());
        return "settings";
    }

    @PostMapping("/settings")
    String saveSettings(@ModelAttribute SettingsForm form, Principal user, RedirectAttributes flash) {
        Preferences old = preferences.current();
        Preferences now;
        try {
            now = form.toPreferences(old, resumes.active().map(r -> JobTargets.suggested(r.roles())).orElse(List.of()));
        } catch (UserFacingException e) {
            flash.addFlashAttribute("form", form);
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/settings";
        }
        List<String> titles = targets.current().titles();
        preferences.save(now);
        boolean retitled = !titles.equals(targets.current().titles());
        int packages = applications.refreshAnswers(user.getName());
        boolean scored = search.rescore();
        flash.addFlashAttribute("message", "Settings saved." + (scored ? " Your jobs have been scored again." : " Your jobs are scored again when the running search ends.")
                + (retitled ? " Press \"Search now\" on the Home page to look for jobs with the new titles." : "")
                + (packages > 0 ? " Applications updated and waiting for your approval: " + packages + "." : ""));
        return "redirect:/settings";
    }

    /** Its messages appear beside the form, and a key is never sent back to the page. */
    @PostMapping("/settings/ai")
    String saveAi(@RequestParam(defaultValue = "false") boolean on, @RequestParam(defaultValue = "") String model, @RequestParam(defaultValue = "") String tokenLimit,
                  @RequestParam(defaultValue = "") String claudeKey, @RequestParam(defaultValue = "false") boolean claudeKeyRemove,
                  @RequestParam(defaultValue = "") String openaiKey, @RequestParam(defaultValue = "false") boolean openaiKeyRemove, RedirectAttributes flash) {
        boolean before = ai.enabled();
        try {
            aiSettings.save(on, model, tokenLimit, Map.of(Provider.CLAUDE, new KeyChange(claudeKey, claudeKeyRemove), Provider.OPENAI, new KeyChange(openaiKey, openaiKeyRemove)));
            flash.addFlashAttribute("aiMessage", !on ? "Saved. AI is off." : "Saved. AI is on, using " + ai.name() + "."
                    + (before ? "" : " Press \"Test connection\" to check that it answers. Then upload your resume again on the Home page, so the AI reads it too."));
        } catch (UserFacingException e) {
            flash.addFlashAttribute("aiError", e.getMessage());
        }
        return "redirect:/settings#ai";
    }

    @PostMapping("/settings/ai/test")
    String testAi(RedirectAttributes flash) {
        try {
            ai.test();
            flash.addFlashAttribute("aiMessage", "The connection works. " + ai.name() + " answered.");
        } catch (AiUnavailableException e) {
            flash.addFlashAttribute("aiError", "The test failed: " + e.getMessage() + ".");
        }
        return "redirect:/settings#ai";
    }

    @PostMapping("/settings/job-search")
    String saveJobSearch(@RequestParam(defaultValue = "") String adzunaId, @RequestParam(defaultValue = "") String adzunaKey,
                         @RequestParam(defaultValue = "false") boolean remove, RedirectAttributes flash) {
        try {
            jobSearch.save(adzunaId, adzunaKey, remove);
            flash.addFlashAttribute("jobSearchMessage", remove ? "Removed." : "Saved. Press \"Test the search\" to see how many jobs it finds for you.");
        } catch (UserFacingException e) {
            flash.addFlashAttribute("jobSearchError", e.getMessage());
        }
        return "redirect:/settings#job-search";
    }

    /** Shows at once how well the service covers the user's own titles. */
    @PostMapping("/settings/job-search/test")
    String testJobSearch(RedirectAttributes flash) {
        List<String> titles = targets.current().titles().stream().limit(6).toList();
        List<String> counts = new java.util.ArrayList<>();
        try {
            for (String t : titles.isEmpty() ? List.of("Accountant") : titles) {
                counts.add(t + ": " + String.format(Locale.ROOT, "%,d", adzuna.search(JobTargets.searchWords(t), null).total()));
            }
            flash.addFlashAttribute("jobSearchMessage", "The connection works. Jobs across India from the last 30 days: " + String.join("; ", counts) + ".");
        } catch (AdzunaClient.SearchException e) {
            flash.addFlashAttribute("jobSearchError", "The test failed: " + e.getMessage() + ".");
        }
        return "redirect:/settings#job-search";
    }

    @GetMapping("/companies")
    String companies(Model model) {
        model.addAttribute("companies", companyRepository.findAllByOrderByPriorityDescNameAsc());
        return "companies";
    }

    @PostMapping("/companies/upload")
    String uploadCompanies(@RequestParam MultipartFile file, RedirectAttributes flash) throws IOException {
        requireFile(file);
        int n = companies.importList(file.getOriginalFilename(), file.getBytes());
        flash.addFlashAttribute("message", n + " companies will be searched first. Please check the list below for lines that are not companies.");
        return "redirect:/companies";
    }

    @PostMapping("/companies")
    String addCompanies(@RequestParam String names, RedirectAttributes flash) {
        List<String> list = names.lines().flatMap(l -> java.util.Arrays.stream(l.split(","))).map(String::strip).filter(s -> !s.isEmpty()).toList();
        if (list.isEmpty()) throw new UserFacingException("Please enter at least one company name.");
        flash.addFlashAttribute("message", companies.prioritize(list, "Entered by hand") + " companies will be searched first.");
        return "redirect:/companies";
    }

    @PostMapping("/companies/{id}/unprioritize")
    String unprioritize(@PathVariable UUID id) {
        companies.clearPriority(id);
        return "redirect:/companies";
    }

    @GetMapping("/reports")
    String reports(Model model) {
        model.addAttribute("runs", runs.findTop30ByOrderByStartedAtDesc());
        return "reports";
    }

    @GetMapping("/reports/{id}")
    String report(@PathVariable UUID id, Model model) {
        SearchRun run = run(id);
        model.addAttribute("run", run);
        // Safe to print unescaped: the renderer escapes HTML and drops unsafe links.
        model.addAttribute("html", renderer.toHtml(run.getReportMarkdown()));
        return "report";
    }

    @GetMapping("/reports/{id}/markdown")
    ResponseEntity<Resource> reportMarkdown(@PathVariable UUID id) {
        return download(new org.springframework.core.io.ByteArrayResource(run(id).getReportMarkdown().getBytes(StandardCharsets.UTF_8)), "job-report.md", "text/markdown");
    }

    private SearchRun run(UUID id) {
        return runs.findById(id).filter(r -> r.getReportMarkdown() != null).orElseThrow(() -> new UserFacingException("There is no report for this run."));
    }

    /** One section of the user's own jobs: those with a score, best first, then those still waiting for one. */
    private void addSection(Model model, String name, List<JobPosting> found) {
        model.addAttribute(name + "Count", found.size());
        model.addAttribute(name + "Scored", found.stream().filter(j -> j.getOverallScore() != null).sorted(ranking.bestFirst()).toList());
        model.addAttribute(name + "Waiting", found.stream().filter(j -> j.getOverallScore() == null).toList());
    }

    private List<JobPosting> ranked() {
        return jobs.findLive().stream().filter(j -> j.getOverallScore() != null)
                .sorted(ranking.bestFirst()).toList();
    }

    private static void requireFile(MultipartFile file) {
        if (file.isEmpty()) throw new UserFacingException("Please choose a file first.");
    }

    private static ResponseEntity<Resource> download(Resource body, String name, String type) {
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(type))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString()).body(body);
    }
}
