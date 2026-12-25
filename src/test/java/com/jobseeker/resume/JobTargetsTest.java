package com.jobseeker.resume;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobseeker.TestSupport;
import com.jobseeker.job.Locations;
import com.jobseeker.match.JobAnalyzer;
import com.jobseeker.match.ScoreCard.Match;
import com.jobseeker.match.ScorerAccess;
import com.jobseeker.resume.JobTargets.Targets;
import java.util.Arrays;
import org.junit.jupiter.api.Test;

class JobTargetsTest {
    private static final String FRONTEND = """
            Ravi Kumar
            Summary
            Frontend developer with 4 years of experience.
            Experience
            Built React and TypeScript screens with Redux, HTML and CSS.
            Moved React and TypeScript apps to Next.js and wrote Jest tests.
            Improved Core Web Vitals of React pages with CSS and TypeScript changes over REST APIs.
            """;
    private static final String TESTER = """
            Meera Nair
            Summary
            QA engineer with 6 years of experience.
            Experience
            Built a Selenium and TestNG automation framework in Java.
            Automated API testing with Postman and Rest Assured, run in Jenkins.
            Wrote test plans and test cases and ran regression testing. Load testing with JMeter.
            """;
    private static final String DATA = """
            Arun Das
            Summary
            Data engineer with 7 years of experience.
            Experience
            Built ETL data pipelines in Python and PySpark, scheduled with Airflow.
            Modelled a data warehouse in Snowflake with SQL and dbt.
            Ran Spark and Kafka ingestion on AWS.
            """;

    private static CandidateProfile profile(String resume) {
        return new ResumeProfiler(TestSupport.NO_AI, TestSupport.catalog()).profile(resume);
    }

    private static Targets targets(String resume, String... titles) {
        return TestSupport.targets(titles).of(profile(resume));
    }

    @Test
    void aBackendResumeCollectsWhatItAlwaysDid() {
        Targets t = targets(TestSupport.resume());
        assertThat(t.main()).isEqualTo(JobField.BACKEND);
        assertThat(Arrays.asList("Senior Java Developer", "Software Engineer II", "Staff Engineer, Payments", "Full Stack Engineer", "SAP Java Developer", "DevOps Engineer")).allMatch(t::wants);
        assertThat(Arrays.asList("Frontend Engineer", "QA Engineer", "Android Developer", "Data Scientist", "SAP Consultant", "Sales Engineer", "Software Engineer Intern", "Accountant")).noneMatch(t::wants);
    }

    @Test
    void otherResumesCollectTheirOwnJobs() {
        Targets frontend = targets(FRONTEND);
        assertThat(frontend.main()).isEqualTo(JobField.FRONTEND);
        assertThat(Arrays.asList("Front-End Engineer", "Senior UI Developer", "React Developer", "Software Engineer", "Full Stack Developer")).allMatch(frontend::wants);
        assertThat(Arrays.asList("Java Backend Engineer", "DevOps Engineer", "QA Engineer", "Frontend Intern")).noneMatch(frontend::wants);
        Targets tester = targets(TESTER);
        assertThat(tester.main()).isEqualTo(JobField.QA);
        assertThat(Arrays.asList("SDET II", "Senior QA Engineer", "Software Test Engineer", "Software Development Engineer in Test", "Quality Assurance Analyst")).allMatch(tester::wants);
        assertThat(Arrays.asList("Software Engineer", "Java Developer", "Mechanical Quality Engineer", "PLC Automation Engineer")).noneMatch(tester::wants);
        Targets data = targets(DATA);
        assertThat(data.main()).isEqualTo(JobField.DATA);
        assertThat(data.wants("Senior Data Engineer")).isTrue();
        assertThat(data.wants("Frontend Engineer")).isFalse();
    }

    @Test
    void scoresAreBuiltAroundTheResumesField() {
        String job = "Requirements:\n- 3+ years of experience\n- React and TypeScript\n- HTML and CSS\n- Redux\n- REST APIs\n- Jest";
        String java = "Requirements:\n- 3+ years of experience\n- Java and Spring Boot\n- Microservices\n- Kafka\n- PostgreSQL";
        assertThat(score("Frontend Engineer", job, FRONTEND).score()).isGreaterThanOrEqualTo(80);
        assertThat(score("Software Engineer", java, FRONTEND).score()).isLessThan(50);
        assertThat(score("Frontend Engineer", job, TestSupport.resume()).score()).isLessThan(50);
        assertThat(score("SDET", "Requirements:\n- Selenium\n- Test automation\n- API testing\n- Test plans\n- Jenkins\n- Java", TESTER).score()).isGreaterThanOrEqualTo(75);
        assertThat(score("Frontend Engineer", job, FRONTEND).criteria()).filteredOn(c -> c.share() > 0).extracting(c -> c.category()).contains(SkillCategory.FRONTEND);
    }

    private static Match score(String title, String description, String resume) {
        return ScorerAccess.match(title, new JobAnalyzer(TestSupport.NO_AI, TestSupport.catalog()).byRules(description), profile(resume),
                new Locations(TestSupport.preferences()), TestSupport.targets());
    }

    @Test
    void theUsersTitlesReplaceTheSuggestedOnes() {
        Targets t = targets(TestSupport.resume(), "Data Engineer", "Scrum Master", "Embedded C++ Developer");
        assertThat(t.main()).isEqualTo(JobField.DATA);
        assertThat(Arrays.asList("Data Engineer", "Senior Scrum Master - Payments", "Lead Embedded Engineer, C++")).allMatch(t::wants);
        assertThat(Arrays.asList("Java Developer", "Web Master", "Embedded Engineer")).noneMatch(t::wants);
        assertThat(targets(TestSupport.resume(), "DevOps Engineer", "Java Developer").main()).isEqualTo(JobField.BACKEND);
        // A bare "Software Engineer" means the resume's own field.
        assertThat(targets(FRONTEND, "Software Engineer").main()).isEqualTo(JobField.FRONTEND);
    }

    @Test
    void aResumeOutsideSoftwareCollectsNothingUntilTitlesAreGiven() {
        String nurse = "Asha\nSummary\nNurse with 8 years of experience\nExperience\nCared for patients in intensive care.";
        assertThat(targets(nurse).empty()).isTrue();
        assertThat(targets(nurse, "Staff Nurse").wants("Senior Staff Nurse (ICU)")).isTrue();
        assertThat(targets(nurse, "Staff Nurse").wants("Staff Engineer")).isFalse();
    }

    @Test
    void everyFieldsWeightsAddUpTo100AndEverySuggestionNamesAField() throws Exception {
        for (JobField f : JobField.values()) {
            assertThat(Arrays.stream(SkillCategory.values()).mapToInt(f::weight).sum()).as(f.name()).isEqualTo(100);
        }
        for (String resume : new String[] {TestSupport.resume(), FRONTEND, TESTER, DATA}) {
            assertThat(new RoleRecommender(TestSupport.NO_AI, TestSupport.catalog()).byRules(profile(resume))).isNotEmpty().allMatch(r -> !JobField.of(r.title()).isEmpty());
        }
    }
}
