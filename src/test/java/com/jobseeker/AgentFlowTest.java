package com.jobseeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.flash;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobseeker.application.ApplicationService;
import com.jobseeker.application.ApplicationStatus;
import com.jobseeker.application.JobApplication;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.company.Company;
import com.jobseeker.company.CompanyService;
import com.jobseeker.job.BoardClient;
import com.jobseeker.job.BoardProvider;
import com.jobseeker.job.JobIntake;
import com.jobseeker.job.JobPosting;
import com.jobseeker.job.JobPostingRepository;
import com.jobseeker.job.RawJob;
import com.jobseeker.match.ScoringService;
import com.jobseeker.resume.JobTargets;
import com.jobseeker.resume.ResumeService;
import com.jobseeker.search.SearchRun;
import com.jobseeker.search.SearchRunRepository;
import com.jobseeker.search.SearchService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** The whole journey on a real database, with only the employers' job feeds replaced. */
@SpringBootTest
@AutoConfigureMockMvc
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class AgentFlowTest {
    private static final Path DATA = Path.of("target", "flow-" + UUID.randomUUID()).toAbsolutePath();
    private static final String GOOD = """
            Requirements:
            - 8-12 years of experience
            - Strong Java and Spring Boot
            - Microservices and REST APIs
            - Kafka, PostgreSQL, Redis
            - AWS, Docker and Kubernetes
            - OAuth 2.0 and SAML
            - System design
            - Mentoring engineers
            <script>alert('x')</script>
            """;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("agent.data-dir", () -> DATA.toString().replace(java.io.File.separatorChar, (char) 47));
        r.add("agent.ai.mode", () -> "OFF");
        r.add("agent.search.schedule-enabled", () -> "false");
        r.add("agent.security.password", () -> "test-password");
        // Keeps a developer's own config/agent.yml out of the test.
        for (String p : List.of("locations", "last-ctc-lpa", "expected-ctc-lpa", "preferred-min-lpa", "preferred-max-lpa", "notice-period", "work-authorization")) {
            r.add("agent.preferences." + p, () -> "");
        }
    }

    @MockitoBean BoardClient boards;
    @Autowired MockMvc mvc;
    @Autowired ResumeService resumes;
    @Autowired JobTargets targets;
    @Autowired SearchService search;
    @Autowired SearchRunRepository runs;
    @Autowired JobPostingRepository jobs;
    @Autowired JobIntake intake;
    @Autowired ScoringService scoring;
    @Autowired CompanyService companies;
    @Autowired ApplicationService applications;

    @BeforeEach
    void feedsConfirmOpenJobs() {
        when(boards.isOpen(any(), anyString(), anyString())).thenReturn(true);
    }

    private static RawJob raw(String id, String title, String description) {
        return new RawJob(id, title, "Pune, India", "https://example.com/jobs/" + id, description, null, Instant.now().minus(Duration.ofHours(5)));
    }

    private SearchRun run() throws Exception {
        UUID id = search.start(SearchRun.Trigger.MANUAL).getId();
        for (int i = 0; i < 300; i++) {
            SearchRun r = runs.findById(id).orElseThrow();
            if (r.getStatus() != SearchRun.Status.RUNNING) {
                assertThat(r.getError()).isNull();
                Thread.sleep(50); // let the run release its lock
                return r;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("The run did not finish");
    }

    private JobPosting job(String id) {
        return jobs.findBySourceAndExternalId("GREENHOUSE", id).orElseThrow();
    }

    @Test
    @Order(1)
    void everythingNeedsASignInAndATokenAndAResume() throws Exception {
        mvc.perform(get("/")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/applications/export")).andExpect(status().is3xxRedirection());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(post("/search").with(user("me"))).andExpect(status().isForbidden());
        assertThatThrownBy(() -> search.start(SearchRun.Trigger.MANUAL)).isInstanceOf(UserFacingException.class).hasMessageContaining("resume");
    }

    @Test
    @Order(2)
    void storesTheResumeUntouched() throws Exception {
        byte[] original = TestSupport.resume().getBytes(StandardCharsets.UTF_8);
        mvc.perform(multipart("/resume").file(new MockMultipartFile("file", "asha.txt", "text/plain", original)).with(user("me")).with(csrf()))
                .andExpect(redirectedUrl("/profile"));
        assertThat(Files.readAllBytes(Path.of(resumes.requireActive().getStoredPath()))).isEqualTo(original);
        mvc.perform(get("/profile").with(user("me"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("Spring Security")));
        mvc.perform(multipart("/resume").file(new MockMultipartFile("file", "x.exe", "text/plain", original)).with(user("me")).with(csrf())).andExpect(redirectedUrl("/"));
    }

    @Test
    @Order(3)
    void searchScoresPreparesAndReportsButNeverSubmits() throws Exception {
        when(boards.fetch(any(), anyString(), any())).thenReturn(List.of());
        when(boards.fetch(eq(BoardProvider.GREENHOUSE), eq("druva"), any())).thenReturn(List.of(
                raw("1", "Senior Java Engineer", GOOD), raw("2", "Python Engineer", "Requirements:\n- Python\n- Golang\n- React\n- PyTorch\n- Snowflake\n- Flink")));
        SearchRun r = run();
        assertThat(r.getStatus()).isEqualTo(SearchRun.Status.COMPLETED);
        assertThat(r.phases()).hasSize(19);
        assertThat(r.stats().added()).isEqualTo(2);
        assertThat(job("1").getMatchScore()).isGreaterThanOrEqualTo(80);
        assertThat(job("2").getMatchScore()).isLessThan(60);
        assertThat(applications.all()).singleElement().satisfies(a -> {
            assertThat(a.getStatus()).isEqualTo(ApplicationStatus.APPROVAL_PENDING);
            assertThat(a.pack().openQuestions()).contains("Notice period", "Expected CTC (LPA)", "Legal declarations and consents");
        });
        assertThat(r.getReportMarkdown()).contains("## A.", "## B.", "## C.", "## D.", "## E.", "## F.", "## G.", "## H.", "Senior Java Engineer", "LinkedIn");
        mvc.perform(get("/reports/" + r.getId()).with(user("me"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("<table>")));
        for (String page : List.of("/", "/jobs?minMatch=0", "/companies", "/applications", "/reports")) mvc.perform(get(page).with(user("me"))).andExpect(status().isOk());
        mvc.perform(get("/jobs/" + job("1").getId()).with(user("me"))).andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("<script>"))));
    }

    @Test
    @Order(4)
    void approvalCoversExactlyWhatWasSeen() throws Exception {
        JobApplication a = applications.all().getFirst();
        String seen = a.getPackageHash();
        assertThatThrownBy(() -> applications.markApplied(a.getId(), "OK-1", "me")).hasMessageContaining("approve");
        assertThatThrownBy(() -> applications.changeStatus(a.getId(), ApplicationStatus.APPLIED, "me")).isInstanceOf(UserFacingException.class);
        applications.editCoverLetter(a.getId(), "A new letter", "me");
        assertThatThrownBy(() -> applications.approve(a.getId(), seen, "me")).hasMessageContaining("changed");
        String now = applications.get(a.getId()).getPackageHash();
        assertThatThrownBy(() -> applications.approve(a.getId(), now, ApplicationService.AGENT)).isInstanceOf(IllegalStateException.class);
        // Through the page, signed in with the default username.
        mvc.perform(post("/applications/" + a.getId() + "/approve").param("packageHash", now).with(user("agent")).with(csrf())).andExpect(status().is3xxRedirection());
        assertThat(applications.get(a.getId()).getStatus()).isEqualTo(ApplicationStatus.READY_TO_APPLY);
        applications.editCoverLetter(a.getId(), "Changed after approval", "me");
        assertThatThrownBy(() -> applications.markApplied(a.getId(), "OK-1", "me")).hasMessageContaining("approve");
        applications.approve(a.getId(), applications.get(a.getId()).getPackageHash(), "me");
        assertThatThrownBy(() -> applications.markApplied(a.getId(), " ", "me")).hasMessageContaining("confirmation");
        JobApplication done = applications.markApplied(a.getId(), "OK-1", "me");
        assertThat(done.getStatus()).isEqualTo(ApplicationStatus.APPLIED);
        assertThat(done.getFollowUpOn()).isNotNull();
        assertThat(applications.history(a.getId())).hasSizeGreaterThanOrEqualTo(7);
        mvc.perform(get("/applications/" + a.getId()).with(user("me"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("OK-1")));
        mvc.perform(get("/applications/export").with(user("me"))).andExpect(status().isOk());
    }

    @Test
    @Order(5)
    void theSameJobFromAnotherPortalCannotBeAppliedForTwice() {
        Company druva = companies.findOrCreate("Druva Pvt Ltd", Company.Origin.MANUAL);
        JobPosting copy = scoring.score(intake.addManual(druva, "Senior Java Engineer", "Pune", "https://www.naukri.com/job/1", GOOD), resumes.requireActive());
        assertThat(copy.getDuplicateOf()).isEqualTo(job("1").getId());
        assertThatThrownBy(() -> applications.prepare(copy.getId(), "me")).hasMessageContaining("already applied");
    }

    @Test
    @Order(6)
    void theNextRunReportsOnlyWhatIsNewAndClosesWhatIsGone() throws Exception {
        companies.importList("mine.csv", "Company\nInitech\n".getBytes(StandardCharsets.UTF_8));
        when(boards.boardOwner(any(), anyString())).thenReturn("Somebody Else");
        when(boards.fetch(eq(BoardProvider.GREENHOUSE), eq("druva"), any())).thenReturn(List.of(raw("1", "Senior Java Engineer", GOOD), raw("3", "Lead Java Engineer", GOOD)));
        SearchRun r = run();
        assertThat(r.getMode()).isEqualTo(SearchRun.Mode.PRIORITY_LIST);
        assertThat(r.stats().added()).isEqualTo(1);
        assertThat(job("2").getStatus()).isEqualTo(JobPosting.Status.CLOSED);
        String d = r.getReportMarkdown();
        assertThat(d.substring(d.indexOf("## D."), d.indexOf("### Reported before"))).contains("Lead Java Engineer").doesNotContain("Senior Java Engineer");
        assertThat(d).contains("Initech");
    }

    @Test
    @Order(7)
    void aFailingFeedIsReportedAndClosesNothing() throws Exception {
        BoardClient.BoardException down = org.mockito.Mockito.mock(BoardClient.BoardException.class);
        when(down.getMessage()).thenReturn("The feed could not be read");
        when(boards.fetch(eq(BoardProvider.GREENHOUSE), eq("druva"), any())).thenThrow(down);
        SearchRun r = run();
        assertThat(r.getStatus()).isEqualTo(SearchRun.Status.COMPLETED);
        assertThat(job("1").getStatus()).isEqualTo(JobPosting.Status.OPEN);
        assertThat(r.getReportMarkdown()).contains("Could not be reached");
    }

    @Test
    @Order(90)
    void importsAlertsAndScoresThemOnlyOnceDescribed() throws Exception {
        byte[] alert = PortalFileReaderTest.email("<a href='https://www.linkedin.com/jobs/view/4012345678/'>Senior Java Engineer</a><p>Acme Payments · Pune, India</p>"
                + "<a href='https://www.linkedin.com/jobs/view/4012345679/'>Sales Manager</a><p>Acme Payments · Pune, India</p>");
        for (int i = 0; i < 2; i++) {
            mvc.perform(multipart("/jobs/import").file(new MockMultipartFile("files", "alert.eml", "message/rfc822", alert)).with(user("me")).with(csrf()))
                    .andExpect(redirectedUrl("/jobs"));
        }
        JobPosting bare = jobs.findBySourceAndExternalId("LINKEDIN", "4012345678").orElseThrow();
        assertThat(bare.getMatchScore()).isNull();
        assertThat(jobs.findBySourceAndExternalId("LINKEDIN", "4012345679")).isEmpty();
        assertThatThrownBy(() -> applications.prepare(bare.getId(), "me")).isInstanceOf(UserFacingException.class).hasMessageContaining("description");
        mvc.perform(get("/jobs").with(user("me"))).andExpect(content().string(org.hamcrest.Matchers.allOf(org.hamcrest.Matchers.containsString("From your job alert emails (<span>1</span>)"),
                org.hamcrest.Matchers.containsString(bare.getId().toString()))));
        mvc.perform(get("/jobs/" + bare.getId()).with(user("me"))).andExpect(content().string(org.hamcrest.Matchers.containsString("Save and score")));
        scoring.rescoreAll(resumes.requireActive());
        assertThat(jobs.findById(bare.getId()).orElseThrow().getMatchScore()).isNull();

        String text = GOOD + "\nYou will build payment services with a small team in Pune. ".repeat(4);
        mvc.perform(post("/jobs/" + bare.getId() + "/description").param("description", text).with(user("me")).with(csrf())).andExpect(redirectedUrl("/jobs/" + bare.getId()));
        assertThat(jobs.findById(bare.getId()).orElseThrow().getMatchScore()).isGreaterThanOrEqualTo(80);
        mvc.perform(get("/").with(user("me"))).andExpect(content().string(org.hamcrest.Matchers.containsString("Not set yet")));
    }

    @Test
    @Order(95)
    void savedSettingsReachScoresAndOnlyUnapprovedApplications() throws Exception {
        JobApplication sent = applications.all().stream().filter(a -> a.getAppliedAt() != null).findFirst().orElseThrow();
        JobApplication waiting = applications.all().stream().filter(a -> a.getStatus() == ApplicationStatus.APPROVAL_PENDING).findFirst().orElseThrow();
        assertThat(job("1").scoreCard().location()).isNull();

        mvc.perform(post("/settings").param("locations", "Pune").param("expectedCtc", "a lot").param("noticePeriod", "47 days").with(user("me")).with(csrf()))
                .andExpect(redirectedUrl("/settings")).andExpect(flash().attributeExists("error", "form"));
        mvc.perform(post("/settings").param("expectedCtc", "10").param("minimumCtc", "12").with(user("me")).with(csrf())).andExpect(flash().attributeExists("error"));
        assertThat(applications.get(waiting.getId()).getPackageHash()).isEqualTo(waiting.getPackageHash());

        mvc.perform(post("/settings").param("locations", "Pune, pune, Chennai").param("remote", "true").param("expectedCtc", "18").param("noticePeriod", "47 days")
                .with(user("me")).with(csrf())).andExpect(redirectedUrl("/settings")).andExpect(flash().attributeExists("message"));
        mvc.perform(get("/settings").with(user("me"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("\"Pune, Chennai\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("47 days")));
        assertThat(job("1").scoreCard().location()).isEqualTo(100);
        JobApplication updated = applications.get(waiting.getId());
        assertThat(updated.getStatus()).isEqualTo(ApplicationStatus.APPROVAL_PENDING);
        assertThat(updated.pack().answers()).contains(new com.jobseeker.application.ApplicationPackage.Answer("Notice period", "47 days"));
        assertThatThrownBy(() -> applications.approve(waiting.getId(), waiting.getPackageHash(), "me")).hasMessageContaining("changed");
        assertThat(applications.get(sent.getId()).getPackageHash()).isEqualTo(sent.getPackageHash());
    }

    @Test
    @Order(96)
    void filtersApplications() throws Exception {
        String applied = "/applications/" + applications.all().stream().filter(a -> a.getAppliedAt() != null).findFirst().orElseThrow().getId();
        mvc.perform(get("/applications?show=applied").with(user("me"))).andExpect(content().string(org.hamcrest.Matchers.containsString(applied)));
        mvc.perform(get("/applications?show=waiting").with(user("me"))).andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString(applied))));
        mvc.perform(get("/applications?show=closed").with(user("me"))).andExpect(content().string(org.hamcrest.Matchers.containsString("Nothing in this group")));
        mvc.perform(get("/applications?show=nonsense").with(user("me"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString(applied)));
    }

    @Test
    @Order(97)
    void savesAiSettingsWithoutEverShowingTheKey() throws Exception {
        String key = "sk-ant-test-000000000000-abcd";
        mvc.perform(post("/settings/ai").param("model", "CLAUDE:claude-opus-5-6").param("tokenLimit", "500,000").param("claudeKey", "sk-wrong-provider-0000000000").with(user("me")).with(csrf()))
                .andExpect(redirectedUrl("/settings#ai")).andExpect(flash().attributeExists("aiError"));
        mvc.perform(post("/settings/ai").param("model", "CLAUDE:claude-opus-5-6").param("tokenLimit", "500,000").param("claudeKey", key).with(user("me")).with(csrf()))
                .andExpect(redirectedUrl("/settings#ai")).andExpect(flash().attributeExists("aiMessage"));
        String page = mvc.perform(get("/settings").with(user("me"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(page).doesNotContain(key).containsPattern("placeholder=\"[^\"]+abcd\"").contains("500,000");
        // The free model needs no key, and the page offers no key box for it.
        mvc.perform(post("/settings/ai").param("on", "true").param("model", "OLLAMA:qwen3.5:4b").param("tokenLimit", "500,000").with(user("me")).with(csrf()))
                .andExpect(flash().attribute("aiMessage", org.hamcrest.Matchers.containsString("Ollama")));
        assertThat(mvc.perform(get("/settings").with(user("me"))).andReturn().getResponse().getContentAsString()).doesNotContain("ollamaKey");
        mvc.perform(post("/settings/ai").param("model", "CLAUDE:claude-opus-5-6").param("tokenLimit", "500,000").with(user("me")).with(csrf()))
                .andExpect(flash().attributeExists("aiMessage"));
        mvc.perform(post("/settings/ai").param("on", "true").with(user("me"))).andExpect(status().isForbidden());
    }

    @Test
    @Order(98)
    void jobTitlesComeFromTheResumeUntilTheUserChangesThem() throws Exception {
        String page = mvc.perform(get("/settings").with(user("me"))).andReturn().getResponse().getContentAsString();
        assertThat(page).contains("Senior Java Backend Engineer</textarea>".replace("</textarea>", ""));
        assertThat(targets.current().wants("Data Scientist")).isFalse();
        mvc.perform(post("/settings").param("jobTitles", "Data Scientist\nJava Developer").with(user("me")).with(csrf()))
                .andExpect(flash().attribute("message", org.hamcrest.Matchers.containsString("new titles")));
        assertThat(targets.current().wants("Data Scientist")).isTrue();
        mvc.perform(post("/settings").param("jobTitles", "x".repeat(90)).with(user("me")).with(csrf())).andExpect(flash().attributeExists("error", "form"));
        mvc.perform(post("/settings").param("jobTitles", "").with(user("me")).with(csrf())).andExpect(flash().attributeExists("message"));
        assertThat(targets.current().wants("Data Scientist")).isFalse();
        mvc.perform(get("/profile").with(user("me"))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("I collect jobs like these")));
    }
}
