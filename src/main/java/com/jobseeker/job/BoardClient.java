package com.jobseeker.job;

import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.jobseeker.config.AgentProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiPredicate;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/** Reads the public job feeds. Sends no cookies or credentials and pauses between calls. */
@Component
public class BoardClient {
    private static final Pattern SLUG = Pattern.compile("[\\w-]{1,80}");
    private static final int PAGE = 100;
    private static final int MAX_PAGES = 10;
    private static final int DETAIL_REQUESTS = 4;

    public static class BoardException extends RuntimeException {
        final boolean missing;

        BoardException(String message, boolean missing, Throwable cause) {
            super(message, cause);
            this.missing = missing;
        }

        public boolean missing() {
            return missing;
        }
    }

    private final RestClient http;
    private final long delayMillis;
    private final Map<BoardProvider, String> hosts;

    @Autowired
    public BoardClient(AgentProperties properties) {
        this(properties.search().requestDelayMillis(), Map.of(
                BoardProvider.GREENHOUSE, "https://boards-api.greenhouse.io",
                BoardProvider.LEVER, "https://api.lever.co",
                BoardProvider.ASHBY, "https://api.ashbyhq.com",
                BoardProvider.SMARTRECRUITERS, "https://api.smartrecruiters.com"));
    }

    BoardClient(long delayMillis, Map<BoardProvider, String> hosts) {
        this.delayMillis = delayMillis;
        this.hosts = hosts;
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        factory.setReadTimeout(Duration.ofSeconds(45));
        this.http = RestClient.builder().requestFactory(factory).defaultHeader("User-Agent", "job-seeker-agent/1.0").build();
    }

    /**
     * Every opening on the board that passes the filter on title and location.
     * The filter runs before details are fetched, so large boards stay cheap.
     */
    public List<RawJob> fetch(BoardProvider provider, String slug, BiPredicate<String, String> wanted) {
        return switch (provider) {
            case GREENHOUSE -> greenhouse(slug, wanted);
            case LEVER -> lever(slug, wanted);
            case ASHBY -> ashby(slug, wanted);
            case SMARTRECRUITERS -> smartRecruiters(slug, wanted);
        };
    }

    /** Whether the opening is still published right now. */
    public boolean isOpen(BoardProvider provider, String slug, String id) {
        try {
            switch (provider) {
                case GREENHOUSE -> get(provider, "/v1/boards/%s/jobs/%s", slug, id);
                case LEVER -> get(provider, "/v0/postings/%s/%s", slug, id);
                case SMARTRECRUITERS -> get(provider, "/v1/companies/%s/postings/%s", slug, id);
                case ASHBY -> {
                    for (JsonNode j : get(provider, "/posting-api/job-board/%s", slug).path("jobs")) {
                        if (id.equals(text(j, "id"))) return true;
                    }
                    return false;
                }
            }
            return true;
        } catch (BoardException e) {
            if (e.missing) return false;
            throw e;
        }
    }

    /** The employer name the board itself reports; null when the platform does not publish one. */
    public String boardOwner(BoardProvider provider, String slug) {
        return switch (provider) {
            case GREENHOUSE -> text(get(provider, "/v1/boards/%s", slug), "name");
            case SMARTRECRUITERS -> {
                JsonNode content = get(provider, "/v1/companies/%s/postings?limit=1", slug).path("content");
                if (content.isEmpty()) throw new BoardException("No openings on this board", true, null);
                yield text(content.get(0).path("company"), "name");
            }
            case LEVER -> {
                if (get(provider, "/v0/postings/%s?mode=json&limit=1", slug).isEmpty()) throw new BoardException("No openings on this board", true, null);
                yield null;
            }
            case ASHBY -> {
                if (get(provider, "/posting-api/job-board/%s", slug).path("jobs").isEmpty()) throw new BoardException("No openings on this board", true, null);
                yield null;
            }
        };
    }

    private List<RawJob> greenhouse(String slug, BiPredicate<String, String> wanted) {
        List<RawJob> out = new ArrayList<>();
        for (JsonNode j : get(BoardProvider.GREENHOUSE, "/v1/boards/%s/jobs?content=true", slug).path("jobs")) {
            String title = text(j, "title");
            String location = text(j.path("location"), "name");
            if (!wanted.test(title, location)) continue;
            // The feed HTML-escapes the description once more than usual.
            String html = org.jsoup.parser.Parser.unescapeEntities(orEmpty(text(j, "content")), false);
            String posted = text(j, "first_published");
            out.add(new RawJob(text(j, "id"), title, location, text(j, "absolute_url"), plain(html), null,
                    instant(posted != null ? posted : text(j, "updated_at"))));
        }
        return out;
    }

    private List<RawJob> lever(String slug, BiPredicate<String, String> wanted) {
        List<RawJob> out = new ArrayList<>();
        for (JsonNode j : get(BoardProvider.LEVER, "/v0/postings/%s?mode=json", slug)) {
            List<String> places = new ArrayList<>();
            j.path("categories").path("allLocations").forEach(l -> places.add(l.asString("")));
            String location = places.isEmpty() ? text(j.path("categories"), "location") : String.join("; ", places);
            if ("remote".equalsIgnoreCase(text(j, "workplaceType"))) location = "Remote; " + orEmpty(location);
            if (!wanted.test(text(j, "text"), location)) continue;
            StringBuilder body = new StringBuilder(orEmpty(text(j, "descriptionPlain")));
            j.path("lists").forEach(l -> body.append("\n\n").append(orEmpty(text(l, "text"))).append(":\n").append(plain(orEmpty(text(l, "content")))));
            body.append("\n\n").append(orEmpty(text(j, "additionalPlain")));
            JsonNode pay = j.path("salaryRange");
            String salary = pay.isObject() ? text(pay, "currency") + " " + text(pay, "min") + " - " + text(pay, "max") : null;
            long created = j.path("createdAt").asLong(0);
            out.add(new RawJob(text(j, "id"), text(j, "text"), location, text(j, "hostedUrl"), body.toString().strip(), salary,
                    created == 0 ? null : Instant.ofEpochMilli(created)));
        }
        return out;
    }

    private List<RawJob> ashby(String slug, BiPredicate<String, String> wanted) {
        List<RawJob> out = new ArrayList<>();
        for (JsonNode j : get(BoardProvider.ASHBY, "/posting-api/job-board/%s?includeCompensation=true", slug).path("jobs")) {
            if (!j.path("isListed").asBoolean(true)) continue;
            List<String> places = new ArrayList<>();
            places.add(orEmpty(text(j, "location")));
            j.path("secondaryLocations").forEach(l -> places.add(orEmpty(text(l, "location"))));
            String country = text(j.path("address").path("postalAddress"), "addressCountry");
            if (country != null) places.add(country);
            if (j.path("isRemote").asBoolean(false)) places.add("Remote");
            String location = String.join("; ", places.stream().filter(p -> !p.isBlank()).distinct().toList());
            if (!wanted.test(text(j, "title"), location)) continue;
            out.add(new RawJob(text(j, "id"), text(j, "title"), location, text(j, "jobUrl"), orEmpty(text(j, "descriptionPlain")),
                    text(j.path("compensation"), "compensationTierSummary"), instant(text(j, "publishedAt"))));
        }
        return out;
    }

    private record Listed(JsonNode job, String location) {}

    private List<RawJob> smartRecruiters(String slug, BiPredicate<String, String> wanted) {
        List<Listed> listed = new ArrayList<>();
        int total = Integer.MAX_VALUE;
        for (int page = 0; page * PAGE < total; page++) {
            if (page == MAX_PAGES) throw new BoardException("The board has more openings than I read in one run", false, null);
            JsonNode list = get(BoardProvider.SMARTRECRUITERS, "/v1/companies/%s/postings?country=in&limit=" + PAGE + "&offset=" + page * PAGE, slug);
            for (JsonNode j : list.path("content")) {
                JsonNode place = j.path("location");
                String location = orEmpty(text(place, "city")) + ", India" + (place.path("remote").asBoolean(false) ? "; Remote India" : "")
                        + (place.path("hybrid").asBoolean(false) ? " (Hybrid)" : "");
                if (wanted.test(text(j, "name"), location)) listed.add(new Listed(j, location));
            }
            total = list.path("totalFound").asInt(0);
        }
        // This platform needs one request per description, so read a few at a time.
        try (ExecutorService pool = Executors.newFixedThreadPool(DETAIL_REQUESTS, Thread.ofVirtual().factory())) {
            List<Future<RawJob>> details = listed.stream().map(l -> pool.submit(() -> smartRecruitersDetail(slug, l))).toList();
            List<RawJob> out = new ArrayList<>();
            for (Future<RawJob> d : details) {
                try {
                    RawJob job = d.get();
                    if (job != null) out.add(job);
                } catch (ExecutionException e) {
                    pool.shutdownNow();
                    throw e.getCause() instanceof BoardException b ? b : new BoardException("The feed could not be read", false, e);
                }
            }
            return out;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BoardException("Interrupted", false, e);
        }
    }

    /** Null when the opening was taken down between reading the list and reading its description. */
    private RawJob smartRecruitersDetail(String slug, Listed listed) {
        JsonNode j = listed.job();
        JsonNode detail;
        try {
            detail = get(BoardProvider.SMARTRECRUITERS, "/v1/companies/%s/postings/%s", slug, text(j, "id"));
        } catch (BoardException e) {
            if (e.missing) return null;
            throw e;
        }
        StringBuilder body = new StringBuilder();
        for (String key : List.of("companyDescription", "jobDescription", "qualifications", "additionalInformation")) {
            JsonNode section = detail.path("jobAd").path("sections").path(key);
            if (!Texts.blank(text(section, "text"))) {
                body.append(orEmpty(text(section, "title"))).append(":\n").append(plain(text(section, "text"))).append("\n\n");
            }
        }
        return new RawJob(text(j, "id"), text(j, "name"), listed.location(), text(detail, "postingUrl"), body.toString().strip(), null,
                instant(text(j, "releasedDate")));
    }

    private JsonNode get(BoardProvider provider, String path, String... ids) {
        for (String id : ids) {
            if (id == null || !SLUG.matcher(id).matches()) throw new BoardException("Invalid board address", true, null);
        }
        try {
            Thread.sleep(delayMillis);
            String body = http.get().uri(java.net.URI.create(hosts.get(provider) + path.formatted((Object[]) ids))).retrieve().body(String.class);
            return Json.tree(orEmpty(body));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BoardException("Interrupted", false, e);
        } catch (HttpClientErrorException.NotFound e) {
            throw new BoardException("Not found", true, e);
        } catch (RestClientException | JacksonException e) {
            throw new BoardException("The feed could not be read (" + e.getClass().getSimpleName() + ")", false, e);
        }
    }

    static String plain(String html) {
        Document doc = Jsoup.parse(html);
        doc.outputSettings().prettyPrint(false);
        doc.select("br").before("\n");
        doc.select("p, li, h1, h2, h3, h4, h5, h6, div, tr").before("\n");
        doc.select("li").prepend("- ");
        return doc.wholeText().replace('\u00a0', ' ').replaceAll("[ \\t]+", " ").replaceAll(" ?\\n ?", "\n").replaceAll("\\n{3,}", "\n\n").strip();
    }

    private static Instant instant(String s) {
        try {
            return s == null ? null : OffsetDateTime.parse(s).toInstant();
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node.path(field);
        return v.isMissingNode() || v.isNull() || v.isContainer() ? null : v.asString();
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }
}
