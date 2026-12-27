package com.jobseeker.match;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobseeker.TestSupport;
import com.jobseeker.job.Locations;
import com.jobseeker.match.JobAnalysis.Requirement;
import com.jobseeker.match.ScoreCard.Match;
import com.jobseeker.resume.SkillCategory;
import java.util.List;
import org.junit.jupiter.api.Test;

class MatchingTest {
    private static final String JAVA_JOB = """
            About us
            We love Python and Go at Acme.
            Responsibilities:
            - Build REST APIs and run them on Kubernetes
            Requirements:
            - 8-12 years of experience in backend development
            - Strong Java and Spring Boot
            - Experience with Kafka, PostgreSQL and AWS
            - One of Terraform, Jenkins or GitHub Actions
            - System design of distributed systems
            Nice to have:
            - GraphQL
            Benefits
            - Rust-coloured hoodies and Python classes
            """;
    private final JobAnalyzer analyzer = new JobAnalyzer(TestSupport.NO_AI, TestSupport.catalog());
    private final Scorer scorer = new Scorer(TestSupport.catalog(), new Locations(TestSupport.preferences()), TestSupport.preferences(), TestSupport.targets());

    @Test
    void readsRequirementsOnlyFromTheRightParts() {
        JobAnalysis a = analyzer.byRules(JAVA_JOB);
        assertThat(a.minYears()).isEqualTo(8);
        assertThat(a.maxYears()).isEqualTo(12);
        assertThat(a.requirements()).extracting(Requirement::label).contains("Java", "Spring Boot", "Kafka", "GraphQL").doesNotContain("Python", "Go", "Rust");
        assertThat(a.requirements()).filteredOn(r -> r.anyOf().size() > 1).singleElement().satisfies(r -> assertThat(r.anyOf()).contains("Terraform", "Jenkins"));
        assertThat(a.requirements()).filteredOn(r -> r.label().equals("GraphQL")).allMatch(r -> !r.mandatory());
        assertThat(a.requirements()).filteredOn(r -> r.label().equals("Kubernetes")).allMatch(r -> !r.mandatory());
    }

    @Test
    void goodFitScoresHighAndWrongStackScoresLow() {
        Match java = scorer.match("Senior Backend Engineer", analyzer.byRules(JAVA_JOB), TestSupport.profile());
        assertThat(java.score()).isGreaterThanOrEqualTo(75);
        assertThat(java.missingOptional()).contains("GraphQL");
        Match python = scorer.match("Senior Backend Engineer", analyzer.byRules("Requirements:\n- Python and Django\n- PyTorch and machine learning\n- Golang\n- React\n- Snowflake\n- 3 years"), TestSupport.profile());
        assertThat(python.score()).isLessThan(50);
        assertThat(python.missingMandatory()).contains("Python");
        assertThat(python.penalty()).isGreaterThan(0);
    }

    @Test
    void thinPostingsCannotReachTheApplicationThreshold() {
        Match m = scorer.match("Senior Backend Engineer", analyzer.byRules("Requirements:\n- Java\n- Spring Boot"), TestSupport.profile());
        assertThat(m.lowConfidence()).isTrue();
        assertThat(m.score()).isLessThanOrEqualTo(Scorer.LOW_CONFIDENCE_CAP);
        assertThat(scorer.match("Senior Backend Engineer", analyzer.byRules("Come and join us!"), TestSupport.profile()).score()).isNull();
    }

    @Test
    void otherProfessionsAreNotRelevantHoweverWellTheSoftSkillsFit() {
        JobAnalysis soft = analyzer.byRules("Requirements:\n- Mentoring\n- System design\n- 8 years of experience");
        assertThat(scorer.match("Function Safety Engineer", soft, TestSupport.profile()).score()).isLessThanOrEqualTo(Scorer.DIFFERENT_FIELD_CAP);
        assertThat(scorer.match("Software Asset Management Specialist", soft, TestSupport.profile()).score()).isLessThanOrEqualTo(Scorer.DIFFERENT_FIELD_CAP);
        assertThat(scorer.match(".NET Developer", analyzer.byRules(JAVA_JOB), TestSupport.profile()).limit()).contains("C#/.NET");
        assertThat(scorer.match("Technical Lead", analyzer.byRules(JAVA_JOB), TestSupport.profile()).limit()).isNull();
    }

    @Test
    void unspokenEverydayPracticeIsNotPenalised() {
        Match m = scorer.match("Staff Engineer, Java", analyzer.byRules("Requirements:\n- Java and Spring Boot\n- Microservices with Kafka\n- PostgreSQL\n- Docker\n- Unit testing and design patterns"), TestSupport.profile());
        assertThat(m.missingMandatory()).isEmpty();
        assertThat(m.penalty()).isZero();
        assertThat(m.missingOptional()).contains("Design Patterns");
    }

    @Test
    void softwareJobsInAnUnnamedStackStayBelowAStrongMatch() {
        JobAnalysis a = analyzer.byRules("Requirements:\n- System design\n- AWS\n- Docker\n- Kubernetes\n- Distributed systems\n- Kafka");
        assertThat(scorer.match("Staff Software Engineer (Filesystem)", a, TestSupport.profile()).score()).isLessThanOrEqualTo(Scorer.OTHER_STACK_CAP);
    }

    @Test
    void textAboutTheEmployerIsNotARequirement() {
        String job = "MongoDB is a data platform on AWS, Azure and Google Cloud that uses machine learning.\nRequirements:\n- 5+ years with Java\n- Kafka\n- Docker\n"
                + "To apply\nFor 30+ years, MongoDB has served customers with AI agents.\nWe may use machine learning in our hiring process.";
        JobAnalysis a = analyzer.byRules(job, "MongoDB");
        assertThat(a.requirements()).extracting(r -> r.label()).containsExactly("Java", "Kafka", "Docker");
        assertThat(a.minYears()).isEqualTo(5);
        assertThat(analyzer.byRules("Requirements:\n- Java\n- Experience with MongoDB\n- Docker", "MongoDB").requirements()).extracting(r -> r.label()).contains("MongoDB");
    }

    @Test
    void theLongestExperienceIsTheTotal() {
        assertThat(analyzer.byRules("Requirements:\n- 2+ years with Kafka\n- 8+ years of software engineering").minYears()).isEqualTo(8);
        assertThat(analyzer.byRules("Requirements:\n- 8 years of engineering\n- 12 years preferred").minYears()).isEqualTo(8);
    }

    @Test
    void aListedSkillIsNeverCalledMissingAndASimilarOneCountsInPart() {
        // The resume lists Terraform without showing its use, and knows AWS but not Azure.
        Match m = scorer.match("Senior Backend Engineer", analyzer.byRules("Requirements:\n- Java\n- Spring Boot\n- Kafka\n- Terraform\n- Azure\n- Docker"), TestSupport.profile());
        assertThat(m.matching()).contains("Terraform").doesNotContain("Azure");
        assertThat(m.missingMandatory()).containsExactly("Azure");
        assertThat(m.penalty()).isZero();
        assertThat(m.score()).isGreaterThan(75);
    }

    @Test
    void aJobInOtherLanguagesStaysBelowTheRelevanceLine() {
        Match m = scorer.match("Senior Backend Engineer", analyzer.byRules("Requirements:\n- Strong experience in Go for services\n- Kafka\n- PostgreSQL\n- Docker\n- Kubernetes\n- AWS"), TestSupport.profile());
        assertThat(m.score()).isLessThanOrEqualTo(Scorer.OTHER_LANGUAGE_CAP);
        assertThat(m.limit()).contains("Go");
    }

    @Test
    void muchMoreExperienceThanTheResumeShowsCostsPoints() {
        String skills = "\n- Java\n- Spring Boot\n- Kafka\n- Docker\n- AWS\n- PostgreSQL";
        double fits = scorer.match("Backend Architect", analyzer.byRules("Requirements:\n- 10+ years of experience" + skills), TestSupport.profile()).score();
        double far = scorer.match("Backend Architect", analyzer.byRules("Requirements:\n- 18+ years of experience" + skills), TestSupport.profile()).score();
        assertThat(fits - far).isGreaterThan(20);
    }

    @Test
    void criterionWeightsAddUpTo100() {
        assertThat(java.util.Arrays.stream(SkillCategory.values()).mapToInt(c -> c.weight).sum()).isEqualTo(100);
    }

    private static Match match(double score) {
        return new Match(score, "", false, null, List.of(), List.of(), List.of(), List.of(), "", 0);
    }

    @Test
    void overallScoreFollowsTheFormula() {
        ScoreCard c = Scorer.combine(match(90), 80.0, 100.0, 70.0, 100.0);
        assertThat(c.overall()).isEqualTo(87.0);
        assertThat(c.coverage()).isEqualTo(1.0);
        assertThat(c.unknownFactors()).isEmpty();
    }

    @Test
    void unknownFactorsAreDisclosedAndNeverCountAsPoints() {
        ScoreCard c = Scorer.combine(match(80), null, null, null, 100.0);
        assertThat(c.overall()).isEqualTo(82.2);
        assertThat(c.coverage()).isEqualTo(0.45);
        assertThat(c.unknownFactors()).containsExactly("company quality", "compensation", "career growth");
    }

    @Test
    void compensationIsMeasuredAgainstTheExpectedCtc() {
        assertThat(scorer.compensation(null)).isNull();
        assertThat(scorer.compensation(60.0)).isEqualTo(100);
        assertThat(scorer.compensation(24.0)).isEqualTo(80);
        assertThat(scorer.compensation(12.0)).isEqualTo(35);
    }
}
