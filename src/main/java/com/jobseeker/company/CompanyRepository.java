package com.jobseeker.company;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CompanyRepository extends JpaRepository<Company, UUID> {
    Optional<Company> findByNormalizedName(String normalizedName);

    List<Company> findAllByOrderByPriorityDescNameAsc();

    List<Company> findByPriorityTrue();
}
