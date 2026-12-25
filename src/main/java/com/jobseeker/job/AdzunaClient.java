package com.jobseeker.job;

import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.jobseeker.job.JobSearchSettings.Credentials;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.jsoup.Jsoup;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** Searches Adzuna, which lists jobs of every profession, through its documented API. It returns only the start of each description. */
@Component
public class AdzunaClient {
    public static final String SOURCE = "ADZUNA";
    private static final int PAGE = 50;
    private static final int MAX_AGE_DAYS = 30;

    /** The message is safe to show and never contains the address, because the address contains the key. */
    public static class SearchException extends RuntimeException {
        SearchException(String message) {
            super(message);
        }
    }

    public record Ad(String company, RawJob job) {}

    /** @param total how many jobs match, of which ads is the first page */
    public record Result(long total, List<Ad> ads) {}

    private final JobSearchSettings settings;
    private final String host;
    private final long delayMillis;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private long lastCall;

    @Autowired
    public AdzunaClient(JobSearchSettings settings) {
        // The free plan allows a limited number of calls a minute.
        this(settings, "https://api.adzuna.com", 2500);
    }

    AdzunaClient(JobSearchSettings settings, String host, long delayMillis) {
        this.settings = settings;
        this.host = host;
        this.delayMillis = delayMillis;
    }

    public boolean enabled() {
        return settings.on();
    }

    /** @param city null for all of India */
    public Result search(String words, String city) {
        Credentials c = settings.credentials().orElseThrow(() -> new SearchException("No Adzuna key is set up"));
        String url = host + "/v1/api/jobs/in/search/1?app_id=" + encode(c.id()) + "&app_key=" + encode(c.key()) + "&results_per_page=" + PAGE
                + "&max_days_old=" + MAX_AGE_DAYS + "&what=" + encode(words) + (Texts.blank(city) ? "" : "&where=" + encode(city)) + "&content-type=application/json";
        JsonNode body = get(url);
        List<Ad> ads = new ArrayList<>();
        for (JsonNode j : body.path("results")) {
            String id = text(j, "id");
            String title = text(j, "title");
            String company = text(j.path("company"), "display_name");
            String link = text(j, "redirect_url");
            String description = text(j, "description");
            if (id == null || title == null || company == null || link == null || description == null) continue;
            String place = text(j.path("location"), "display_name");
            String location = place == null ? "India" : place.matches("(?i).*\\bindia\\b.*") ? place : place + ", India";
            ads.add(new Ad(company, new RawJob(id, title, location, link, description, salary(j), instant(text(j, "created")))));
        }
        return new Result(body.path("count").asLong(ads.size()), ads);
    }

    private synchronized JsonNode get(String url) {
        HttpResponse<String> response;
        try {
            long wait = lastCall + delayMillis - System.currentTimeMillis();
            if (wait > 0) Thread.sleep(wait);
            response = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(45)).header("Accept", "application/json")
                    .header("User-Agent", "job-seeker-agent/1.0").build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SearchException("The search was interrupted");
        } catch (java.io.IOException e) {
            throw new SearchException("Adzuna could not be reached");
        } finally {
            lastCall = System.currentTimeMillis();
        }
        int status = response.statusCode();
        if (status == 401 || status == 403) throw new SearchException("Adzuna rejected the application ID or key");
        if (status == 429) throw new SearchException("The limit of your Adzuna plan is used up for now");
        if (status != 200) throw new SearchException("Adzuna answered with error " + status);
        try {
            return Json.tree(response.body());
        } catch (JacksonException e) {
            throw new SearchException("Adzuna sent an answer I could not read");
        }
    }

    /** Only what the employer stated. Adzuna's own estimates are left out. */
    private static String salary(JsonNode j) {
        if (!"0".equals(j.path("salary_is_predicted").asString(""))) return null;
        double min = j.path("salary_min").asDouble(0);
        double max = j.path("salary_max").asDouble(0);
        // Smaller amounts are usually monthly, which the listing does not say.
        if (min < 200_000 || max < min) return null;
        return "₹" + Math.round(min) + " - ₹" + Math.round(max);
    }

    private static String text(JsonNode node, String field) {
        String s = node.path(field).asString("");
        return Texts.blankToNull(Jsoup.parse(s).text());
    }

    private static Instant instant(String s) {
        try {
            return s == null ? null : Instant.parse(s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
