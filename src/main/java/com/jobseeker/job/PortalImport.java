package com.jobseeker.job;

import com.jobseeker.common.UserFacingException;
import com.jobseeker.company.Company;
import com.jobseeker.company.CompanyService;
import com.jobseeker.job.PortalFileReader.Contents;
import com.jobseeker.job.PortalFileReader.Listing;
import java.util.List;
import org.springframework.stereotype.Service;

/** Adds the jobs in a saved alert email or job list to the jobs on file. */
@Service
public class PortalImport {
    private final PortalFileReader reader;
    private final JobIntake intake;
    private final CompanyService companies;

    public PortalImport(PortalFileReader reader, JobIntake intake, CompanyService companies) {
        this.reader = reader;
        this.intake = intake;
        this.companies = companies;
    }

    public record Result(List<JobPosting> added, int known, int unsuitable, int unreadable) {
        public Result plus(Result o) {
            return new Result(java.util.stream.Stream.concat(added.stream(), o.added.stream()).toList(),
                    known + o.known, unsuitable + o.unsuitable, unreadable + o.unreadable);
        }

        public int seen() {
            return added.size() + known + unsuitable + unreadable;
        }
    }

    public static Result nothing() {
        return new Result(List.of(), 0, 0, 0);
    }

    public Result load(String extension, byte[] content) {
        Contents contents = reader.read(extension, content);
        List<JobPosting> added = new java.util.ArrayList<>();
        int known = 0;
        int unsuitable = 0;
        int unreadable = contents.unreadable();
        for (Listing l : contents.jobs()) {
            if (!intake.wanted(l.title(), l.location())) {
                unsuitable++;
                continue;
            }
            Company employer;
            try {
                employer = companies.findOrCreate(l.company(), Company.Origin.PORTAL);
            } catch (UserFacingException e) {
                unreadable++;
                continue;
            }
            JobPosting job = intake.addFromPortal(employer, l).orElse(null);
            if (job == null || job.getDuplicateOf() != null) known++;
            else added.add(job);
        }
        return new Result(added, known, unsuitable, unreadable);
    }
}
