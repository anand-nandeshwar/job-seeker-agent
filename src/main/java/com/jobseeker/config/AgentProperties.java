package com.jobseeker.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.nio.file.Path;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("agent")
public record AgentProperties(
        @NotNull Path dataDir,
        @Valid @NotNull Security security,
        @Valid @NotNull Ai ai,
        @Valid @NotNull Search search,
        @Valid @NotNull Application application,
        @Valid @NotNull Preferences preferences) {

    public record Security(@NotBlank String username, String password) {}

    public enum AiMode { AUTO, ON, OFF }

    public enum Provider {
        CLAUDE("Claude", "claude-opus-5-6"), OPENAI("OpenAI", "gpt-6.2-sol"),
        /** Free, and runs on the user's own computer. No key. */
        OLLAMA("Ollama", "qwen3.5:4b");

        public final String label;
        private final String defaultModel;

        Provider(String label, String defaultModel) {
            this.label = label;
            this.defaultModel = defaultModel;
        }
    }

    public enum Effort { LOW, MEDIUM, HIGH, XHIGH, MAX }

    public record Ai(
            @NotNull Provider provider,
            @NotNull AiMode mode,
            String model,
            @NotNull Effort effort,
            String baseUrl,
            @Positive long maxTokensPerRun,
            @Min(0) int maxJobsAnalysedPerRun,
            @Min(0) int maxCompaniesResearchedPerRun,
            @Positive int maxWebSearchesPerRequest) {

        /** Blank means the default model of the provider. */
        @Override
        public String model() {
            return model == null || model.isBlank() ? provider.defaultModel : model;
        }
    }

    public record Search(
            boolean scheduleEnabled,
            @NotBlank String cron,
            @NotBlank String zone,
            @Positive int freshDays,
            @Positive int initialReportSize,
            @Positive int dailyReportSize,
            @Positive int companyResearchTtlDays,
            @Min(0) long requestDelayMillis) {}

    public record Application(
            @Min(0) @Max(100) int autoPrepareMinMatch,
            @Min(0) int maxAutoPreparedPerRun,
            @Positive int followUpDays) {}

    public record Preferences(
            @NotNull List<String> locations,
            boolean acceptRemoteIndia,
            String lastCtcLpa,
            @Positive Double expectedCtcLpa,
            @Positive Double preferredMinLpa,
            @Positive Double preferredMaxLpa,
            String noticePeriod,
            String workAuthorization,
            /** Blank: the titles the resume suggests. */
            List<String> jobTitles) {

        public Preferences {
            // Settings saved before job titles existed do not have any.
            jobTitles = jobTitles == null ? List.of() : List.copyOf(jobTitles);
        }

        public Preferences withJobTitles(List<String> titles) {
            return new Preferences(locations, acceptRemoteIndia, lastCtcLpa, expectedCtcLpa, preferredMinLpa, preferredMaxLpa, noticePeriod, workAuthorization, titles);
        }

        /** Settings the user still has to fill in, in words. */
        public List<String> missing() {
            List<String> out = new java.util.ArrayList<>();
            if (locations.isEmpty()) out.add("cities");
            if (lastCtcLpa == null || lastCtcLpa.isBlank()) out.add("last salary");
            if (expectedCtcLpa == null) out.add("expected salary");
            if (preferredMinLpa == null) out.add("lowest salary you would accept");
            if (noticePeriod == null || noticePeriod.isBlank()) out.add("notice period");
            if (workAuthorization == null || workAuthorization.isBlank()) out.add("work authorization");
            return out;
        }
    }
}
