package com.jobseeker.resume;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobseeker.TestSupport;
import com.jobseeker.resume.CandidateProfile.SkillEvidence;
import com.jobseeker.resume.ResumeProfiler.Draft;
import com.jobseeker.resume.ResumeProfiler.DraftJob;
import com.jobseeker.resume.ResumeProfiler.DraftSkill;
import com.jobseeker.resume.RoleRecommendation.Fit;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class ResumeProfilerTest {
    private final ResumeProfiler profiler = new ResumeProfiler(TestSupport.NO_AI, TestSupport.catalog());
    private final CandidateProfile rules = TestSupport.profile();

    private SkillLevel level(CandidateProfile p, String skill) {
        return p.skills().stream().filter(s -> s.skill().equals(skill)).map(SkillEvidence::level).findFirst().orElse(null);
    }

    @Test
    void separatesDemonstratedSkillsFromListedOnes() {
        assertThat(rules.name()).isEqualTo("Asha Verma");
        assertThat(rules.email()).isEqualTo("asha.verma@example.com");
        assertThat(rules.phone()).contains("98765");
        assertThat(rules.headline()).startsWith("Backend engineer").doesNotContain("@");
        assertThat(rules.totalYears()).isEqualTo(10);
        assertThat(level(rules, "Java")).isEqualTo(SkillLevel.STRONG);
        assertThat(level(rules, "Kafka")).isEqualTo(SkillLevel.WORKING);
        assertThat(level(rules, "Terraform")).isEqualTo(SkillLevel.MENTIONED);
        assertThat(level(rules, "Python")).isNull();
        assertThat(rules.leadership()).hasSizeGreaterThanOrEqualTo(2);
        assertThat(rules.education()).containsExactly("B.E. Computer Science, Pune University");
    }

    @Test
    void dropsClaimsWhoseQuoteIsNotInTheResume() {
        Draft draft = new Draft("Lead", true, Optional.of(10.0), List.of(
                new DraftSkill("Kafka", SkillCategory.DATA_MESSAGING, SkillLevel.STRONG, "Designed microservices with Kafka for event-driven provisioning", "Experience"),
                new DraftSkill("Rust", SkillCategory.BACKEND, SkillLevel.EXPERT, "Wrote a Rust kernel module", "Experience")),
                List.of(new DraftJob("Example Security Pvt Ltd", "Technical Lead", "2019 - Present", List.of()),
                        new DraftJob("Google", "Principal Engineer", "2010 - 2015", List.of())),
                List.of(), List.of(), List.of(), List.of(), List.of("AWS Certified Developer", "CISSP"), List.of());
        CandidateProfile p = profiler.verified(draft, TestSupport.resume(), rules);
        assertThat(level(p, "Kafka")).isEqualTo(SkillLevel.STRONG);
        assertThat(level(p, "Rust")).isNull();
        assertThat(p.employment()).extracting("employer").containsExactly("Example Security Pvt Ltd");
        assertThat(p.certifications()).containsExactly("AWS Certified Developer");
        assertThat(p.discarded()).hasSize(2);
    }

    @Test
    void contactDetailsAreRemovedBeforeTheTextLeavesTheMachine() {
        assertThat(ResumeProfiler.redactContacts(TestSupport.resume())).doesNotContain("asha.verma@example.com").doesNotContain("98765").contains("2019 - Present");
    }

    @Test
    void seniorTitlesNeedEvidenceNotJustYears() throws Exception {
        RoleRecommender roles = new RoleRecommender(TestSupport.NO_AI, TestSupport.catalog());
        assertThat(roles.recommend(rules).getFirst().fit()).isEqualTo(Fit.BEST_FIT);
        CandidateProfile noLead = new ResumeProfiler(TestSupport.NO_AI, TestSupport.catalog())
                .profile("Dev\nSummary\n15 years of experience\nExperience\nWrote Java and Spring Boot code.\nWrote Java code.\nWrote Java and Spring Boot tests.");
        assertThat(roles.recommend(noLead)).filteredOn(r -> r.title().contains("Architect") || r.title().contains("Lead"))
                .allMatch(r -> r.fit().ordinal() >= Fit.GROWTH_OPPORTUNITY.ordinal());
    }
}
