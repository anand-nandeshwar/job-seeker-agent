package com.jobseeker.resume;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiUnavailableException;
import com.jobseeker.common.Json;
import com.jobseeker.resume.RoleRecommendation.Fit;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

@Component
public class RoleRecommender {
    public record Draft(List<DraftRole> roles) {}

    public record DraftRole(String title, Fit fit, int matchPercent, String why, List<String> relevantExperience,
                            List<String> missingSkills, String preparation, String responsibilities, String growth) {}

    private final AiClient ai;
    private final SkillCatalog catalog;
    private final List<Map<String, Object>> archetypes;

    public RoleRecommender(AiClient ai, SkillCatalog catalog) throws IOException {
        this.ai = ai;
        this.catalog = catalog;
        try (InputStream in = new ClassPathResource("catalog/roles.yml").getInputStream()) {
            this.archetypes = new Yaml().load(in);
        }
    }

    public List<RoleRecommendation> recommend(CandidateProfile profile) {
        if (ai.enabled()) {
            try {
                CandidateProfile anonymous = new CandidateProfile(null, null, null, null, profile.headline(), profile.totalYears(),
                        profile.skills(), profile.employment(), profile.leadership(), profile.architecture(), profile.achievements(),
                        profile.domains(), profile.certifications(), profile.education(), List.of(), profile.software());
                Draft draft = ai.structured("""
                        Recommend 8 to 14 job titles for this candidate in the Indian job market, in the candidate's own profession. Derive them from the evidence, not
                        from a fixed list, include the different names employers use for the same job, and include useful titles the candidate may not have thought of.
                        Each title must be one that employers use in job postings, without commas. Do not recommend Staff, Principal, Architect or Manager titles because of years alone: they need demonstrated
                        architecture or leadership evidence, otherwise classify them as STRETCH_ROLE or NOT_SUITABLE.
                        matchPercent is 0 to 100 and must be consistent with the fit. Be candid about gaps.
                        """, AiClient.untrusted("candidate-profile", Json.write(anonymous)), Draft.class);
                return draft.roles().stream()
                        .map(r -> new RoleRecommendation(r.title(), r.fit(), Math.clamp(r.matchPercent(), 0, 100), r.why(),
                                r.relevantExperience(), r.missingSkills(), r.preparation(), r.responsibilities(), r.growth()))
                        .sorted(order()).toList();
            } catch (AiUnavailableException e) {
                // fall through to rules
            }
        }
        return byRules(profile);
    }

    @SuppressWarnings("unchecked")
    List<RoleRecommendation> byRules(CandidateProfile profile) {
        Map<String, Double> credit = credits(profile, catalog);
        List<RoleRecommendation> out = new ArrayList<>();
        for (Map<String, Object> a : archetypes) {
            if (a.get("maxYears") instanceof Integer max && profile.totalYears() != null && profile.totalYears() > max) continue;
            // For "A|B", the one the resume shows best.
            List<String> skills = ((List<String>) a.get("skills")).stream().map(s -> Arrays.stream(s.split("\\|"))
                    .max(Comparator.comparingDouble(o -> credit.getOrDefault(o, 0.0))).filter(o -> credit.containsKey(o)).orElse(s.replace("|", " or "))).toList();
            double score = skills.stream().mapToDouble(s -> credit.getOrDefault(s, 0.0)).average().orElse(0) * 100;
            List<String> missing = new ArrayList<>(skills.stream().filter(s -> credit.getOrDefault(s, 0.0) < 0.5).toList());
            int minYears = (int) a.get("minYears");
            if (profile.totalYears() != null && profile.totalYears() < minYears) {
                score -= 10 * (minYears - profile.totalYears());
                missing.add(minYears + "+ years of experience");
            }
            Object needs = a.get("evidence");
            boolean unproven = "LEADERSHIP".equals(needs) && profile.leadership().size() < 2
                    || "ARCHITECTURE".equals(needs) && profile.architecture().size() < 2;
            if (unproven) {
                score = Math.min(score, 59);
                missing.add("Demonstrated " + needs.toString().toLowerCase() + " work in the resume");
            }
            int percent = (int) Math.round(Math.clamp(score, 0, 100));
            Fit fit = percent >= 80 ? Fit.BEST_FIT : percent >= 65 ? Fit.ADJACENT_FIT : percent >= 50 ? Fit.GROWTH_OPPORTUNITY
                    : percent >= 30 ? Fit.STRETCH_ROLE : Fit.NOT_SUITABLE;
            if (fit == Fit.NOT_SUITABLE) continue;
            boolean senior = a.get("seniorAt") instanceof Integer from && profile.totalYears() != null && profile.totalYears() >= from;
            List<String> has = skills.stream().filter(s -> credit.getOrDefault(s, 0.0) >= 0.5).toList();
            out.add(new RoleRecommendation((senior ? "Senior " : "") + a.get("title"), fit, percent,
                    has.isEmpty() ? "Few of this role's core skills are in the resume." : "The resume shows " + String.join(", ", has) + ".",
                    has, missing, missing.isEmpty() ? "None needed" : "Build evidence for: " + String.join(", ", missing),
                    (String) a.get("duties"), (String) a.get("growth")));
        }
        return out.stream().sorted(order()).toList();
    }

    private static Comparator<RoleRecommendation> order() {
        return Comparator.comparing(RoleRecommendation::fit).thenComparing(Comparator.comparingInt(RoleRecommendation::matchPercent).reversed());
    }

    /** How far the candidate satisfies each skill, including implied ones. */
    public static Map<String, Double> credits(CandidateProfile profile, SkillCatalog catalog) {
        Map<String, Double> credit = new HashMap<>();
        profile.skills().forEach(s -> catalog.withImplied(List.of(s.skill()))
                .forEach(n -> credit.merge(n, s.level().credit, Math::max)));
        return credit;
    }
}
