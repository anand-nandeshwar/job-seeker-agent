package com.jobseeker.job;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface JobPostingRepository extends JpaRepository<JobPosting, UUID> {
    Optional<JobPosting> findBySourceAndExternalId(String source, String externalId);

    List<JobPosting> findBySourceAndBoardSlug(String source, String boardSlug);

    List<JobPosting> findBySourceAndStatusNot(String source, JobPosting.Status status);

    List<JobPosting> findByFingerprint(String fingerprint);

    @Query("select j from JobPosting j where j.status <> com.jobseeker.job.JobPosting.Status.CLOSED and j.duplicateOf is null")
    List<JobPosting> findLive();
}
