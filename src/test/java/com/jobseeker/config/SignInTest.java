package com.jobseeker.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobseeker.TestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.PasswordEncoder;

class SignInTest {
    private final SecurityConfig config = new SecurityConfig();
    private final PasswordEncoder encoder = config.passwordEncoder();

    private boolean accepts(String configured, String typed) {
        AgentProperties p = TestSupport.properties();
        AgentProperties withPassword = new AgentProperties(p.dataDir(), new AgentProperties.Security("agent", configured), p.ai(), p.search(),
                p.application(), p.preferences());
        return encoder.matches(typed, config.users(withPassword, encoder).loadUserByUsername("agent").getPassword());
    }

    @Test
    void theStandardPasswordWorksUntilAnotherIsSet() {
        assertThat(accepts("", "jobseeker")).isTrue();
        assertThat(accepts("my-own-password", "my-own-password")).isTrue();
        assertThat(accepts("my-own-password", "jobseeker")).isFalse();
    }
}
