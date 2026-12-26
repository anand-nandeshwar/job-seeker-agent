package com.jobseeker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jobseeker.common.UserFacingException;
import com.jobseeker.job.JobIntake;
import com.jobseeker.job.Locations;
import com.jobseeker.job.PortalFileReader;
import com.jobseeker.job.PortalFileReader.Contents;
import com.jobseeker.job.PortalFileReader.Portal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Base64;
import org.junit.jupiter.api.Test;

/** The emails here are made up from the general shape of portal alerts; they are not copies of real ones. */
class PortalFileReaderTest {
    private final Locations locations = new Locations(TestSupport.preferences());
    private final PortalFileReader reader = new PortalFileReader(locations, new JobIntake(null, locations, Clock.systemUTC(), TestSupport.targets()));

    static byte[] email(String html) {
        return ("From: alerts@example.com\r\nSubject: jobs\r\nMIME-Version: 1.0\r\nContent-Type: multipart/alternative; boundary=\"b\"\r\n\r\n"
                + "--b\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\nplain\r\n"
                + "--b\r\nContent-Type: text/html; charset=UTF-8\r\nContent-Transfer-Encoding: base64\r\n\r\n"
                + Base64.getMimeEncoder().encodeToString(html.getBytes(StandardCharsets.UTF_8)) + "\r\n--b--\r\n").getBytes(StandardCharsets.UTF_8);
    }

    private Contents mail(String html) {
        return reader.read("eml", email(html));
    }

    @Test
    void readsLinkedInCardsAndDropsTrackingTokens() {
        Contents c = mail("""
                <a href="https://www.linkedin.com/comm/jobs/search?x=1">See all jobs</a>
                <table><tr><td><a href="https://www.linkedin.com/comm/jobs/view/4012345678/?trackingId=abc&otpToken=SECRET"><img></a></td>
                <td><a href="https://www.linkedin.com/comm/jobs/view/4012345678/?trackingId=abc&otpToken=SECRET">Senior Java Engineer</a>
                <p>Acme Payments · Pune, Maharashtra, India (Hybrid)</p><p>12 connections</p></td></tr>
                <tr><td><a href="https://www.linkedin.com/comm/jobs/view/4098765432/?otpToken=SECRET">Backend Developer</a>
                <p>Globex · Bengaluru, Karnataka, India</p></td></tr></table>
                <a href="https://www.linkedin.com/comm/psettings/x">Unsubscribe</a>""");
        assertThat(c.unreadable()).isZero();
        assertThat(c.jobs()).extracting(PortalFileReader.Listing::company).containsExactly("Acme Payments", "Globex");
        assertThat(c.jobs().getFirst()).satisfies(j -> {
            assertThat(j.portal()).isEqualTo(Portal.LINKEDIN);
            assertThat(j.title()).isEqualTo("Senior Java Engineer");
            assertThat(j.location()).startsWith("Pune");
            assertThat(j.url()).isEqualTo("https://www.linkedin.com/jobs/view/4012345678/");
            assertThat(j.description()).isNull();
        });
    }

    @Test
    void readsNaukriAndIndeed() {
        Contents c = mail("""
                <div><a href="https://www.naukri.com/job-listings-java-developer-initech-pune-8-to-12-years-101225001234?src=jobalert">Java Developer</a>
                <div>Initech</div><div>4.1 (230 Reviews)</div><div>8-12 Yrs</div><div>40-50 Lacs PA</div><div>Pune, Hyderabad</div></div>
                <div><a href="https://in.indeed.com/viewjob?jk=0123456789abcdef&tk=TOKEN">Java Architect</a><div>Umbrella</div><div>Hyderabad, Telangana</div></div>""");
        assertThat(c.jobs()).extracting(PortalFileReader.Listing::company).containsExactly("Initech", "Umbrella");
        assertThat(c.jobs()).extracting(PortalFileReader.Listing::location).containsExactly("Pune, Hyderabad", "Hyderabad, Telangana");
        assertThat(c.jobs()).extracting(PortalFileReader.Listing::url).noneMatch(u -> u.contains("TOKEN") || u.contains("src="));
    }

    @Test
    void neverGuessesAMissingEmployerAndIgnoresLookalikeSites() {
        Contents c = mail("""
                <div><a href="https://www.linkedin.com/jobs/view/4012345678/">Java Engineer</a><div>Pune, India</div></div>
                <div><a href="https://linkedin.com.evil.example/jobs/view/4012345679/">Java Engineer</a><div>Evil</div></div>""");
        assertThat(c.jobs()).isEmpty();
        assertThat(c.unreadable()).isEqualTo(1);
    }

    /** The PDF was printed by a browser from a made-up alert, the way a person saves an email. */
    @Test
    void readsAnAlertSavedAsPdf() throws java.io.IOException {
        Contents c = reader.read("pdf", getClass().getResourceAsStream("/alert-printed.pdf").readAllBytes());
        assertThat(c.unreadable()).isZero();
        assertThat(c.jobs()).extracting(PortalFileReader.Listing::title).containsExactly(
                "Senior Java Engineer for Payments and Settlement Platforms", "Backend Developer", "Java Developer");
        assertThat(c.jobs()).extracting(PortalFileReader.Listing::company).containsExactly("Acme Payments", "Globex", "Initech");
        assertThat(c.jobs()).extracting(PortalFileReader.Listing::location).first().asString().startsWith("Pune");
        assertThat(c.jobs()).extracting(PortalFileReader.Listing::url).noneMatch(u -> u.contains("SECRET") || u.contains("src="));
    }

    @Test
    void saysWhyAPdfWithoutLinksCannotBeUsed() throws java.io.IOException {
        try (var document = new org.apache.pdfbox.pdmodel.PDDocument(); var out = new java.io.ByteArrayOutputStream()) {
            document.addPage(new org.apache.pdfbox.pdmodel.PDPage());
            document.save(out);
            assertThatThrownBy(() -> reader.read("pdf", out.toByteArray())).isInstanceOf(UserFacingException.class).hasMessageContaining("no clickable job links");
        }
        assertThatThrownBy(() -> reader.read("pdf", "not a pdf".getBytes())).isInstanceOf(UserFacingException.class);
    }

    @Test
    void readsAJobListAndChecksEachEntry() {
        String full = "Java and Spring Boot. ".repeat(20);
        Contents c = reader.read("json", ("```json\n{\"jobs\":[{\"title\":\"Java Lead\",\"company\":\"Acme\",\"location\":\"Pune\",\"url\":\"https://in.indeed.com/viewjob?jk=0123456789abcdef\",\"description\":\""
                + full + "\"},{\"title\":\"Java Dev\",\"company\":\"Acme\",\"url\":\"https://example.com/2\",\"description\":\"short\"},"
                + "{\"title\":\"No link\",\"company\":\"Acme\",\"url\":\"javascript:alert(1)\"}]}\n```").getBytes(StandardCharsets.UTF_8));
        assertThat(c.jobs()).hasSize(2);
        assertThat(c.jobs().getFirst().portal()).isEqualTo(Portal.INDEED);
        assertThat(c.jobs().getFirst().description()).isEqualTo(full.strip());
        assertThat(c.jobs().get(1).description()).isNull();
        assertThat(c.unreadable()).isEqualTo(1);
        assertThatThrownBy(() -> reader.read("json", "not json".getBytes(StandardCharsets.UTF_8))).isInstanceOf(UserFacingException.class);
    }
}
