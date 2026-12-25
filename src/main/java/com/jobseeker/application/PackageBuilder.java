package com.jobseeker.application;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiUnavailableException;
import com.jobseeker.application.ApplicationPackage.Answer;
import com.jobseeker.application.ApplicationPackage.Role;
import com.jobseeker.application.ApplicationPackage.TailoredResume;
import com.jobseeker.common.Texts;
import com.jobseeker.config.AgentProperties.Preferences;
import com.jobseeker.config.UserPreferences;
import com.jobseeker.job.JobPosting;
import com.jobseeker.match.ScoreCard;
import com.jobseeker.resume.CandidateProfile;
import com.jobseeker.resume.ResumeVersion;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** Drafts the tailored resume, cover letter and form answers, and drops anything the resume does not support. */
@Component
public class PackageBuilder {
    public record Draft(String headline, String summary, List<String> skills, List<DraftRole> experience, List<String> coverLetterParagraphs) {}

    public record DraftRole(String employer, String title, String period, List<DraftBullet> bullets) {}

    public record DraftBullet(String text, String resumeQuote) {}

    private final AiClient ai;
    private final ClaimGuard guard;
    private final UserPreferences user;

    public PackageBuilder(AiClient ai, ClaimGuard guard, UserPreferences user) {
        this.ai = ai;
        this.guard = guard;
        this.user = user;
    }

    public ApplicationPackage build(JobPosting job, ResumeVersion resume) {
        CandidateProfile profile = resume.profile();
        List<String> removed = new ArrayList<>();
        TailoredResume tailored = null;
        String letter = null;
        String by = "Template (AI is off)";
        if (ai.enabled()) {
            try {
                Draft draft = ai.structured("""
                        Tailor a resume and cover letter to one job, using only facts from the resume.
                        You may reorder, shorten, choose what to stress and use the posting's wording for things the resume really shows.
                        You may not add skills, tools, numbers, titles, certifications, duties or results, or raise the seniority.
                        For each bullet give the exact resume sentence it is based on in resumeQuote.
                        Copy employers, titles and periods exactly. Cover letter: 3 or 4 short, plain paragraphs, no salutation or
                        signature, no flattery, and no claim about a skill the resume lacks.
                        """, AiClient.untrusted("resume", redacted(resume.getTextContent(), profile))
                        + AiClient.untrusted("job-posting", job.getCompany().getName() + "\n" + job.getTitle() + "\n" + job.getDescription()), Draft.class);
                tailored = checked(draft, resume.getTextContent(), profile, removed);
                letter = letter(draft.coverLetterParagraphs(), job, resume.getTextContent(), profile, removed);
                by = ai.name() + ", checked against the resume";
            } catch (AiUnavailableException e) {
                removed.add("Tailoring was skipped: " + e.getMessage());
                by = "Template (" + ai.name() + " was unavailable)";
            }
        }
        if (letter == null) letter = template(job, profile);
        return new ApplicationPackage(job.getCompany().getName(), job.getTitle(), job.getUrl(), resume.getOriginalFilename(),
                tailored, letter, answers(profile), removed, by);
    }

    TailoredResume checked(Draft d, String resume, CandidateProfile profile, List<String> removed) {
        List<String> skills = d.skills().stream().filter(s -> keep("Skill", s, guard.problem(s, resume, "")
                .or(() -> Texts.containsQuote(resume, s) ? Optional.empty() : Optional.of("is not in the resume")), removed)).toList();
        List<Role> roles = new ArrayList<>();
        for (DraftRole r : d.experience()) {
            if (!Texts.containsQuote(resume, r.employer()) || !Texts.containsQuote(resume, r.title())
                    || !Texts.blank(r.period()) && !Texts.containsQuote(resume, r.period())) {
                removed.add("Role \"" + r.title() + " at " + r.employer() + "\" does not match the resume");
                continue;
            }
            List<String> bullets = r.bullets().stream().filter(b -> keep("Bullet", b.text(),
                    Texts.containsQuote(resume, b.resumeQuote()) ? guard.problem(b.text(), b.resumeQuote(), r.title())
                            : Optional.of("has no source sentence in the resume"), removed)).map(DraftBullet::text).toList();
            roles.add(new Role(r.employer(), r.title(), r.period(), bullets));
        }
        String summary = keep("Summary", d.summary(), guard.problem(d.summary(), resume, ""), removed) ? d.summary() : "";
        String headline = keep("Headline", d.headline(), guard.problem(d.headline(), resume, ""), removed) ? d.headline() : "";
        if (roles.isEmpty()) {
            removed.add("The tailored resume was dropped because no role could be verified; use the original");
            return null;
        }
        return new TailoredResume(headline, summary, skills, roles, profile.certifications(), profile.education());
    }

    private String letter(List<String> paragraphs, JobPosting job, String resume, CandidateProfile profile, List<String> removed) {
        // Company and title may be repeated; the posting's skills may not, or missing ones could slip in.
        String allowed = job.getCompany().getName() + "\n" + job.getTitle();
        List<String> kept = paragraphs.stream().filter(p -> keep("Cover letter paragraph", p, guard.problem(p, resume, allowed), removed)).toList();
        return kept.size() < 2 ? null : wrap(kept, job, profile);
    }

    private static boolean keep(String what, String text, Optional<String> problem, List<String> removed) {
        problem.ifPresent(p -> removed.add(what + " removed, it " + p + ": \"" + text + "\""));
        return problem.isEmpty();
    }

    private static String template(JobPosting job, CandidateProfile profile) {
        List<String> body = new ArrayList<>();
        body.add("I am applying for the " + job.getTitle() + " position at " + job.getCompany().getName() + ".");
        ScoreCard card = job.scoreCard();
        List<String> skills = card == null ? List.of() : card.match().matching().stream().limit(8).toList();
        if (!skills.isEmpty()) body.add("The parts of my background most relevant to this role are " + String.join(", ", skills) + ".");
        body.add("My resume has the details. I would welcome a conversation about the role.");
        return wrap(body, job, profile);
    }

    private static String wrap(List<String> paragraphs, JobPosting job, CandidateProfile profile) {
        return "Dear " + job.getCompany().getName() + " hiring team,\n\n" + String.join("\n\n", paragraphs)
                + "\n\nRegards" + (profile.name() == null ? "" : ",\n" + profile.name());
    }

    private List<Answer> answers(CandidateProfile p) {
        List<Answer> out = new ArrayList<>();
        out.add(new Answer("Full name", p.name()));
        out.add(new Answer("Email", p.email()));
        out.add(new Answer("Phone", p.phone()));
        out.add(new Answer("Total experience (years)", p.totalYears() == null ? null : p.totalYears().toString().replaceAll("\\.0$", "")));
        out.addAll(settingsAnswers());
        out.add(new Answer("Legal declarations and consents", null));
        return out;
    }

    /** The answers that come from the user's settings. */
    List<Answer> settingsAnswers() {
        Preferences preferences = user.current();
        List<Answer> out = new ArrayList<>();
        out.add(new Answer("Last CTC (LPA)", Texts.blankToNull(preferences.lastCtcLpa())));
        out.add(new Answer("Expected CTC (LPA)", preferences.expectedCtcLpa() == null ? null : preferences.expectedCtcLpa().toString().replaceAll("\\.0$", "")));
        out.add(new Answer("Notice period", Texts.blankToNull(preferences.noticePeriod())));
        out.add(new Answer("Work authorization", Texts.blankToNull(preferences.workAuthorization())));
        return out;
    }

    private static String redacted(String text, CandidateProfile p) {
        String t = text;
        if (p.email() != null) t = t.replace(p.email(), "[email removed]");
        if (p.phone() != null) t = t.replace(p.phone(), "[phone removed]");
        return t;
    }
}
