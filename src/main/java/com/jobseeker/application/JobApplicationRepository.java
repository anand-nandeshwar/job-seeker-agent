package com.jobseeker.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface JobApplicationRepository extends JpaRepository<JobApplication, UUID> {
    Optional<JobApplication> findByFingerprint(String fingerprint);

    Optional<JobApplication> findByJobId(UUID jobId);

    List<JobApplication> findAllByOrderByUpdatedAtDesc();
}
