package com.jobseeker.application;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobseeker.TestSupport;
import com.jobseeker.application.ApplicationPackage.TailoredResume;
import com.jobseeker.application.PackageBuilder.Draft;
import com.jobseeker.application.PackageBuilder.DraftBullet;
import com.jobseeker.application.PackageBuilder.DraftRole;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PackageBuilderTest {
    private final ClaimGuard guard = new ClaimGuard(TestSupport.catalog());
    private final PackageBuilder builder = new PackageBuilder(TestSupport.NO_AI, guard, TestSupport.preferences());

    @Test
    void removesEverythingTheResumeDoesNotSupport() {
        String kafka = "Designed microservices with Kafka for event-driven provisioning, serving 2 million users.";
        List<String> removed = new ArrayList<>();
        TailoredResume r = builder.checked(new Draft("Principal Engineer", "Backend engineer with 12 years of experience.",
                List.of("Java", "Kafka", "Golang"),
                List.of(new DraftRole("Example Security Pvt Ltd", "Technical Lead", "2019 - Present", List.of(
                                new DraftBullet("Built event-driven Kafka provisioning for 2 million users", kafka),
                                new DraftBullet("Built Kafka provisioning for 20 million users", kafka),
                                new DraftBullet("Ran Kafka on Terraform", kafka),
                                new DraftBullet("Won an award", "Won the global engineering award"))),
                        new DraftRole("Google", "Architect", "2010 - 2015", List.of())), List.of()),
                TestSupport.resume(), TestSupport.profile(), removed);
        assertThat(r.headline()).isEmpty();
        assertThat(r.summary()).isEmpty();
        assertThat(r.skills()).containsExactly("Java", "Kafka");
        assertThat(r.experience()).singleElement().satisfies(x -> assertThat(x.bullets()).containsExactly("Built event-driven Kafka provisioning for 2 million users"));
        assertThat(removed).hasSize(7);
    }

    @Test
    void acceptsRewordingOfRealFacts() {
        assertThat(guard.problem("Cut login latency by 40% with Redis and JVM tuning.", TestSupport.resume(), "")).isEmpty();
        assertThat(guard.problem("Cut login latency by 60%.", TestSupport.resume(), "")).isPresent();
    }
}
