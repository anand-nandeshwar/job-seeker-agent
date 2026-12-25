package com.jobseeker.resume;

import com.jobseeker.common.Texts;
import com.jobseeker.config.AgentProperties.Preferences;
import com.jobseeker.config.UserPreferences;
import com.jobseeker.resume.ResumeService.ResumeActivated;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** Decides which jobs are worth collecting: the job titles from the user's settings or, without any, the ones the resume suggests. */
@Component
public class JobTargets {
    /** Suggested titles this close to the best one count as the user's own line of work. */
    private static final int MARGIN = 15;
    /** Below this even the best suggestion says nothing about the resume. */
    private static final int WEAKEST = 30;
    /** Outside software every title is a separate search, so the list stays short. */
    private static final int MOST_GENERAL_TITLES = 8;
    private static final Set<String> LEVELS = Set.of("senior", "sr", "junior", "jr", "lead", "staff", "principal", "associate", "i", "ii", "iii", "iv", "and", "or", "of", "the", "in");
    private static final Set<String> ROLES = Set.of("engineer", "engineers", "engineering", "developer", "developers", "programmer", "sde");
    private static final String ROLE = "engineer";

    /**
     * @param main   the field whose weights the scores use
     * @param custom words of the user's titles outside the known fields; a job must have all words of one of them
     */
    public record Targets(List<String> titles, Set<JobField> fields, JobField main, List<Set<String>> custom) {
        public boolean wants(String title) {
            return !Texts.blank(title) && (named(title) || fields.stream().anyMatch(f -> f.accepts(title)));
        }

        /** Whether the user asked for this title in words, outside the known fields. */
        public boolean named(String title) {
            if (custom.isEmpty()) return false;
            Set<String> words = words(title);
            return custom.stream().anyMatch(words::containsAll);
        }

        public boolean empty() {
            return fields.isEmpty() && custom.isEmpty();
        }
    }

    private record Cached(Preferences preferences, Targets targets) {}

    private final ResumeService resumes;
    private final RoleRecommender recommender;
    private final UserPreferences user;
    private volatile Cached cached;

    public JobTargets(ResumeService resumes, RoleRecommender recommender, UserPreferences user) {
        this.resumes = resumes;
        this.recommender = recommender;
        this.user = user;
    }

    @EventListener
    @Order(Ordered.HIGHEST_PRECEDENCE)
    void onNewResume(ResumeActivated event) {
        cached = null;
    }

    /** What to collect now. Before a resume is uploaded, that is any software job. */
    public Targets current() {
        Preferences now = user.current();
        Cached c = cached;
        if (c == null || c.preferences() != now) {
            ResumeVersion resume = resumes == null ? null : resumes.active().orElse(null);
            Targets t = resume != null ? of(resume.profile(), resume.roles())
                    : now.jobTitles().isEmpty() ? new Targets(List.of(), EnumSet.allOf(JobField.class), JobField.BACKEND, List.of())
                    : of(now.jobTitles(), true, null);
            c = new Cached(now, t);
            cached = c;
        }
        return c.targets();
    }

    /** For scoring one profile. */
    public Targets of(CandidateProfile profile) {
        return resumes != null ? current() : of(profile, recommender.byRules(profile));
    }

    Targets of(CandidateProfile profile, List<RoleRecommendation> suggestions) {
        List<String> chosen = user.current().jobTitles();
        if (Boolean.FALSE.equals(profile.software())) {
            // "Quality Engineer" on a mechanical engineer's resume is not a software tester, so the titles count as words only.
            List<String> titles = chosen.isEmpty() ? suggested(suggestions).stream().limit(MOST_GENERAL_TITLES).toList() : chosen;
            return new Targets(titles, EnumSet.noneOf(JobField.class), JobField.GENERAL, titles.stream().map(JobTargets::words).filter(w -> !w.isEmpty()).toList());
        }
        JobField own = ownField(recommender.byRules(profile));
        return chosen.isEmpty() ? of(suggested(suggestions), false, own) : of(chosen, true, own);
    }

    private static Targets of(List<String> titles, boolean chosen, JobField own) {
        Set<JobField> fields = EnumSet.noneOf(JobField.class);
        List<JobField> inOrder = new ArrayList<>();
        List<Set<String>> custom = new ArrayList<>();
        for (String title : titles) {
            Set<JobField> named = JobField.of(title);
            Set<String> words = words(title);
            if (!named.isEmpty()) {
                fields.addAll(named);
                inOrder.addAll(named);
            } else if (JobField.general(title) || words.equals(Set.of(ROLE))) {
                fields.add(own == null ? JobField.BACKEND : own);
            } else if (chosen && !words.isEmpty()) {
                custom.add(words);
            }
        }
        JobField main = own != null && (inOrder.isEmpty() || fields.contains(own)) ? own
                : !inOrder.isEmpty() ? inOrder.getFirst() : fields.isEmpty() && !custom.isEmpty() ? JobField.GENERAL : JobField.BACKEND;
        return new Targets(titles, fields, main, custom);
    }

    /** The titles the resume supports best. */
    public static List<String> suggested(List<RoleRecommendation> roles) {
        int best = roles.stream().mapToInt(RoleRecommendation::matchPercent).max().orElse(0);
        if (best < WEAKEST) return List.of();
        return roles.stream().filter(r -> r.matchPercent() >= best - MARGIN)
                // The settings page separates titles by commas and lines.
                .map(r -> r.title().replaceAll("\\s*[,;\\n]\\s*", " ").strip()).distinct().toList();
    }

    /** The field of the best suggestion. Backend work wins when it is about as good, because most other fields overlap with it. */
    private static JobField ownField(List<RoleRecommendation> roles) {
        int best = roles.stream().mapToInt(RoleRecommendation::matchPercent).max().orElse(0);
        if (best < WEAKEST) return null;
        List<Set<JobField>> close = roles.stream().filter(r -> r.matchPercent() >= best - MARGIN).map(r -> JobField.of(r.title())).filter(f -> !f.isEmpty()).toList();
        if (close.stream().anyMatch(f -> f.contains(JobField.BACKEND))) return JobField.BACKEND;
        return close.isEmpty() ? null : close.getFirst().iterator().next();
    }

    /** What to type into a job search: the title without its level, which postings word differently. */
    public static String searchWords(String title) {
        String plain = Arrays.stream(title.strip().split("[\\s,/()]+")).filter(w -> !LEVELS.contains(w.toLowerCase(java.util.Locale.ROOT))).collect(Collectors.joining(" "));
        return plain.isBlank() ? title.strip() : plain;
    }

    private static Set<String> words(String title) {
        String plain = Texts.normalize(title.replaceAll("(?i)front[ -]end", "frontend").replaceAll("(?i)back[ -]end", "backend").replaceAll("(?i)full[ -]stack", "fullstack"));
        return Arrays.stream(plain.split("[^\\p{L}\\p{N}+#]+")).filter(w -> !w.isEmpty() && !LEVELS.contains(w))
                .map(w -> ROLES.contains(w) ? ROLE : w).collect(Collectors.toCollection(LinkedHashSet::new));
    }
}
