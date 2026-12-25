package com.jobseeker;

import com.jobseeker.ai.AiClient;
import com.jobseeker.ai.AiUnavailableException;
import com.jobseeker.config.AgentProperties;
import com.jobseeker.config.UserPreferences;
import com.jobseeker.resume.ResumeProfiler;
import com.jobseeker.resume.SkillCatalog;
import com.jobseeker.resume.CandidateProfile;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;

public final class TestSupport {
    private TestSupport() {}

    public static final AiClient NO_AI = new AiClient() {
        public String name() { return "None"; }
        public boolean enabled() { return false; }
        public <T> T structured(String system, String user, Class<T> type) { throw new AiUnavailableException("off"); }
        public Research research(String system, String user) { throw new AiUnavailableException("off"); }
        public void startMeter() {}
        public Usage usage() { return new Usage(0, 0, 0, 0); }
    };

    public static SkillCatalog catalog() {
        try {
            return new SkillCatalog();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static String resume() {
        try (var in = TestSupport.class.getResourceAsStream("/sample-resume.txt")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static CandidateProfile profile() {
        return new ResumeProfiler(NO_AI, catalog()).profile(resume());
    }

    public static AgentProperties properties(AgentProperties.AiMode mode, String aiUrl, long tokenLimit) {
        return properties(AgentProperties.Provider.CLAUDE, mode, aiUrl, tokenLimit);
    }

    public static AgentProperties properties(AgentProperties.Provider provider, AgentProperties.AiMode mode, String aiUrl, long tokenLimit) {
        return new AgentProperties(Path.of("target/test-data"), new AgentProperties.Security("agent", "x"),
                new AgentProperties.Ai(provider, mode, "", AgentProperties.Effort.MEDIUM, aiUrl, tokenLimit, 5, 5, 3),
                new AgentProperties.Search(false, "0 0 8 * * *", "Asia/Kolkata", 15, 30, 20, 30, 0),
                new AgentProperties.Application(80, 5, 7),
                new AgentProperties.Preferences(List.of("Pune", "Bangalore", "Hyderabad"), true, "20-22", 30.0, 24.0, 36.0, "", "", List.of()));
    }

    public static UserPreferences preferences() {
        return properties()::preferences;
    }

    /** Follows the resume's own titles unless some are given. */
    public static com.jobseeker.resume.JobTargets targets(String... titles) {
        try {
            AgentProperties.Preferences p = properties().preferences().withJobTitles(List.of(titles));
            return new com.jobseeker.resume.JobTargets(null, new com.jobseeker.resume.RoleRecommender(NO_AI, catalog()), () -> p);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static AgentProperties properties() {
        return properties(AgentProperties.AiMode.OFF, "", 1000);
    }
}
