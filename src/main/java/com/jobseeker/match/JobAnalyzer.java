package com.jobseeker.match;

import com.jobseeker.ai.AiClient;
import com.jobseeker.common.Texts;
import com.jobseeker.job.JobPosting;
import com.jobseeker.match.JobAnalysis.Requirement;
import com.jobseeker.match.JobAnalysis.WorkNature;
import com.jobseeker.resume.SkillCatalog;
import com.jobseeker.resume.SkillCategory;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Extracts requirements from a job description: by rules for every job, by the AI model for the most promising ones. */
@Component
public class JobAnalyzer {
    private static final Pattern YEARS_RANGE = Pattern.compile("(\\d{1,2})\\s*(?:\\+)?\\s*(?:-|–|—|to)\\s*(\\d{1,2})\\s*\\+?\\s*(?:years?|yrs)", Pattern.CASE_INSENSITIVE);
    private static final Pattern YEARS_MIN = Pattern.compile("(\\d{1,2})\\s*\\+?\\s*(?:or more\\s*)?(?:years?|yrs)", Pattern.CASE_INSENSITIVE);
    private static final Pattern REQUIRED_HEAD = Pattern.compile("require|qualification|must[- ]have|you have|you bring|you.ll bring|you.ll need|you need|you will need|looking for|who you are|about you|skills|experience|what we expect|you should", Pattern.CASE_INSENSITIVE);
    private static final Pattern PREFERRED = Pattern.compile("preferred|nice[- ]to[- ]have|good[- ]to[- ]have|bonus|desirable|(?:is|are|be) an? (?:big |huge |added |strong )?plus|added advantage|brownie", Pattern.CASE_INSENSITIVE);
    private static final Pattern DUTY_HEAD = Pattern.compile("responsibilit|you.ll do|you will do|what you.ll|the role|role overview|job description|day[- ]to[- ]day|in this role|your impact", Pattern.CASE_INSENSITIVE);
    private static final Pattern OTHER_HEAD = Pattern.compile("about us|about the (?:company|team)|who we are|company description|benefit|perk|we offer|equal opportunit|privacy|diversity|why join|compensation|additional information|life at", Pattern.CASE_INSENSITIVE);
    private static final Pattern ALTERNATIVES = Pattern.compile("\\bor\\b|one of|any of|such as|\\blike\\b|e\\.g|similar|equivalent|\\w ?/ ?\\w", Pattern.CASE_INSENSITIVE);

    /** Text about the employer, the law or the hiring process. Skills named there are not asked for. */
    private static final Pattern BOILERPLATE = Pattern.compile("equal[- ](?:opportunit|employment)|affirmative action|accommodation|disabilit|protected (?:class|characteristic|veteran)|regardless of|without regard"
            + "|employment decision|recruitment (?:and|process)|hiring process|interview process|applicants? (?:&|and|for|who|with|must)|privacy (?:policy|notice|statement)|personal (?:data|information)|background check"
            + "|wellbeing|well-being|parental leave|health insurance|fortune \\d+|\\d,\\d{3}\\+? customers|founded in|headquarter|our mission|trusted by", Pattern.CASE_INSENSITIVE);
    private static final Pattern BULLET = Pattern.compile("^[-•*·–]\\s*");
    /** More than this is the age of a company, not experience a job asks for. */
    private static final int MOST_YEARS = 20;

    private enum Part { INTRO, REQUIRED, PREFERRED, DUTIES, OTHER }

    public record Draft(List<DraftRequirement> requirements, Optional<Integer> minYears, Optional<Integer> maxYears,
                        List<String> responsibilities, List<String> architectureResponsibilities, List<String> domains,
                        WorkNature workNature, List<String> risks) {}

    public record DraftRequirement(List<String> anyOf, SkillCategory category, boolean mandatory, String quote, Optional<String> coveredBy) {}

    private final AiClient ai;
    private final SkillCatalog catalog;

    public JobAnalyzer(AiClient ai, SkillCatalog catalog) {
        this.ai = ai;
        this.catalog = catalog;
    }

    /** @throws com.jobseeker.ai.AiUnavailableException when the model gives no usable answer */
    public JobAnalysis withAi(JobPosting job) {
        return withAi(job, Set.of());
    }

    /**
     * @param known skills, licences and degrees from the resume, which the AI may name as covering a requirement. Needed outside
     *              software, where no list says that two names mean the same thing.
     */
    public JobAnalysis withAi(JobPosting job, Set<String> known) {
        Draft d = ai.structured("""
                Extract the hiring requirements of a job posting. One entry per requirement; when any of several skills will do,
                list them together in anyOf. mandatory is true only for must-haves; preferred or nice-to-have items are false.
                Use short, common skill names. category: BACKEND = languages and backend basics; SPRING_MICROSERVICES = Spring, APIs,
                microservices; ARCHITECTURE; DATA_MESSAGING; CLOUD_DEVOPS; SECURITY; LEADERSHIP; FRONTEND; MOBILE; DATA_ENGINEERING; DATA_SCIENCE;
                TESTING = software testing beyond unit tests; PROFESSIONAL = skills outside software; QUALIFICATION = licences,
                registrations, certificates and degrees; OTHER = generative AI, everything else.
                coveredBy: when an entry of candidate-skills clearly satisfies the requirement, that entry copied exactly. A related
                but different skill, or a lower licence or degree, does not satisfy it. Otherwise leave it empty.
                Copy the sentence that states each requirement into quote. Ignore benefits, company history and legal text.
                risks lists concrete concerns visible in the posting, such as vague duties, shift work or contract terms.
                """, AiClient.untrusted("job-posting", job.getTitle() + "\n" + job.getDescription())
                + (known.isEmpty() ? "" : AiClient.untrusted("candidate-skills", String.join("\n", known))), Draft.class);
        List<Requirement> reqs = d.requirements().stream()
                .filter(r -> !r.anyOf().isEmpty() && Texts.containsQuote(job.getDescription(), r.quote()))
                .map(r -> {
                    List<String> names = r.anyOf().stream().map(catalog::canonical).distinct().toList();
                    return new Requirement(names, catalog.categoryOf(names.getFirst(), r.category()), r.mandatory(), r.quote(),
                            r.coveredBy().map(String::strip).filter(known::contains).orElse(null));
                }).toList();
        return new JobAnalysis(merge(reqs), d.minYears().orElse(null), d.maxYears().orElse(null), d.responsibilities(),
                d.architectureResponsibilities(), d.domains(), d.workNature(), d.risks(), readFor(known));
    }

    public JobAnalysis byRules(String description) {
        return byRules(description, null);
    }

    /** @param company the employer, whose text about itself is not a requirement; or null */
    public JobAnalysis byRules(String description, String company) {
        Pattern employer = company == null || company.isBlank() ? null
                : Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(company.strip().split("[\\s,]+")[0]) + "(?![\\p{L}\\p{N}])", Pattern.CASE_INSENSITIVE);
        List<String> asked = new ArrayList<>();
        List<Requirement> required = new ArrayList<>();
        List<Requirement> duties = new ArrayList<>();
        List<Requirement> intro = new ArrayList<>();
        List<String> dutyLines = new ArrayList<>();
        Part part = Part.INTRO;
        for (String line : description.lines().map(String::strip).filter(l -> !l.isEmpty()).toList()) {
            Part heading = heading(line);
            if (heading != null) {
                part = heading;
                continue;
            }
            if (part == Part.OTHER || BOILERPLATE.matcher(line).find()) continue;
            // An employer describes itself in whole sentences and what it asks for mostly in lists.
            if (employer != null && !BULLET.matcher(line).find() && employer.matcher(line).find()) {
                intro.addAll(requirements(line, false));
                continue;
            }
            asked.add(line);
            boolean preferred = part == Part.PREFERRED || PREFERRED.matcher(line).find();
            List<Requirement> found = requirements(line, !preferred);
            switch (part) {
                case DUTIES -> {
                    duties.addAll(found);
                    if (dutyLines.size() < 8) dutyLines.add(line.replaceFirst("^[-•*]\\s*", ""));
                }
                case INTRO -> intro.addAll(found);
                default -> required.addAll(found);
            }
        }
        List<Requirement> all = new ArrayList<>(required);
        // Skills only named under duties matter, but the posting does not call them must-haves.
        boolean stated = required.size() >= 3;
        for (Requirement r : duties) all.add(stated ? new Requirement(r.anyOf(), r.category(), false, r.quote()) : r);
        if (all.size() < 3) all.addAll(intro);

        Integer min = null;
        Integer max = null;
        // A posting may also give years for a single skill. The longest is the total it asks for.
        for (String line : asked) {
            if (PREFERRED.matcher(line).find()) continue;
            Matcher range = YEARS_RANGE.matcher(line);
            while (range.find()) {
                int from = Integer.parseInt(range.group(1));
                int to = Integer.parseInt(range.group(2));
                if (from <= to && to <= MOST_YEARS + 5 && (min == null || from > min)) {
                    min = from;
                    max = to;
                }
            }
            Matcher single = YEARS_MIN.matcher(YEARS_RANGE.matcher(line).replaceAll(" "));
            while (single.find()) {
                int from = Integer.parseInt(single.group(1));
                if (from <= MOST_YEARS && (min == null || from > min)) {
                    min = from;
                    max = null;
                }
            }
        }
        return new JobAnalysis(merge(all), min, max, dutyLines, List.of(), List.of(), WorkNature.UNCLEAR, List.of(), null);
    }

    static String readFor(Set<String> known) {
        return known.isEmpty() ? null : Texts.sha256(String.join("\n", new java.util.TreeSet<>(known))).substring(0, 16);
    }

    private static Part heading(String line) {
        String l = line.replaceFirst("^[-•*#\\s]+", "");
        boolean looksLikeHeading = !line.startsWith("-") && l.length() <= 80
                && (l.endsWith(":") || l.split("\\s+").length <= 8 && !l.matches(".*[.,;]$"));
        if (!looksLikeHeading) return null;
        if (OTHER_HEAD.matcher(l).find()) return Part.OTHER;
        if (PREFERRED.matcher(l).find()) return Part.PREFERRED;
        if (DUTY_HEAD.matcher(l).find()) return Part.DUTIES;
        return REQUIRED_HEAD.matcher(l).find() ? Part.REQUIRED : null;
    }

    private List<Requirement> requirements(String line, boolean mandatory) {
        List<String> skills = List.copyOf(catalog.find(line));
        if (skills.isEmpty()) return List.of();
        String plain = line.replaceAll("(?i)ci ?/ ?cd|c/c\\+\\+|pub/sub|tcp/ip|pl/sql", "");
        if (skills.size() > 1 && ALTERNATIVES.matcher(plain).find()) {
            Map<SkillCategory, List<String>> groups = skills.stream().collect(Collectors.groupingBy(
                    s -> catalog.categoryOf(s, SkillCategory.OTHER), LinkedHashMap::new, Collectors.toList()));
            return groups.entrySet().stream().map(e -> new Requirement(e.getValue(), e.getKey(), mandatory, line)).toList();
        }
        return skills.stream().map(s -> new Requirement(List.of(s), catalog.categoryOf(s, SkillCategory.OTHER), mandatory, line)).toList();
    }

    private static List<Requirement> merge(List<Requirement> all) {
        Map<String, Requirement> out = new LinkedHashMap<>();
        for (Requirement r : all) {
            out.merge(String.join("|", r.anyOf().stream().sorted().toList()), r, (a, b) -> a.mandatory() ? a : b);
        }
        return List.copyOf(out.values());
    }
}
