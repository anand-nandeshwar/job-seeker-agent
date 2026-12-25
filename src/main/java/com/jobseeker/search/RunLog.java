package com.jobseeker.search;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** What one run did, looked at and could not reach. The report is written from this. */
public class RunLog {
    public enum PhaseStatus { RUNNING, DONE, SKIPPED, PARTIAL }

    public record Phase(int number, String name, PhaseStatus status, String detail) {}

    public enum Reach { SEARCHED, FAILED, NOT_SEARCHED }

    public record Coverage(String source, String kind, Reach reach, String detail, String link) {}

    public record Lead(String company, String title, String location, String url) {}

    public record Stats(int found, int added, int closed, int newCompanies, int prepared, int analysedByAi, int researched,
                        long tokens, long webSearches, List<Lead> leads, List<String> limits,
                        Set<UUID> newJobs, Set<UUID> changedJobs, Set<UUID> newCompanyIds) {}

    final List<Phase> phases = new ArrayList<>();
    final List<Coverage> coverage = new ArrayList<>();
    final List<Lead> leads = new ArrayList<>();
    final List<String> limits = new ArrayList<>();
    final Set<UUID> newJobs = new LinkedHashSet<>();
    final Set<UUID> changedJobs = new LinkedHashSet<>();
    final Set<UUID> newCompanies = new LinkedHashSet<>();
    int found;
    int closed;
    int prepared;
    int analysed;
    int researched;

    Stats stats(long tokens, long webSearches) {
        return new Stats(found, newJobs.size(), closed, newCompanies.size(), prepared, analysed, researched, tokens, webSearches,
                List.copyOf(leads), limits.stream().distinct().toList(), newJobs, changedJobs, newCompanies);
    }
}
