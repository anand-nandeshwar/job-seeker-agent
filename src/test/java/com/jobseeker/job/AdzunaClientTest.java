package com.jobseeker.job;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.jobseeker.job.AdzunaClient.Result;
import com.jobseeker.job.AdzunaClient.SearchException;
import com.jobseeker.job.JobSearchSettings.Credentials;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AdzunaClientTest {
    private static final String KEY = "0123456789abcdef0123456789abcdef";
    private HttpServer server;
    private int status = 200;
    private String body;
    private String asked;
    private AdzunaClient client;

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", x -> {
            asked = x.getRequestURI().toString();
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(status, bytes.length);
            x.getResponseBody().write(bytes);
            x.close();
        });
        server.start();
        JobSearchSettings settings = mock(JobSearchSettings.class);
        when(settings.credentials()).thenReturn(Optional.of(new Credentials("abcd1234", KEY)));
        client = new AdzunaClient(settings, "http://127.0.0.1:" + server.getAddress().getPort(), 0);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void readsJobsAndLeavesOutEstimatedSalaries() {
        body = """
                {"count":1234,"results":[
                {"id":"1","title":"<strong>Staff Nurse</strong> - ICU","company":{"display_name":"City Hospital"},"location":{"display_name":"Pune, Maharashtra"},
                "redirect_url":"https://www.adzuna.in/land/ad/1","description":"Care for patients &amp; families","created":"2026-12-20T10:00:00Z","salary_min":300000,"salary_max":450000,"salary_is_predicted":"0"},
                {"id":"2","title":"Nurse","company":{"display_name":"Clinic"},"location":{"display_name":"India"},"redirect_url":"https://www.adzuna.in/land/ad/2","description":"d",
                "salary_min":300000,"salary_max":450000,"salary_is_predicted":"1"},
                {"id":"3","title":"No employer","company":{},"redirect_url":"https://www.adzuna.in/land/ad/3","description":"d"}]}""";
        Result r = client.search("nurse & midwife", "Pune");
        assertThat(asked).startsWith("/v1/api/jobs/in/search/1?").contains("what=nurse+%26+midwife").contains("where=Pune");
        assertThat(r.total()).isEqualTo(1234);
        assertThat(r.ads()).hasSize(2);
        RawJob first = r.ads().getFirst().job();
        assertThat(first.title()).isEqualTo("Staff Nurse - ICU");
        assertThat(first.location()).isEqualTo("Pune, Maharashtra, India");
        assertThat(first.description()).isEqualTo("Care for patients & families");
        assertThat(Salary.parse(first.salaryText())).get().satisfies(s -> assertThat(s.maxLpa()).isEqualTo(4.5));
        assertThat(r.ads().get(1).job().salaryText()).isNull();
        assertThat(r.ads().get(1).job().location()).isEqualTo("India");
    }

    @Test
    void saysWhatWentWrongWithoutShowingTheKey() {
        body = "{}";
        for (var e : java.util.Map.of(401, "rejected", 429, "limit", 500, "error 500").entrySet()) {
            status = e.getKey();
            assertThatThrownBy(() -> client.search("nurse", null)).isInstanceOf(SearchException.class).hasMessageContaining(e.getValue()).hasMessageNotContaining(KEY);
        }
        status = 200;
        body = "<html>";
        assertThatThrownBy(() -> client.search("nurse", null)).hasMessageContaining("could not read");
        assertThat(new Credentials("abcd1234", KEY).toString()).doesNotContain(KEY);
    }
}
