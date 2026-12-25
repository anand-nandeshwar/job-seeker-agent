package com.jobseeker.config;

import com.jobseeker.common.Texts;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class SecurityConfig {
    /**
     * The same for every copy, so that anyone running it on their own computer can sign in. It is public, so it only
     * protects an app that nobody else can reach: replace this sign-in before the app is hosted.
     */
    static final String DEFAULT_PASSWORD = "jobseeker";

    @Bean
    SecurityFilterChain security(HttpSecurity http) throws Exception {
        // CSRF protection, session fixation protection and frame denial are Spring Security defaults.
        return http
                .authorizeHttpRequests(a -> a
                        .requestMatchers("/app.css", "/app.js", "/favicon.svg", "/login", "/actuator/health/**").permitAll()
                        .anyRequest().authenticated())
                .formLogin(f -> f.loginPage("/login").defaultSuccessUrl("/"))
                .logout(l -> l.logoutSuccessUrl("/login?logout"))
                .headers(h -> h
                        .contentSecurityPolicy(c -> c.policyDirectives("default-src 'self'; img-src 'self' data:; object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'"))
                        .referrerPolicy(r -> r.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.NO_REFERRER)))
                .build();
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService users(AgentProperties properties, PasswordEncoder encoder) {
        String password = properties.security().password();
        return new InMemoryUserDetailsManager(User.withUsername(properties.security().username())
                .password(encoder.encode(Texts.blank(password) ? DEFAULT_PASSWORD : password))
                .roles("OWNER").build());
    }
}
