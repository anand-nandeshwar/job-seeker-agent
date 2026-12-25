package com.jobseeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiUnavailableException;
import com.jobseeker.ai.SwitchingAiClient;
import com.jobseeker.job.AdzunaClient;
import com.jobseeker.job.BoardClient;
import com.jobseeker.job.JobPosting;
import com.jobseeker.job.JobPostingRepository;
import com.jobseeker.job.RawJob;
import com.jobseeker.match.JobAnalysis.WorkNature;
import com.jobseeker.match.JobAnalyzer;
import com.jobseeker.resume.JobField;
import com.jobseeker.resume.JobTargets;
import com.jobseeker.resume.ResumeProfiler;
import com.jobseeker.resume.ResumeProfiler.DraftSkill;
import com.jobseeker.resume.ResumeService;
import com.jobseeker.resume.RoleRecommendation.Fit;
import com.jobseeker.resume.RoleRecommender;
import com.jobseeker.resume.RoleRecommender.DraftRole;
import com.jobseeker.resume.SkillCategory;
import com.jobseeker.resume.SkillLevel;
import com.jobseeker.search.SearchRun;
import com.jobseeker.search.SearchRunRepository;
import com.jobseeker.search.SearchService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** A nurse uploads a resume and searches, with the AI and the job search service replaced. */
@SpringBootTest
@AutoConfigureMockMvc
class AnyProfessionTest {
    private static final Path DATA = Path.of("target", "any-" + UUID.randomUUID()).toAbsolutePath();
    private static final String RESUME = """
            Asha Rao
            Summary
            Staff nurse with 6 years of experience in intensive care.
            Experience
            Monitored ventilated patients in a 20 bed ICU.
            Gave medication and IV therapy and kept patient records.
            Education
            B.Sc Nursing, Pune University
            Certifications
            Registered Nurse, Maharashtra Nursing Council
            """;
    private static final String FITS = "Staff nurse for our ICU. Critical care experience is a must. State nursing council registration is required. IV therapy skills.";
    private static final String NEEDS_MORE = "Nurse for the operating theatre. IV therapy skills. A diploma in perfusion technology is required.";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("agent.data-dir", () -> DATA.toString().replace(java.io.File.separatorChar, (char) 47));
        r.add("agent.search.schedule-enabled", () -> "false");
        r.add("agent.security.password", () -> "test-password");
        for (String p : List.of("locations", "last-ctc-lpa", "expected-ctc-lpa", "preferred-min-lpa", "preferred-max-lpa", "notice-period", "work-authorization")) {
            r.add("agent.preferences." + p, () -> "");
        }
    }

    @MockitoBean BoardClient boards;
    @MockitoBean AdzunaClient adzuna;
    @MockitoBean SwitchingAiClient ai;
    @Autowired MockMvc mvc;
    @Autowired ResumeService resumes;
    @Autowired JobTargets targets;
    @Autowired SearchService search;
    @Autowired SearchRunRepository runs;
    @Autowired JobPostingRepository jobs;

    private static AdzunaClient.Ad ad(String id, String company, String title, String description) {
        return new AdzunaClient.Ad(company, new RawJob(id, title, "Pune, Maharashtra, India", "https://www.adzuna.in/land/ad/" + id, description, null, Instant.now().minus(Duration.ofDays(2))));
    }

    private static JobAnalyzer.DraftRequirement needs(String name, SkillCategory c, String quote, String coveredBy) {
        return new JobAnalyzer.DraftRequirement(List.of(name), c, true, quote, Optional.ofNullable(coveredBy));
    }

    private static JobAnalyzer.Draft reading(List<JobAnalyzer.DraftRequirement> needs) {
        return new JobAnalyzer.Draft(needs, Optional.of(3), Optional.empty(), List.of(), List.of(), List.of(), WorkNature.UNCLEAR, List.of());
    }

    @Test
    void aNurseGetsScoredNursingJobs() throws Exception {
        when(ai.enabled()).thenReturn(true);
        when(ai.name()).thenReturn("Test AI");
        when(ai.usage()).thenReturn(new AiClient.Usage(0, 0, 0, 0));
        when(ai.research(anyString(), anyString())).thenThrow(new AiUnavailableException("not in this test"));
        when(ai.structured(anyString(), anyString(), any())).thenAnswer(call -> {
            Class<?> type = call.getArgument(2);
            String text = call.getArgument(1);
            if (type == ResumeProfiler.Draft.class) {
                return new ResumeProfiler.Draft("ICU nurse", false, Optional.of(6.0), List.of(
                        new DraftSkill("Critical care", SkillCategory.PROFESSIONAL, SkillLevel.STRONG, "Monitored ventilated patients in a 20 bed ICU.", "Experience"),
                        new DraftSkill("IV therapy", SkillCategory.PROFESSIONAL, SkillLevel.STRONG, "Gave medication and IV therapy and kept patient records.", "Experience"),
                        new DraftSkill("Midwifery", SkillCategory.PROFESSIONAL, SkillLevel.STRONG, "Delivered babies", "Experience")),
                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of("Registered Nurse, Maharashtra Nursing Council"), List.of("B.Sc Nursing, Pune University"));
            }
            if (type == RoleRecommender.Draft.class) {
                return new RoleRecommender.Draft(List.of(new DraftRole("Staff Nurse", Fit.BEST_FIT, 92, "", List.of(), List.of(), "", "", ""),
                        new DraftRole("Critical Care Nurse", Fit.BEST_FIT, 90, "", List.of(), List.of(), "", "", "")));
            }
            if (type == JobAnalyzer.Draft.class) {
                assertThat(text).contains("candidate-skills").contains("Registered Nurse, Maharashtra Nursing Council");
                if (text.contains("perfusion")) {
                    return reading(List.of(needs("IV therapy", SkillCategory.PROFESSIONAL, "IV therapy skills.", null),
                            needs("Diploma in perfusion technology", SkillCategory.QUALIFICATION, "A diploma in perfusion technology is required.", "A made-up diploma")));
                }
                return reading(List.of(needs("ICU experience", SkillCategory.PROFESSIONAL, "Critical care experience is a must.", "Critical care"),
                        needs("Nursing council registration", SkillCategory.QUALIFICATION, "State nursing council registration is required.", "Registered Nurse, Maharashtra Nursing Council"),
                        needs("IV therapy", SkillCategory.PROFESSIONAL, "IV therapy skills.", null)));
            }
            throw new AiUnavailableException("not in this test");
        });
        when(adzuna.enabled()).thenReturn(true);
        when(adzuna.search(anyString(), any())).thenReturn(new AdzunaClient.Result(3, List.of(ad("n1", "City Hospital", "Staff Nurse - ICU", FITS),
                ad("n2", "Heart Clinic", "Theatre Nurse", NEEDS_MORE), ad("n3", "Bank", "Accountant", "Keep our books."))));

        resumes.upload("nurse.txt", RESUME.getBytes(StandardCharsets.UTF_8));
        assertThat(targets.current().main()).isEqualTo(JobField.GENERAL);
        assertThat(targets.current().titles()).containsExactly("Staff Nurse", "Critical Care Nurse");
        assertThat(targets.current().wants("Software Engineer")).isFalse();

        UUID id = search.start(SearchRun.Trigger.MANUAL).getId();
        SearchRun run = runs.findById(id).orElseThrow();
        for (int i = 0; i < 300 && run.getStatus() == SearchRun.Status.RUNNING; i++) {
            Thread.sleep(100);
            run = runs.findById(id).orElseThrow();
        }
        assertThat(run.getError()).isNull();
        assertThat(run.getStatus()).isNotEqualTo(SearchRun.Status.RUNNING);

        JobPosting fits = jobs.findBySourceAndExternalId("ADZUNA", "n1").orElseThrow();
        assertThat(fits.isExcerpt()).isTrue();
        assertThat(fits.scoreCard().match().missingMandatory()).isEmpty();
        // Everything asked for is there, but only the start of the posting was read.
        assertThat(fits.getMatchScore()).isEqualTo(75);
        JobPosting needsMore = jobs.findBySourceAndExternalId("ADZUNA", "n2").orElseThrow();
        assertThat(needsMore.scoreCard().match().missingMandatory()).containsExactly("Diploma in perfusion technology");
        assertThat(needsMore.getMatchScore()).isLessThanOrEqualTo(55);
        assertThat(jobs.findBySourceAndExternalId("ADZUNA", "n3")).isEmpty();

        var nurse = user("agent").roles("USER");
        assertThat(mvc.perform(get("/jobs").with(nurse)).andReturn().getResponse().getContentAsString()).contains("Staff Nurse - ICU").contains("Jobs by Adzuna").doesNotContain("Theatre Nurse");
        String page = mvc.perform(get("/jobs/" + fits.getId()).with(nurse)).andReturn().getResponse().getContentAsString();
        assertThat(page).contains("shows only the start of it").doesNotContain("Prepare application");

        String key = "0123456789abcdef0123456789abcdef";
        mvc.perform(post("/settings/job-search").with(nurse).with(csrf()).param("adzunaId", "abcd1234").param("adzunaKey", key));
        assertThat(mvc.perform(get("/settings").with(nurse)).andReturn().getResponse().getContentAsString()).contains("abcd1234").contains("cdef").doesNotContain(key);
        assertThat(mvc.perform(post("/settings/job-search/test").with(nurse).with(csrf())).andReturn().getFlashMap().get("jobSearchMessage").toString()).contains("Staff Nurse: 3");
    }
}
