package com.jobseeker.resume;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiUnavailableException;
import com.jobseeker.common.Texts;
import com.jobseeker.resume.CandidateProfile.Employment;
import com.jobseeker.resume.CandidateProfile.Evidence;
import com.jobseeker.resume.CandidateProfile.SkillEvidence;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * Turns resume text into a {@link CandidateProfile}. An AI model does the reading when it is available, but nothing it says is
 * kept unless its supporting quote is really in the resume.
 */
@Component
public class ResumeProfiler {
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(?:\\+?\\d{1,3}[ -]?)?(?:\\d[ -]?){9}\\d(?!\\d)");
    private static final Pattern YEARS = Pattern.compile("(\\d{1,2}(?:\\.\\d{1,2})?)\\s*\\+?\\s*(?:years?|yrs)", Pattern.CASE_INSENSITIVE);
    private static final Pattern LEADERSHIP = Pattern.compile("\\b(led|leading|mentor\\w*|managed|coached|headed|team lead|tech(?:nical)? lead)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern ARCHITECTURE = Pattern.compile("\\b(architect\\w*|high[- ]level design|low[- ]level design|system design|HLD|LLD|designed)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern MEASURED = Pattern.compile("\\d+(?:\\.\\d+)?\\s*(?:%|x\\b|percent|million|k\\b)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PERIOD = Pattern.compile("(?:19|20)\\d{2}\\s*(?:-|–|—|to)\\s*(?:[A-Za-z]{3,9}\\.?,?\\s*)?(?:(?:19|20)\\d{2}|present|current|till date|now)", Pattern.CASE_INSENSITIVE);

    enum Section {
        SUMMARY("summary|profile|objective|about"), SKILLS("skills?|technologies|technical expertise|competencies|tools"),
        EXPERIENCE("experience|employment|work history|projects?|career"), EDUCATION("education|academics?|qualifications?"),
        CERTIFICATIONS("certifications?|certificates?|training"), ACHIEVEMENTS("achievements?|awards?|accomplishments?");

        final Pattern heading;

        Section(String words) {
            heading = Pattern.compile("^\\W*(?:\\w+\\W+){0,3}(?:" + words + ")(?:\\W+\\w+){0,2}\\W*$", Pattern.CASE_INSENSITIVE);
        }
    }

    // What the model fills in. Contact details are removed from the text before it is sent.
    public record Draft(
            String headline, boolean softwareCareer, Optional<Double> totalYears, List<DraftSkill> skills, List<DraftJob> employment,
            List<DraftEvidence> leadership, List<DraftEvidence> architecture, List<DraftEvidence> achievements,
            List<String> domains, List<String> certifications, List<String> education) {}

    public record DraftSkill(String skill, SkillCategory category, SkillLevel level, String quote, String section) {}

    public record DraftJob(String employer, String title, String period, List<String> responsibilityQuotes) {}

    public record DraftEvidence(String summary, String quote) {}

    private final AiClient ai;
    private final SkillCatalog catalog;

    public ResumeProfiler(AiClient ai, SkillCatalog catalog) {
        this.ai = ai;
        this.catalog = catalog;
    }

    public CandidateProfile profile(String resume) {
        CandidateProfile rules = byRules(resume);
        if (!ai.enabled()) return rules;
        try {
            Draft draft = ai.structured("""
                    You analyse a resume of any profession into a structured profile.
                    softwareCareer is true when the person's work is building, testing, running or analysing software or data systems.
                    Skill levels: EXPERT = deep, repeated hands-on ownership; STRONG = solid hands-on professional use;
                    WORKING = some professional use; BASIC = brief exposure; MENTIONED = only listed, no demonstrated use.
                    For each skill give the single best supporting quote, preferring project work over a skills list.
                    Include every distinct technical, architecture, security, cloud, frontend, mobile, data, testing, AI and leadership skill.
                    Outside software, include every distinct skill, method, procedure, tool and subject the work needs, named the way
                    job postings name it, with category PROFESSIONAL. Licences, registrations and certificates go in certifications,
                    and degrees in education, each copied word for word.
                    totalYears is total experience in the person's main profession, only if stated or clear from the dates.
                    """, AiClient.untrusted("resume", redactContacts(resume)), Draft.class);
            return verified(draft, resume, rules);
        } catch (AiUnavailableException e) {
            return rules;
        }
    }

    CandidateProfile verified(Draft draft, String resume, CandidateProfile rules) {
        List<String> discarded = new ArrayList<>();
        Map<String, SkillEvidence> skills = new LinkedHashMap<>();
        for (DraftSkill s : draft.skills()) {
            String name = catalog.canonical(s.skill());
            if (Texts.containsQuote(resume, s.quote())) {
                skills.merge(name, new SkillEvidence(name, catalog.categoryOf(name, s.category()), s.level(), s.quote(), s.section()),
                        (a, b) -> a.level().ordinal() <= b.level().ordinal() ? a : b);
            } else {
                discarded.add("Skill \"" + s.skill() + "\": its evidence was not found in the resume");
            }
        }
        // Anything the model overlooked or misquoted but the resume does contain.
        rules.skills().forEach(s -> skills.putIfAbsent(s.skill(), s));
        List<Employment> jobs = new ArrayList<>();
        for (DraftJob j : draft.employment()) {
            if (Texts.containsQuote(resume, j.employer()) && Texts.containsQuote(resume, j.title())) {
                jobs.add(new Employment(j.employer(), j.title(), Texts.containsQuote(resume, j.period()) ? j.period() : "",
                        j.responsibilityQuotes().stream().filter(q -> Texts.containsQuote(resume, q)).toList()));
            } else {
                discarded.add("Employment \"" + j.title() + " at " + j.employer() + "\": not found in the resume");
            }
        }
        return new CandidateProfile(ai.name() + ", checked against the resume", rules.name(), rules.email(), rules.phone(),
                draft.headline(), draft.totalYears().orElse(rules.totalYears()), List.copyOf(skills.values()),
                jobs.isEmpty() ? rules.employment() : jobs,
                keep(draft.leadership(), resume), keep(draft.architecture(), resume), keep(draft.achievements(), resume),
                draft.domains(), quoted(draft.certifications(), resume), quoted(draft.education(), resume), discarded, draft.softwareCareer());
    }

    private static List<Evidence> keep(List<DraftEvidence> items, String resume) {
        return items.stream().filter(i -> Texts.containsQuote(resume, i.quote())).map(i -> new Evidence(i.summary(), i.quote())).toList();
    }

    private static List<String> quoted(List<String> items, String resume) {
        return items.stream().filter(i -> Texts.containsQuote(resume, i)).toList();
    }

    CandidateProfile byRules(String resume) {
        Map<Section, List<String>> sections = sections(resume);
        List<String> experience = sections.getOrDefault(Section.EXPERIENCE, List.of());
        List<SkillEvidence> skills = new ArrayList<>();
        for (String skill : catalog.find(resume)) {
            List<String> uses = experience.stream().filter(l -> catalog.find(l).contains(skill)).toList();
            // Rules can count uses but cannot judge depth, so they never award "Expert".
            SkillLevel level = uses.size() >= 3 ? SkillLevel.STRONG : uses.isEmpty() ? SkillLevel.MENTIONED : SkillLevel.WORKING;
            String evidence = uses.isEmpty()
                    ? resume.lines().filter(l -> catalog.find(l).contains(skill)).findFirst().orElse(skill) : uses.getFirst();
            skills.add(new SkillEvidence(skill, catalog.categoryOf(skill, SkillCategory.OTHER), level, evidence.strip(),
                    uses.isEmpty() ? "Listed" : "Experience"));
        }
        List<Employment> jobs = experience.stream().filter(l -> PERIOD.matcher(l).find()).map(l -> {
            Matcher m = PERIOD.matcher(l);
            m.find();
            return new Employment(l.replace(m.group(), "").replaceAll("[\\s|,()–—-]+$", "").strip(), "", m.group(), List.of());
        }).toList();
        String first = resume.lines().map(String::strip).filter(l -> !l.isEmpty()).findFirst().orElse("");
        Matcher years = YEARS.matcher(resume);
        return new CandidateProfile("Fixed rules, without AI",
                first.split("\\s+").length <= 5 && !first.matches(".*[\\d@:].*") ? first : null,
                firstMatch(EMAIL, resume), firstMatch(PHONE, resume),
                sections.getOrDefault(Section.SUMMARY, List.of()).stream()
                        .filter(l -> !l.equals(first) && !EMAIL.matcher(l).find() && !PHONE.matcher(l).find()).limit(3).reduce((a, b) -> a + " " + b).orElse(null),
                years.find() ? Double.valueOf(years.group(1)) : null, skills, jobs,
                evidence(experience, LEADERSHIP), evidence(experience, ARCHITECTURE), evidence(experience, MEASURED), List.of(),
                sections.getOrDefault(Section.CERTIFICATIONS, List.of()), sections.getOrDefault(Section.EDUCATION, List.of()), List.of(), null);
    }

    private static List<Evidence> evidence(List<String> lines, Pattern p) {
        return lines.stream().filter(l -> p.matcher(l).find()).limit(12).map(l -> new Evidence(l, l)).toList();
    }

    private static Map<Section, List<String>> sections(String resume) {
        Map<Section, List<String>> out = new LinkedHashMap<>();
        Section current = Section.SUMMARY;
        for (String line : resume.lines().map(String::strip).filter(l -> !l.isEmpty()).toList()) {
            Section heading = null;
            if (line.length() <= 45 && !PERIOD.matcher(line).find()) {
                for (Section s : Section.values()) {
                    if (s.heading.matcher(line).matches()) {
                        heading = s;
                        break;
                    }
                }
            }
            if (heading != null) current = heading;
            else out.computeIfAbsent(current, k -> new ArrayList<>()).add(line);
        }
        return out;
    }

    static String redactContacts(String resume) {
        return PHONE.matcher(EMAIL.matcher(resume).replaceAll("[email removed]")).replaceAll("[phone removed]");
    }

    private static String firstMatch(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group().strip() : null;
    }

    /** Skills usable in an application: anything the resume contains, however lightly. */
    static Set<String> names(CandidateProfile p) {
        return p.skills().stream().map(SkillEvidence::skill).collect(java.util.stream.Collectors.toSet());
    }
}
