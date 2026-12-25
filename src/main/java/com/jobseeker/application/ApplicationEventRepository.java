package com.jobseeker.application;

import java.util.List;
import java.util.UUID;
import org.springframework.data.repository.Repository;

/** Offers no update or delete. */
public interface ApplicationEventRepository extends Repository<ApplicationEvent, UUID> {
    ApplicationEvent save(ApplicationEvent event);

    List<ApplicationEvent> findByApplicationIdOrderByOccurredAtDesc(UUID applicationId);
}
