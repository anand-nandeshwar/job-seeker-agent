package com.jobseeker.company;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiClient.Research;
import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.jobseeker.company.CompanyAssessment.Fact;
import com.jobseeker.company.CompanyAssessment.Rating;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Researches one employer on the web, then scores only what the sources support. */
@Component
public class CompanyResearcher {
    public record Draft(
            BusinessModel businessModel, Optional<Integer> tier, String tierJustification, Confidence tierConfidence,
            List<DraftRating> ratings, List<DraftFact> facts, List<String> opinions, List<String> products,
            String parentCompany, String officialWebsite, String careersUrl, String indiaPresence, String recentLayoffs) {}

    public record DraftRating(QualityCriterion criterion, Optional<Integer> score, String rationale, List<String> sourceUrls) {}

    public record DraftFact(String statement, String sourceUrl) {}

    private final AiClient ai;
    private final Clock clock;

    public CompanyResearcher(AiClient ai, Clock clock) {
        this.ai = ai;
        this.clock = clock;
    }

    public void research(Company company) {
        Research found = ai.research("""
                You research employers for a job seeker in India. Search the web, preferring the company's own site,
                annual reports, investor pages and credible business press over review sites. Cover: business model and what share is
                products versus services, main products, parent company, India engineering presence, financial stability, layoffs or
                restructuring in the last 18 months, engineering culture, pay in India, work-life balance, career growth, technology
                ownership. Name the page URL next to every finding, label employee reviews as opinion, and say what you could not find.
                """, "Research this employer: " + AiClient.untrusted("company-name", company.getName()));
        Draft draft = ai.structured("""
                Turn research notes into a structured employer assessment.
                Tiers: 1 = elite global product/technology company; 2 = strong established product or SaaS company;
                3 = established services, consulting or engineering company; 4 = emerging startup or smaller company.
                Outside technology, judge the employer's standing in its own industry in the same way.
                Judge the evidence, not the brand. A company that merely owns an internal tool is not product-based.
                Give each criterion a score from 0 to 100 only when the notes contain evidence, and list the URLs of that evidence.
                Without evidence leave the score empty. facts holds only verified facts with their URL; employee views go in opinions.
                """, AiClient.untrusted("research-notes", found.notes()) + "Pages the search returned:\n"
                + AiClient.untrusted("sources", found.sources().stream().map(s -> s.url() + " | " + s.title()).collect(Collectors.joining("\n"))),
                Draft.class);
        apply(company, draft, found);
    }

    void apply(Company company, Draft draft, Research found) {
        Set<String> known = found.sources().stream().map(s -> key(s.url())).collect(Collectors.toSet());
        List<Rating> ratings = new ArrayList<>();
        for (QualityCriterion criterion : QualityCriterion.values()) {
            DraftRating d = draft.ratings().stream().filter(r -> r.criterion() == criterion).findFirst().orElse(null);
            List<String> urls = d == null ? List.of() : d.sourceUrls().stream().filter(u -> known.contains(key(u))).toList();
            Integer score = d == null || urls.isEmpty() ? null : d.score().map(s -> Math.clamp(s, 0, 100)).orElse(null);
            ratings.add(new Rating(criterion, score, score == null ? "Unknown: no usable source found" : d.rationale(), urls));
        }
        List<Fact> facts = draft.facts().stream().filter(f -> known.contains(key(f.sourceUrl()))).map(f -> new Fact(f.statement(), f.sourceUrl())).toList();
        CompanyAssessment assessment = new CompanyAssessment(ratings, facts, draft.opinions(), draft.products(),
                draft.indiaPresence(), draft.recentLayoffs(), found.sources().stream().map(AiClient.Source::url).toList());

        QualityScore quality = QualityScore.of(ratings);
        company.setAssessmentJson(Json.write(assessment));
        company.setQualityScore(quality.score());
        company.setQualityCoverage(quality.coverage());
        company.setBusinessModel(draft.businessModel());
        company.setModelVerified(draft.businessModel() != BusinessModel.UNKNOWN && !facts.isEmpty());
        company.setTier(facts.isEmpty() ? null : draft.tier().filter(t -> t >= 1 && t <= 4).orElse(null));
        company.setTierJustification(draft.tierJustification());
        // The model may not claim more confidence than the share of criteria that has sources.
        Confidence ceiling = quality.coverage() >= 0.8 ? Confidence.HIGH : quality.coverage() >= 0.5 ? Confidence.MEDIUM : Confidence.LOW;
        company.setTierConfidence(draft.tierConfidence().ordinal() >= ceiling.ordinal() ? draft.tierConfidence() : ceiling);
        company.setParentCompany(Texts.blankToNull(draft.parentCompany()));
        Texts.safeUrl(draft.officialWebsite()).ifPresent(company::setWebsite);
        Texts.safeUrl(draft.careersUrl()).ifPresent(company::setCareersUrl);
        company.setResearchedAt(clock.instant());
    }

    private static String key(String url) {
        return url == null ? "" : url.strip().replaceAll("[#?].*$", "").replaceAll("/+$", "").toLowerCase();
    }

    public record QualityScore(Double score, double coverage) {
        /** Weighted over the criteria that have evidence; coverage says how much of the total weight that is. */
        public static QualityScore of(List<Rating> ratings) {
            double sum = 0;
            int weight = 0;
            for (Rating r : ratings) {
                if (r.score() == null) continue;
                sum += r.score() * r.criterion().weight;
                weight += r.criterion().weight;
            }
            return new QualityScore(weight == 0 ? null : Math.round(sum / weight * 10) / 10.0, weight / 100.0);
        }

        public static String label(Double score) {
            if (score == null) return "Unknown";
            return score >= 90 ? "Exceptional" : score >= 80 ? "Very strong" : score >= 70 ? "Good" : score >= 60 ? "Average" : "Lower priority";
        }
    }
}
