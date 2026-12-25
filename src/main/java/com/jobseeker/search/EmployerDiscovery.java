package com.jobseeker.search;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiClient.Research;
import com.jobseeker.ai.AiClient.Source;
import com.jobseeker.company.BusinessModel;
import com.jobseeker.resume.CandidateProfile;
import com.jobseeker.resume.RoleRecommendation;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/** Uses web search to find employers beyond the ones already known. */
@Component
public class EmployerDiscovery {
    public record Found(List<Employer> employers, List<Opening> openings) {}

    public record Employer(String name, BusinessModel businessModel, String reason, String sourceUrl, String careersUrl, String jobBoardUrl) {}

    public record Opening(String company, String title, String location, String url) {}

    private final AiClient ai;

    public EmployerDiscovery(AiClient ai) {
        this.ai = ai;
    }

    public Found discover(CandidateProfile profile, List<RoleRecommendation> roles, List<String> locations, Collection<String> known) {
        String skills = profile.skills().stream().filter(s -> s.level().credit >= 0.8).limit(25).map(CandidateProfile.SkillEvidence::skill)
                .collect(Collectors.joining(", "));
        String titles = roles.stream().limit(6).map(RoleRecommendation::title).collect(Collectors.joining(", "));
        Research research = ai.research("""
                You find employers with engineering teams in India that are hiring now. Cover product, SaaS, fintech, cybersecurity,
                global capability centers, services, consulting and startups. Look at company career pages, public job boards
                (Greenhouse, Lever, Ashby, SmartRecruiters) and public job listings. Prefer employers not already known.
                For each employer give its name, why it suits the candidate, the page that shows it, its careers page and, when you
                saw one, its public job board address. List specific current openings only when you saw the page, with its exact URL.
                """, "Candidate strengths: " + skills + "\nSuitable titles: " + titles + "\nLocations: " + (locations.isEmpty() ? "anywhere in India" : String.join(", ", locations))
                + " or remote in India\nAlready known, skip these: " + String.join(", ", known));
        Set<String> urls = research.sources().stream().map(Source::url).collect(Collectors.toSet());
        Found found = ai.structured("List the employers and openings named in these research notes. Copy URLs exactly. Leave a URL empty if none is given.",
                AiClient.untrusted("research-notes", research.notes()) + AiClient.untrusted("sources", String.join("\n", urls)), Found.class);
        // An employer or opening without a page the search really returned is not reported.
        return new Found(found.employers().stream().filter(e -> !e.name().isBlank() && (urls.contains(e.sourceUrl()) || urls.contains(e.careersUrl()) || urls.contains(e.jobBoardUrl()))).toList(),
                found.openings().stream().filter(o -> urls.contains(o.url())).toList());
    }
}
