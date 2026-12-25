package com.jobseeker.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobseeker.TestSupport;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JobFeedsTest {
    private HttpServer server;
    private final Map<String, String> pages = new HashMap<>();
    private BoardClient client;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            String body = pages.get(x.getRequestURI().toString());
            byte[] bytes = (body == null ? "{}" : body).getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(body == null ? 404 : body.equals("BOOM") ? 500 : 200, bytes.length);
            x.getResponseBody().write(bytes);
            x.close();
        });
        server.start();
        Map<BoardProvider, String> hosts = new EnumMap<>(BoardProvider.class);
        for (BoardProvider p : BoardProvider.values()) hosts.put(p, "http://127.0.0.1:" + server.getAddress().getPort());
        client = new BoardClient(0, hosts);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void readsGreenhouse() {
        pages.put("/v1/boards/acme/jobs?content=true", """
                {"jobs":[{"id":7,"title":"Senior Java Engineer","location":{"name":"Pune, India"},"absolute_url":"https://x.example/7",
                "content":"&lt;p&gt;Hello&lt;/p&gt;&lt;ul&gt;&lt;li&gt;Java &amp;amp; Kafka&lt;/li&gt;&lt;/ul&gt;","first_published":"2026-12-20T10:00:00-05:00"},
                {"id":8,"title":"Account Executive","location":{"name":"Pune, India"},"absolute_url":"https://x.example/8","content":""}]}""");
        List<RawJob> jobs = client.fetch(BoardProvider.GREENHOUSE, "acme", (t, l) -> t.contains("Java"));
        assertThat(jobs).singleElement().satisfies(j -> {
            assertThat(j.externalId()).isEqualTo("7");
            assertThat(j.description()).isEqualTo("Hello\n- Java & Kafka");
            assertThat(j.postedAt()).isEqualTo("2026-12-20T15:00:00Z");
        });
    }

    @Test
    void readsLeverAshbyAndSmartRecruiters() {
        pages.put("/v0/postings/acme?mode=json", """
                [{"id":"a-1","text":"Backend Engineer","categories":{"allLocations":["Pune","Mumbai"]},"hostedUrl":"https://jobs.lever.co/acme/a-1","createdAt":1766000000000,
                "descriptionPlain":"Intro","lists":[{"text":"Requirements","content":"<li>Java</li>"}],"salaryRange":{"currency":"INR","min":4000000,"max":5000000}}]""");
        assertThat(client.fetch(BoardProvider.LEVER, "acme", (t, l) -> true)).singleElement().satisfies(j -> {
            assertThat(j.location()).isEqualTo("Pune; Mumbai");
            assertThat(j.description()).contains("Requirements:\n- Java");
            assertThat(Salary.parse(j.salaryText())).hasValueSatisfying(s -> assertThat(s.maxLpa()).isEqualTo(50));
        });
        pages.put("/posting-api/job-board/acme?includeCompensation=true", """
                {"jobs":[{"id":"b","title":"Architect","location":"Bengaluru","isRemote":true,"isListed":true,"publishedAt":"2026-12-14T16:15:23.019+00:00",
                "address":{"postalAddress":{"addressCountry":"India"}},"jobUrl":"https://jobs.ashbyhq.com/acme/b","descriptionPlain":"Do things"},{"id":"c","title":"Hidden","isListed":false}]}""");
        assertThat(client.fetch(BoardProvider.ASHBY, "acme", (t, l) -> true)).singleElement().satisfies(j -> assertThat(j.location()).isEqualTo("Bengaluru; India; Remote"));
        pages.put("/v1/companies/acme/postings?country=in&limit=100&offset=0", "{\"totalFound\":1,\"content\":[{\"id\":\"9\",\"name\":\"Java Lead\",\"releasedDate\":\"2026-12-23T18:55:24.865Z\",\"location\":{\"city\":\"Pune\",\"hybrid\":true}}]}");
        pages.put("/v1/companies/acme/postings/9", "{\"postingUrl\":\"https://jobs.smartrecruiters.com/acme/9\",\"jobAd\":{\"sections\":{\"qualifications\":{\"title\":\"Qualifications\",\"text\":\"<p>Java</p>\"}}}}");
        assertThat(client.fetch(BoardProvider.SMARTRECRUITERS, "acme", (t, l) -> true)).singleElement().satisfies(j -> {
            assertThat(j.location()).isEqualTo("Pune, India (Hybrid)");
            assertThat(j.description()).isEqualTo("Qualifications:\nJava");
        });
    }

    @Test
    void tellsClosedFromUnreachable() {
        assertThat(client.isOpen(BoardProvider.GREENHOUSE, "acme", "1")).isFalse();
        pages.put("/v1/boards/acme/jobs/2", "BOOM");
        assertThatThrownBy(() -> client.isOpen(BoardProvider.GREENHOUSE, "acme", "2")).isInstanceOf(BoardClient.BoardException.class);
        assertThatThrownBy(() -> client.fetch(BoardProvider.LEVER, "../../evil", (t, l) -> true)).isInstanceOf(BoardClient.BoardException.class);
    }

    @Test
    void parsesSalaries() {
        assertThat(Salary.parse("CTC: 18-24 LPA")).hasValueSatisfying(s -> assertThat(s.minLpa()).isEqualTo(18));
        assertThat(Salary.parse("INR 40,00,000 - 55,00,000 per year")).hasValueSatisfying(s -> assertThat(s.maxLpa()).isEqualTo(55));
        assertThat(Salary.parse("$120,000 - $150,000")).isEmpty();
        assertThat(Salary.parse("5 - 8 years, 10-20 lakh users")).satisfies(s -> assertThat(s.map(Salary::minLpa)).isNotEqualTo(java.util.Optional.of(5.0)));
    }

    @Test
    void recognisesLocationsAndTheSameJobOnTwoPortals() {
        Locations l = new Locations(TestSupport.preferences());
        assertThat(l.fit("Bengaluru, Karnataka, India")).isEqualTo(100);
        assertThat(l.fit("Remote - India")).isEqualTo(100);
        assertThat(l.fit("Remote")).isNull();
        assertThat(l.fit("Mumbai")).isEqualTo(40);
        assertThat(l.relevant("Remote - US")).isFalse();
        assertThat(JobIntake.fingerprint("Acme India Pvt. Ltd.", "Senior Java Engineer", "Bengaluru, India"))
                .isEqualTo(JobIntake.fingerprint("ACME", "Senior  Java Engineer", "Bangalore"))
                .isNotEqualTo(JobIntake.fingerprint("ACME", "Senior Java Engineer", "Pune"));
        assertThat(BoardProvider.fromUrl("https://boards.greenhouse.io/acme/jobs/1")).hasValueSatisfying(b -> assertThat(b.slug()).isEqualTo("acme"));
        assertThat(BoardProvider.fromUrl("https://evil.example/?u=https://jobs.lever.co/acme")).isEmpty();
    }
}
