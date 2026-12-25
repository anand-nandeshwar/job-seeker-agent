package com.jobseeker.job;

import com.jobseeker.common.Texts;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.company.Company;
import com.jobseeker.company.CompanyNames;
import com.jobseeker.job.JobPosting.Status;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Stores postings, spots duplicates and closes the ones an employer has taken down. */
@Service
public class JobIntake {
    private static final Pattern ENGINEERING = Pattern.compile(
            "\\b(engineer|engineering lead|developer|architect|sde|sdet|programmer|tech(?:nical)? lead|member of technical staff|mts|staff|principal|consultant|specialist)\\b", Pattern.CASE_INSENSITIVE);
    /** Clearly different professions or levels. Everything else is left to the resume match. */
    private static final Pattern OUT_OF_SCOPE = Pattern.compile(
            "\\b(intern|internship|trainee|fresher|apprentice|graduate|sales|pre-?sales|account|marketing|recruit\\w*|talent|hr|finance|legal|customer|support|success|"
                    + "mechanical|electrical|electronics|hardware|civil|embedded|firmware|manufacturing|quality|test|qa|sdet|automation test\\w*|designer|ux|ui|frontend|front-end|front end|"
                    + "android|ios|mobile|data scientist|analyst|network|field|director|vice president|vp|product manager|program manager|project manager|scrum)\\b", Pattern.CASE_INSENSITIVE);
    /** Work inside one vendor's product, unless the title also says Java. */
    private static final Pattern VENDOR_PLATFORM = Pattern.compile(
            "\\b(servicenow|sap|hybris|abap|salesforce|sfdc|mainframe|peoplesoft|dynamics|sharepoint|guidewire|pega|appian|mulesoft|uipath|rpa|power ?bi|tableau)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern JAVA = Pattern.compile("\\b(java|spring)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern CITY = Pattern.compile("\\b(pune|bangalore|hyderabad|mumbai|chennai|gurgaon|noida|delhi|kolkata|ahmedabad|kochi|remote)\\b");

    private final JobPostingRepository jobs;
    private final Locations locations;
    private final Clock clock;

    public JobIntake(JobPostingRepository jobs, Locations locations, Clock clock) {
        this.jobs = jobs;
        this.locations = locations;
        this.clock = clock;
    }

    public boolean wanted(String title, String location) {
        return wantedTitle(title) && locations.relevant(location);
    }

    public boolean wantedTitle(String title) {
        return title != null && ENGINEERING.matcher(title).find() && !OUT_OF_SCOPE.matcher(title).find()
                && (!VENDOR_PLATFORM.matcher(title).find() || JAVA.matcher(title).find());
    }

    public record Synced(List<JobPosting> live, Set<java.util.UUID> added, int closed) {}

    /** Brings our copy of one employer's board in line with a complete, successful read of its feed. */
    public Synced sync(Company company, List<RawJob> feed) {
        String source = company.getBoardProvider().name();
        Set<java.util.UUID> added = new java.util.LinkedHashSet<>();
        List<JobPosting> live = new java.util.ArrayList<>();
        Set<String> seen = feed.stream().map(RawJob::externalId).collect(Collectors.toSet());
        for (RawJob raw : feed) {
            if (Texts.blank(raw.description()) || Texts.safeUrl(raw.url()).isEmpty()) continue;
            Optional<JobPosting> known = jobs.findBySourceAndExternalId(source, raw.externalId());
            JobPosting job = fill(known.orElseGet(JobPosting::new), company, source, raw, Status.OPEN);
            job.setBoardSlug(company.getBoardSlug());
            job.setLastVerifiedAt(clock.instant());
            if (known.isEmpty()) added.add(job.getId());
            live.add(save(job));
        }
        int closed = 0;
        for (JobPosting old : jobs.findBySourceAndBoardSlug(source, company.getBoardSlug())) {
            if (!seen.contains(old.getExternalId()) && old.getStatus() != Status.CLOSED) {
                close(old);
                closed++;
            }
        }
        return new Synced(live, added, closed);
    }

    /** A posting the user pasted in, for portals the agent does not read itself. */
    public JobPosting addManual(Company company, String title, String location, String url, String description) {
        if (Texts.blank(title) || Texts.blank(description)) throw new UserFacingException("Please give a job title and paste the job description.");
        String link = Texts.safeUrl(url).orElseThrow(() -> new UserFacingException("Please paste the full job link, starting with https://"));
        String id = Texts.sha256(link + "|" + Texts.normalize(title)).substring(0, 32);
        RawJob raw = new RawJob(id, title.strip(), Texts.blankToNull(location), link, description.strip(), null, null);
        return save(fill(jobs.findBySourceAndExternalId("MANUAL", id).orElseGet(JobPosting::new), company, "MANUAL", raw, Status.UNVERIFIED));
    }

    /** Empty when this job was imported before; what is on file, including a description added since, stays as it is. */
    public Optional<JobPosting> addFromPortal(Company company, PortalFileReader.Listing l) {
        String source = l.portal().name();
        if (jobs.findBySourceAndExternalId(source, l.externalId()).isPresent()) return Optional.empty();
        String description = l.description() != null ? l.description() : "The alert email does not include the job description.";
        JobPosting job = fill(new JobPosting(), company, source,
                new RawJob(l.externalId(), l.title(), l.location(), l.url(), description, l.salary(), null), Status.UNVERIFIED);
        job.setDescriptionComplete(l.description() != null);
        return Optional.of(save(job));
    }

    /** Completes a job from an alert email, so that it can be scored. */
    public JobPosting describe(JobPosting job, String description) {
        if (job.isDescriptionComplete()) throw new UserFacingException("This job already has a description.");
        if (description == null || description.strip().length() < PortalFileReader.MIN_DESCRIPTION) {
            throw new UserFacingException("Please paste the whole job description, not just a part of it.");
        }
        fill(job, job.getCompany(), job.getSource(), new RawJob(job.getExternalId(), job.getTitle(), job.getLocation(), job.getUrl(),
                description.strip(), job.getSalaryText(), null), job.getStatus());
        job.setDescriptionComplete(true);
        return save(job);
    }

    public void close(JobPosting job) {
        job.setStatus(Status.CLOSED);
        jobs.save(job);
        // If this was the original of a duplicate that is still open, that one takes its place.
        jobs.findByFingerprint(job.getFingerprint()).stream()
                .filter(j -> job.getId().equals(j.getDuplicateOf()) && j.getStatus() != Status.CLOSED)
                .findFirst().ifPresent(next -> {
                    next.setDuplicateOf(null);
                    jobs.save(next);
                });
    }

    private JobPosting fill(JobPosting job, Company company, String source, RawJob raw, Status status) {
        Instant now = clock.instant();
        job.setCompany(company);
        job.setSource(source);
        job.setExternalId(raw.externalId());
        job.setTitle(raw.title().strip());
        job.setLocation(raw.location());
        job.setRemote(locations.remote(raw.location()));
        job.setUrl(raw.url().strip());
        job.setDescription(raw.description());
        job.setContentHash(Texts.sha256(raw.title() + "\n" + raw.description()));
        job.setFingerprint(fingerprint(company.getName(), raw.title(), raw.location()));
        Optional<Salary> pay = Salary.parse(raw.salaryText()).or(() -> Salary.parse(raw.description()));
        job.setSalaryText(pay.map(Salary::text).orElse(raw.salaryText()));
        job.setSalaryMinLpa(pay.map(Salary::minLpa).orElse(null));
        job.setSalaryMaxLpa(pay.map(Salary::maxLpa).orElse(null));
        if (raw.postedAt() != null) job.setPostedAt(raw.postedAt());
        if (job.getFirstSeenAt() == null) job.setFirstSeenAt(now);
        job.setStatus(status);
        return job;
    }

    private JobPosting save(JobPosting job) {
        // The same opening on another source. Separate requisitions on one board are left alone.
        Optional<JobPosting> twin = jobs.findByFingerprint(job.getFingerprint()).stream()
                .filter(o -> !o.getId().equals(job.getId()) && !o.getSource().equals(job.getSource())
                        && o.getStatus() != Status.CLOSED && o.getDuplicateOf() == null)
                .findFirst();
        // The employer's own feed always wins over an unconfirmed copy, and a full posting over a bare alert.
        boolean replaces = twin.isPresent() && (twin.get().getStatus() == Status.UNVERIFIED && job.getStatus() == Status.OPEN
                || !twin.get().isDescriptionComplete() && job.isDescriptionComplete());
        job.setDuplicateOf(replaces ? null : twin.map(JobPosting::getId).orElse(null));
        JobPosting saved = jobs.save(job);
        if (replaces) {
            twin.get().setDuplicateOf(saved.getId());
            jobs.save(twin.get());
        }
        return saved;
    }

    /** Identifies an opportunity whichever portal shows it: employer, title and city. */
    static String fingerprint(String company, String title, String location) {
        String place = Texts.normalize(location).replace("bengaluru", "bangalore").replace("gurugram", "gurgaon");
        Set<String> cities = new TreeSet<>();
        Matcher m = CITY.matcher(place);
        while (m.find()) cities.add(m.group());
        return Texts.sha256(CompanyNames.normalize(company) + "|" + Texts.normalize(title) + "|" + String.join(",", cities));
    }
}
