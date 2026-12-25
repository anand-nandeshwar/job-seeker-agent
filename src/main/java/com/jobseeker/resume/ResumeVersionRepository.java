package com.jobseeker.resume;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ResumeVersionRepository extends JpaRepository<ResumeVersion, UUID> {
    Optional<ResumeVersion> findFirstByActiveTrue();

    Optional<ResumeVersion> findBySha256(String sha256);

    List<ResumeVersion> findAllByOrderByUploadedAtDesc();
}
