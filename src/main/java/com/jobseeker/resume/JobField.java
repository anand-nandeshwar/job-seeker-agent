package com.jobseeker.resume;

import static com.jobseeker.resume.SkillCategory.ARCHITECTURE;
import static com.jobseeker.resume.SkillCategory.CLOUD_DEVOPS;
import static com.jobseeker.resume.SkillCategory.DATA_ENGINEERING;
import static com.jobseeker.resume.SkillCategory.DATA_MESSAGING;
import static com.jobseeker.resume.SkillCategory.DATA_SCIENCE;
import static com.jobseeker.resume.SkillCategory.LEADERSHIP;
import static com.jobseeker.resume.SkillCategory.MOBILE;
import static com.jobseeker.resume.SkillCategory.OTHER;
import static com.jobseeker.resume.SkillCategory.PROFESSIONAL;
import static com.jobseeker.resume.SkillCategory.QUALIFICATION;
import static com.jobseeker.resume.SkillCategory.SECURITY;
import static com.jobseeker.resume.SkillCategory.SPRING_MICROSERVICES;
import static com.jobseeker.resume.SkillCategory.TESTING;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** The software fields the app knows: which job titles belong to each, and how much each group of skills counts in it. */
public enum JobField {
    /** Its weights are the ones on {@link SkillCategory}. */
    BACKEND("backend", "java|spring|back-?end|back end|microservices?|golang|python|node(?:\\.?js)?|\\.net|dotnet|ruby|php|distributed|identity|security|api|solutions? architect",
            Map.of(), Set.of(), Set.of()),
    FULL_STACK("full-stack", "full[ -]?stack",
            Map.of(SkillCategory.FRONTEND, 30, SkillCategory.BACKEND, 20, SPRING_MICROSERVICES, 15, ARCHITECTURE, 10, DATA_MESSAGING, 10, CLOUD_DEVOPS, 5, LEADERSHIP, 10),
            Set.of(SkillCategory.FRONTEND), Set.of("React", "Angular", "Vue.js")),
    FRONTEND("frontend", "front[ -]?end|ui (?:developer|engineer)|web (?:developer|engineer)|javascript|typescript|react(?:\\.?js)?(?! native)|angular(?:\\.?js)?|vue(?:\\.?js)?",
            Map.of(SkillCategory.FRONTEND, 50, SkillCategory.BACKEND, 10, SPRING_MICROSERVICES, 10, ARCHITECTURE, 10, CLOUD_DEVOPS, 5, TESTING, 5, LEADERSHIP, 10),
            Set.of(SkillCategory.FRONTEND), Set.of("React", "Angular", "Vue.js")),
    MOBILE_APPS("mobile", "android|ios|mobile|flutter|react native",
            Map.of(MOBILE, 50, SkillCategory.BACKEND, 15, SPRING_MICROSERVICES, 10, ARCHITECTURE, 10, CLOUD_DEVOPS, 5, LEADERSHIP, 10),
            Set.of(MOBILE), Set.of("Android", "iOS", "Flutter", "React Native")),
    DATA("data engineering", "data (?:platform |warehouse )?(?:engineer|engineering|architect|developer)|etl|big data|analytics engineer",
            Map.of(DATA_ENGINEERING, 35, DATA_MESSAGING, 20, SkillCategory.BACKEND, 15, CLOUD_DEVOPS, 15, ARCHITECTURE, 5, LEADERSHIP, 10),
            Set.of(DATA_ENGINEERING, DATA_MESSAGING), Set.of()),
    MACHINE_LEARNING("data science", "data scien(?:ce|tist)|machine learning|ml|applied scientist|nlp|computer vision|deep learning",
            Map.of(DATA_SCIENCE, 50, DATA_MESSAGING, 10, SkillCategory.BACKEND, 15, CLOUD_DEVOPS, 10, OTHER, 5, LEADERSHIP, 10),
            Set.of(DATA_SCIENCE), Set.of()),
    AI("AI engineering", "ai|llms?|genai|gen ai|generative ai|agentic",
            Map.of(OTHER, 35, DATA_SCIENCE, 10, SkillCategory.BACKEND, 15, SPRING_MICROSERVICES, 15, ARCHITECTURE, 5, CLOUD_DEVOPS, 10, LEADERSHIP, 10),
            Set.of(OTHER, DATA_SCIENCE), Set.of()),
    QA("testing", "qa|sdet|testers?|(?:software|automation|manual|performance|mobile) test(?:ing|er)?|test (?:automation|engineer|lead|analyst|architect)|automation (?:engineer|qa)|quality (?:assurance|engineer|analyst)|engineer in test",
            Map.of(TESTING, 50, SkillCategory.BACKEND, 15, SPRING_MICROSERVICES, 10, CLOUD_DEVOPS, 10, DATA_MESSAGING, 5, LEADERSHIP, 10),
            Set.of(TESTING), Set.of()),
    DEVOPS("DevOps", "devops|devsecops|sre|site reliability|cloud|platform engineer(?:ing)?|infrastructure|kubernetes|release engineer|build engineer",
            Map.of(CLOUD_DEVOPS, 55, SkillCategory.BACKEND, 10, ARCHITECTURE, 10, SECURITY, 10, DATA_MESSAGING, 5, LEADERSHIP, 10),
            Set.of(CLOUD_DEVOPS), Set.of()),
    /** Every other profession. Its job titles are the ones AI or the user names, so it recognises none itself. */
    GENERAL("professional", "(?!)",
            Map.of(PROFESSIONAL, 60, QUALIFICATION, 20, LEADERSHIP, 20),
            Set.of(), Set.of());

    private static final Pattern ENGINEERING = words(
            "engineer|engineering lead|developer|architect|sde|sdet|programmer|tech(?:nical)? lead|member of technical staff|mts|staff|principal|(?:software|java|technical|cloud|devops|integration|identity|security|application) (?:consultant|specialist)");
    /** Clearly different professions or levels for a backend developer. Everything else is left to the resume match. */
    private static final Pattern NOT_BACKEND = words(
            "intern|internship|trainee|fresher|apprentice|graduate|sales|pre-?sales|account|marketing|recruit\\w*|talent|hr|finance|legal|customer|support|success|"
                    + "mechanical|electrical|electronics|hardware|civil|embedded|firmware|manufacturing|quality|test|qa|sdet|automation test\\w*|designer|ux|ui|frontend|front-end|front end|"
                    + "android|ios|mobile|data scientist|analyst|network|field|director|vice president|vp|product manager|program manager|project manager|scrum");
    /** The same for the fields that NOT_BACKEND itself would rule out. */
    private static final Pattern NOT_SOFTWARE = words(
            "intern|internship|trainee|fresher|apprentice|graduate|sales|pre-?sales|account|marketing|recruit\\w*|talent|hr|finance|legal|customer|support|success|"
                    + "mechanical|electrical|electronics|hardware|civil|embedded|firmware|manufacturing|plc|scada|industry|industrial|network|field|director|vice president|vp|manager|scrum");
    /** Work inside one vendor's product, unless the title also says Java. */
    private static final Pattern VENDOR_PLATFORM = words(
            "servicenow|sap|hybris|abap|salesforce|sfdc|mainframe|peoplesoft|dynamics|sharepoint|guidewire|pega|appian|mulesoft|uipath|rpa|power ?bi|tableau");
    private static final Pattern OPERATIONS = words("devops|devsecops|sre|site reliability");
    private static final Pattern JAVA = words("java|spring");
    /** Titles that do not say which field they mean. */
    private static final Pattern UNSPECIFIC = words(
            "software (?:development )?(?:engineer|developer|engineering|architect)|sde|member of technical staff|mts|programmer|tech(?:nical)? lead");

    /** In words, to follow "core" or "your". */
    public final String label;
    private final Pattern titles;
    private final Map<SkillCategory, Integer> weights;
    /** Groups that hold the field's defining skills. */
    public final Set<SkillCategory> core;
    /** Skills that, named in a title, define the job as much as a programming language does. */
    public final Set<String> titleSkills;

    JobField(String label, String titles, Map<SkillCategory, Integer> weights, Set<SkillCategory> core, Set<String> titleSkills) {
        this.label = label;
        this.titles = Pattern.compile("(?<![\\w.])(?:" + titles + ")(?!\\w)", Pattern.CASE_INSENSITIVE);
        this.weights = weights;
        this.core = core;
        this.titleSkills = titleSkills;
    }

    private static Pattern words(String any) {
        return Pattern.compile("\\b(?:" + any + ")\\b", Pattern.CASE_INSENSITIVE);
    }

    /** The weights of a field add up to 100. */
    public int weight(SkillCategory c) {
        return this == BACKEND ? c.weight : weights.getOrDefault(c, 0);
    }

    /** The group a requirement counts in. */
    public SkillCategory place(SkillCategory c) {
        boolean profession = c == PROFESSIONAL || c == QUALIFICATION;
        if (this == GENERAL) return profession || c == LEADERSHIP ? c : PROFESSIONAL;
        return profession ? OTHER : c;
    }

    public boolean names(String title) {
        return titles.matcher(title).find();
    }

    /** The fields a title names; empty for one like "Software Engineer". */
    public static Set<JobField> of(String title) {
        Set<JobField> out = EnumSet.noneOf(JobField.class);
        for (JobField f : values()) if (f.names(title)) out.add(f);
        return out;
    }

    public static boolean general(String title) {
        return UNSPECIFIC.matcher(title).find();
    }

    /** Whether someone in this field would want to see a job with this title. */
    public boolean accepts(String title) {
        if (VENDOR_PLATFORM.matcher(title).find() && !JAVA.matcher(title).find()) return false;
        boolean engineering = ENGINEERING.matcher(title).find() && !NOT_BACKEND.matcher(title).find();
        boolean software = !NOT_SOFTWARE.matcher(title).find();
        boolean unspecific = engineering && general(title) && of(title).isEmpty();
        return switch (this) {
            case BACKEND -> engineering;
            case FULL_STACK -> unspecific || engineering && BACKEND.names(title) || software && (names(title) || FRONTEND.names(title));
            case FRONTEND -> unspecific || software && (names(title) || FULL_STACK.names(title));
            case MOBILE_APPS -> unspecific || software && names(title);
            case AI -> engineering && names(title);
            case DATA, MACHINE_LEARNING, QA -> software && names(title);
            case GENERAL -> false;
            case DEVOPS -> software && names(title) && (ENGINEERING.matcher(title).find() || OPERATIONS.matcher(title).find());
        };
    }
}
