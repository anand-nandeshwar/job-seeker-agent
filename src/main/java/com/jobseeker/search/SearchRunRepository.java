package com.jobseeker.search;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface SearchRunRepository extends JpaRepository<SearchRun, UUID> {
    Optional<SearchRun> findFirstByOrderByStartedAtDesc();

    List<SearchRun> findTop30ByOrderByStartedAtDesc();

    List<SearchRun> findByStatus(SearchRun.Status status);

    boolean existsByStatus(SearchRun.Status status);
}
