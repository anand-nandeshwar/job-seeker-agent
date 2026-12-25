package com.jobseeker.match;

import com.jobseeker.company.Company;
import com.jobseeker.company.CompanyAssessment;
import com.jobseeker.company.QualityCriterion;
import com.jobseeker.config.AgentProperties.Preferences;
import com.jobseeker.config.UserPreferences;
import com.jobseeker.job.JobPosting;
import com.jobseeker.job.Locations;
import com.jobseeker.match.JobAnalysis.Requirement;
import com.jobseeker.match.ScoreCard.Criterion;
import com.jobseeker.match.ScoreCard.Match;
import com.jobseeker.resume.CandidateProfile;
import com.jobseeker.resume.JobField;
import com.jobseeker.resume.JobTargets;
import com.jobseeker.resume.JobTargets.Targets;
import com.jobseeker.resume.RoleRecommender;
import com.jobseeker.resume.SkillCatalog;
import com.jobseeker.resume.SkillCategory;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/** All arithmetic lives here, in plain code. The model supplies evidence; it never supplies a job's score. */
@Component
public class Scorer {
    static final int PENALTY_PER_MISSING_MANDATORY = 4;
    static final int MAX_PENALTY = 24;
    static final int MIN_REQUIREMENTS = 5;
    /** A thin posting cannot prove a strong match, and must not trigger an automatic application. */
    static final double LOW_CONFIDENCE_CAP = 75;
    /** Below the relevance line: soft skills alone must not make a different profession look like a match. */
    static final double DIFFERENT_FIELD_CAP = 45;
    /** A software job that names none of the user's languages may still fit, but not strongly. */
    static final double OTHER_STACK_CAP = 65;
    /** Everyday engineering practice that resumes rarely spell out. Listed when missing, but never penalised like a missing core skill. */
    private static final Set<String> COMMON_PRACTICE = Set.of("Object-Oriented Design", "Unit Testing", "Data Structures & Algorithms", "Design Patterns",
            "Scalability & Resilience", "Code Review", "Mentoring", "Stakeholder Management", "CI/CD", "Observability");
    private static final Set<String> LANGUAGES = Set.of("Java", "Kotlin", "Scala", "Python", "Go", "Node.js", "C#/.NET", "C/C++", "Rust", "Ruby", "PHP");
    private static final Pattern SOFTWARE_TITLE = Pattern.compile(
            "\\b(software (?:development )?(?:engineer|developer|architect|engineering)|back-?end|back end|java|spring|full-?stack|full stack|sde|platform engineer|microservices?|technical staff|mts)\\b", Pattern.CASE_INSENSITIVE);
    /** Below the relevance line: without a required licence or degree the application would be turned down. */
    static final double QUALIFICATION_CAP = 55;
    private static final double OPTIONAL_WEIGHT = 0.4;
    /** At this credit and above a requirement counts as met. */
    private static final double MET = 0.5;

    private final SkillCatalog catalog;
    private final Locations locations;
    private final UserPreferences user;
    private final JobTargets targets;

    public Scorer(SkillCatalog catalog, Locations locations, UserPreferences user, JobTargets targets) {
        this.catalog = catalog;
        this.locations = locations;
        this.user = user;
        this.targets = targets;
    }

    public ScoreCard score(JobPosting job, JobAnalysis analysis, CandidateProfile profile, Company company) {
        Match match = match(job.getTitle(), analysis, profile, job.isExcerpt());
        CompanyAssessment assessment = company.assessment();
        Integer growthRating = assessment == null ? null : assessment.score(QualityCriterion.CAREER_GROWTH);
        return combine(match, company.getQualityScore(), compensation(job.getSalaryMaxLpa()),
                growthRating == null ? null : growthRating.doubleValue(), locations.fit(job.getLocation()));
    }

    static ScoreCard combine(Match match, Double company, Double pay, Double growth, Double location) {
        List<String> unknown = new ArrayList<>();
        double sum = 0;
        double weight = 0;
        Object[][] factors = {{"resume match", match.score(), 0.40}, {"company quality", company, 0.30},
                {"compensation", pay, 0.15}, {"career growth", growth, 0.10}, {"location fit", location, 0.05}};
        for (Object[] f : factors) {
            if (f[1] == null) {
                unknown.add((String) f[0]);
            } else {
                sum += (Double) f[1] * (Double) f[2];
                weight += (Double) f[2];
            }
        }
        // Without a resume match there is nothing personal to rank on.
        Double overall = match.score() == null ? null : round(sum / weight);
        return new ScoreCard(match, company, pay, growth, location, overall, Math.round(weight * 100) / 100.0, unknown);
    }

    Match match(String title, JobAnalysis analysis, CandidateProfile profile) {
        return match(title, analysis, profile, false);
    }

    /** Everything in the resume that can meet a requirement, by name. */
    static Set<String> evidence(CandidateProfile p) {
        Set<String> out = new LinkedHashSet<>();
        p.skills().forEach(s -> out.add(s.skill()));
        out.addAll(p.certifications());
        out.addAll(p.education());
        return out;
    }

    /** @param excerpt whether only the start of the posting was read */
    Match match(String title, JobAnalysis analysis, CandidateProfile profile, boolean excerpt) {
        Map<String, Double> credit = RoleRecommender.credits(profile, catalog);
        Targets wanted = targets.of(profile);
        JobField field = wanted.main();
        if (field == JobField.GENERAL) {
            profile.certifications().forEach(c -> credit.put(c, 1.0));
            profile.education().forEach(e -> credit.put(e, 1.0));
        }
        Set<String> missingQualifications = new LinkedHashSet<>();
        Set<String> matching = new LinkedHashSet<>();
        Set<String> missingMandatory = new LinkedHashSet<>();
        Set<String> missingOptional = new LinkedHashSet<>();
        List<Criterion> criteria = new ArrayList<>();
        double sum = 0;
        double weight = 0;
        int technical = 0;
        int gaps = 0;
        for (SkillCategory category : SkillCategory.values()) {
            double got = 0;
            double possible = 0;
            int met = 0;
            int share = field.weight(category);
            // Outside the user's field, testing is an everyday practice and not a must-have.
            boolean practice = category == SkillCategory.TESTING && share == 0;
            Set<String> gapsHere = new LinkedHashSet<>();
            // The list may have moved a skill to another group since the posting was read.
            List<Requirement> reqs = analysis.requirements().stream().filter(r -> field.place(catalog.categoryOf(r.anyOf().getFirst(), r.category())) == category).toList();
            for (Requirement r : reqs) {
                String best = r.anyOf().stream().max(java.util.Comparator.comparingDouble(s -> credit.getOrDefault(s, 0.0))).orElseThrow();
                double c = credit.getOrDefault(best, 0.0);
                double covered = r.coveredBy() == null ? 0 : credit.getOrDefault(r.coveredBy(), 0.0);
                if (covered > c) {
                    c = covered;
                    best = r.anyOf().getFirst();
                }
                boolean core = r.mandatory() && !practice && !COMMON_PRACTICE.containsAll(r.anyOf());
                double w = core ? 1 : OPTIONAL_WEIGHT;
                got += w * c;
                possible += w;
                if (c >= MET) {
                    matching.add(best);
                    met++;
                } else {
                    (core ? missingMandatory : missingOptional).add(r.label());
                    if (core) gapsHere.add(r.label());
                    if (core && category == SkillCategory.QUALIFICATION) missingQualifications.add(r.label());
                }
            }
            // Several missing skills of one other field, such as HTML and React for a backend developer, are one gap.
            gaps += share == 0 && category != SkillCategory.OTHER && category != SkillCategory.LEADERSHIP ? Math.min(1, gapsHere.size()) : gapsHere.size();
            technical += reqs.size();
            Double score = possible == 0 ? null : 100 * got / possible;
            String detail = reqs.isEmpty() ? "Not asked for" : met + " of " + reqs.size() + " requirements met";
            if (category == SkillCategory.LEADERSHIP) {
                Double years = experience(analysis, profile);
                if (years != null) {
                    score = score == null ? years : (score + years) / 2;
                    detail = (reqs.isEmpty() ? "" : detail + "; ") + experienceNote(analysis, profile);
                }
            }
            criteria.add(new Criterion(category, share, score == null ? null : round(score), detail));
            if (score != null) {
                sum += score * share;
                weight += share;
            }
        }
        missingOptional.removeAll(missingMandatory);
        boolean thin = technical < MIN_REQUIREMENTS;
        int penalty = Math.min(MAX_PENALTY, PENALTY_PER_MISSING_MANDATORY * gaps);
        Double score = technical == 0 || weight == 0 ? null : Math.max(0, sum / weight - penalty);
        String limit = null;
        if (thin && score != null && score > LOW_CONFIDENCE_CAP) {
            score = LOW_CONFIDENCE_CAP;
            limit = "The posting names few requirements, so this score is capped at 75.";
        }
        if (excerpt && score != null) {
            score = Math.min(score, LOW_CONFIDENCE_CAP);
            limit = "Only the start of the posting was available, so this is a rough score of 75 at most. Paste the full description for a proper one.";
        }
        if (!missingQualifications.isEmpty() && score != null && score > QUALIFICATION_CAP) {
            score = QUALIFICATION_CAP;
            limit = "The job requires " + String.join(", ", missingQualifications) + ", which I did not find in your resume, so this score is capped at 55.";
        }
        Cap cap = stackCap(title, analysis, credit, wanted);
        if (cap != null && score != null && score > cap.at()) {
            score = cap.at();
            limit = cap.why();
        }
        score = score == null ? null : round(score);
        return new Match(score, label(score), thin || excerpt, limit, criteria, List.copyOf(matching), List.copyOf(missingMandatory),
                List.copyOf(missingOptional), experienceNote(analysis, profile), penalty);
    }

    private record Cap(double at, String why) {}

    private Cap stackCap(String title, JobAnalysis analysis, Map<String, Double> credit, Targets wanted) {
        JobField field = wanted.main();
        if (field == JobField.GENERAL) {
            return wanted.named(title) ? null : new Cap(DIFFERENT_FIELD_CAP, "The title is not one you are looking for, so this score is capped at 45.");
        }
        List<String> named = catalog.find(title).stream().filter(s -> LANGUAGES.contains(s) || field.titleSkills.contains(s)).toList();
        if (!named.isEmpty()) {
            return named.stream().anyMatch(l -> credit.getOrDefault(l, 0.0) >= MET) ? null
                    : new Cap(DIFFERENT_FIELD_CAP, "The job is built around " + String.join(", ", named) + ", which your resume does not show, so this score is capped at 45.");
        }
        // Outside the known fields there is no list of defining skills to check against.
        if (wanted.named(title)) return null;
        boolean byLanguage = field.core.isEmpty() || field == JobField.FULL_STACK || field == JobField.AI;
        boolean usesYourStack = analysis.requirements().stream().flatMap(r -> r.anyOf().stream())
                .filter(s -> credit.getOrDefault(s, 0.0) >= MET && !COMMON_PRACTICE.contains(s))
                .anyMatch(s -> byLanguage && (LANGUAGES.contains(s) || s.startsWith("Spring")) || field.core.contains(catalog.categoryOf(s, SkillCategory.LEADERSHIP)));
        if (usesYourStack) return null;
        boolean software = SOFTWARE_TITLE.matcher(title).find();
        if (field != JobField.BACKEND) {
            return software || field.names(title)
                    ? new Cap(OTHER_STACK_CAP, "The posting does not name a core " + field.label + " skill from your resume, so this score is capped at 65.")
                    : new Cap(DIFFERENT_FIELD_CAP, "Neither the title nor the requirements mention a core " + field.label + " skill from your resume, so this score is capped at 45.");
        }
        return software
                ? new Cap(OTHER_STACK_CAP, "The posting does not name a programming language from your resume, so this score is capped at 65.")
                : new Cap(DIFFERENT_FIELD_CAP, "Neither the title nor the requirements mention a programming language from your resume, so this score is capped at 45.");
    }

    private static Double experience(JobAnalysis a, CandidateProfile p) {
        if (a.minYears() == null || p.totalYears() == null) return null;
        double short_ = a.minYears() - p.totalYears();
        if (short_ > 0) return Math.max(0, 100 - 25 * short_);
        if (a.maxYears() != null && p.totalYears() > a.maxYears()) return Math.max(40, 100 - 15 * (p.totalYears() - a.maxYears()));
        return 100.0;
    }

    private static String experienceNote(JobAnalysis a, CandidateProfile p) {
        if (a.minYears() == null) return "The posting does not state years of experience";
        if (p.totalYears() == null) return "Asks for " + a.experienceLabel() + "; the resume does not state a total";
        return "Asks for " + a.experienceLabel() + "; the resume shows " + (p.totalYears() % 1 == 0 ? String.valueOf(p.totalYears().intValue()) : p.totalYears().toString());
    }

    Double compensation(Double maxLpa) {
        Preferences preferences = user.current();
        if (maxLpa == null || preferences.expectedCtcLpa() == null || preferences.preferredMinLpa() == null) return null;
        double expected = preferences.expectedCtcLpa();
        double floor = preferences.preferredMinLpa();
        if (maxLpa >= expected) return 100.0;
        if (maxLpa >= floor) return round(80 + 20 * (maxLpa - floor) / Math.max(0.1, expected - floor));
        return round(70 * maxLpa / floor);
    }

    public static String label(Double score) {
        if (score == null) return "Not enough information";
        return score >= 90 ? "Excellent match" : score >= 80 ? "Strong match" : score >= 70 ? "Good match"
                : score >= 60 ? "Moderate match" : "Not recommended";
    }

    private static double round(double v) {
        return Math.round(v * 10) / 10.0;
    }
}
