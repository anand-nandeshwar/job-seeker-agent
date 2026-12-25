package com.jobseeker.job;

import java.time.Instant;

public record RawJob(String externalId, String title, String location, String url, String description, String salaryText, Instant postedAt) {}
