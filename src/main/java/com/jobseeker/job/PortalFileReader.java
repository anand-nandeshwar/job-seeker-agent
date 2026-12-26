package com.jobseeker.job;

import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.jobseeker.common.UserFacingException;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeVisitor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

/**
 * Reads jobs out of files the user saved: job alert emails (.eml, or saved as .pdf) and job lists (.json).
 * It never opens a link from a file and never contacts a portal.
 */
@Component
public class PortalFileReader {
    /** A list entry with less text than this is treated as having no description. */
    static final int MIN_DESCRIPTION = 300;
    private static final int MAX_JOBS = 200;
    private static final int MAX_DETAILS = 8;
    private static final int MAX_PART_DEPTH = 8;
    private static final Pattern LINKEDIN = Pattern.compile("/jobs/view/(?:[^/?#]*-)?(\\d{6,})");
    private static final Pattern NAUKRI = Pattern.compile("/job-listings-[^?#]*?-(\\d{6,})(?:[?#]|$)");
    private static final Pattern INDEED = Pattern.compile("[?&]jk=([0-9a-fA-F]{16})\\b");
    /** Buttons and page furniture, not job titles. */
    private static final Pattern FURNITURE = Pattern.compile(
            "(?:view|see|show|browse|search|manage|edit|apply|easy apply|unsubscribe|help|download|learn more|save|click|know more|update)\\b.*", Pattern.CASE_INSENSITIVE);
    /** Lines in a job card that are neither the employer nor the place. */
    private static final Pattern NOISE = Pattern.compile(
            "(?i).*(\\b(?:ago|reviews?|ratings?|applicants?|alumni|connections?|lacs?|lakhs?|lpa|yrs?|years?|not disclosed|recruiting|promoted|posted|new|today|just now|fast growing|be an early)\\b|₹).*|[\\d.,\\s()+★*-]+");

    private final Locations locations;
    private final JobIntake intake;

    public PortalFileReader(Locations locations, JobIntake intake) {
        this.locations = locations;
        this.intake = intake;
    }

    /** description is null when the file does not contain one; company is never null. */
    public record Listing(Portal portal, String externalId, String title, String company, String location, String url, String description, String salary) {}

    /** @param unreadable entries that looked like jobs but did not name an employer or a usable link */
    public record Contents(List<Listing> jobs, int unreadable) {}

    public enum Portal {
        LINKEDIN("LinkedIn", "linkedin.com"), NAUKRI("Naukri", "naukri.com"), INDEED("Indeed", "indeed.com"), OTHER("Job list", null);

        public final String label;
        private final String domain;

        Portal(String label, String domain) {
            this.label = label;
            this.domain = domain;
        }

        static Portal of(String url) {
            String host = Texts.safeUrl(url).map(u -> URI.create(u).getHost().toLowerCase()).orElse("");
            for (Portal p : values()) {
                if (p.domain != null && (host.equals(p.domain) || host.endsWith("." + p.domain))) return p;
            }
            return OTHER;
        }
    }

    private record Link(Portal portal, String id, String url) {}

    /** A run of text and the job link around it, if any. */
    private record Piece(String text, String href) {}

    public Contents read(String extension, byte[] content) {
        Contents c = switch (extension) {
            case "eml" -> email(content);
            case "pdf" -> pdf(content);
            default -> list(content);
        };
        if (c.jobs().size() > MAX_JOBS) throw new UserFacingException("This file has more than " + MAX_JOBS + " jobs. Please split it.");
        return c;
    }

    // ---- job alert emails

    private Contents email(byte[] content) {
        String html;
        try {
            html = html(new MimeMessage(Session.getInstance(new Properties()), new ByteArrayInputStream(content)), 0);
        } catch (MessagingException | IOException e) {
            throw new UserFacingException("I could not read this email. Please save it again as an .eml file.", e);
        }
        return html == null ? new Contents(List.of(), 0) : alert(pieces(html));
    }

    private Contents pdf(byte[] content) {
        List<Piece> pieces = new ArrayList<>();
        for (PdfPieces.Run run : PdfPieces.read(content)) {
            for (String part : run.text().split("\\s[·•|]\\s")) {
                if (!part.isBlank()) pieces.add(new Piece(part.strip(), run.href()));
            }
        }
        if (pieces.stream().noneMatch(p -> link(p.href()).isPresent())) {
            throw new UserFacingException("This PDF has no clickable job links, so I cannot tell which jobs are in it. "
                    + "Open the email and save it as a PDF from your browser's print window, or upload the .eml file.");
        }
        return alert(pieces);
    }

    private Contents alert(List<Piece> pieces) {
        Map<String, Listing> found = new LinkedHashMap<>();
        int unreadable = 0;
        for (int i = 0; i < pieces.size(); i++) {
            Piece p = pieces.get(i);
            Link link = link(p.href()).orElse(null);
            if (link == null || !title(p.text()) || link.id() == null && !intake.wantedTitle(p.text())) continue;
            if (link.id() != null && found.containsKey(link.id())) continue;
            List<String> details = details(pieces, i, link);
            String company = company(details);
            if (company == null) {
                unreadable++;
                continue;
            }
            String place = details.stream().skip(details.indexOf(company) + 1L).filter(locations::names).findFirst().orElse(null);
            String id = link.id() != null ? link.id() : Texts.sha256(Texts.normalize(p.text() + "|" + company + "|" + place)).substring(0, 32);
            found.putIfAbsent(id, new Listing(link.portal(), id, p.text(), company, place, link.url(), null, null));
        }
        // The same job is often linked twice, first from a logo or button that has no employer next to it.
        return new Contents(List.copyOf(found.values()), found.isEmpty() ? unreadable : Math.max(0, unreadable - found.size()));
    }

    private static String html(Part part, int depth) throws MessagingException, IOException {
        if (depth > MAX_PART_DEPTH) return null;
        if (part.isMimeType("text/html")) return part.getContent().toString();
        Object body = part.isMimeType("multipart/*") || part.isMimeType("message/rfc822") ? part.getContent() : null;
        if (body instanceof Multipart parts) {
            for (int i = 0; i < parts.getCount(); i++) {
                String found = html(parts.getBodyPart(i), depth + 1);
                if (found != null) return found;
            }
        }
        // An alert that was forwarded as an attachment.
        return body instanceof Part inner ? html(inner, depth + 1) : null;
    }

    private static List<Piece> pieces(String html) {
        List<Piece> out = new ArrayList<>();
        org.jsoup.nodes.Document doc = Jsoup.parse(html);
        doc.select("style, script, title, [style~=(?i)display:\\s*none]").remove();
        doc.body().traverse(new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (!(node instanceof TextNode t) || t.isBlank()) return;
                Element a = t.parent() instanceof Element e ? e.closest("a[href]") : null;
                for (String part : t.text().split("\\s[·•|]\\s")) {
                    String text = part.replaceAll("[\\u00a0\\u200b\\u200c\\u034f\\ufeff\\s]+", " ").strip();
                    if (!text.isEmpty()) out.add(new Piece(text, a == null ? null : a.attr("href")));
                }
            }
        });
        return out;
    }

    private List<String> details(List<Piece> pieces, int titleAt, Link link) {
        List<String> out = new ArrayList<>();
        for (int j = titleAt + 1; j < pieces.size() && out.size() < MAX_DETAILS; j++) {
            Piece next = pieces.get(j);
            Link other = link(next.href()).orElse(null);
            boolean anotherJob = other != null && !other.url().equals(link.url()) && title(next.text())
                    && (other.id() != null || intake.wantedTitle(next.text()));
            if (anotherJob) break;
            if (!next.text().equals(pieces.get(titleAt).text())) out.add(next.text());
        }
        return out;
    }

    private String company(List<String> details) {
        List<String> useful = details.stream().filter(d -> d.length() <= 100 && !NOISE.matcher(d).matches() && !FURNITURE.matcher(d).matches()).toList();
        if (useful.isEmpty()) return null;
        String first = useful.getFirst();
        // A place where the employer should be, and no other place after it: the employer is missing.
        return locations.names(first) && useful.stream().skip(1).noneMatch(locations::names) ? null : first;
    }

    private static boolean title(String text) {
        return text.length() >= 4 && text.length() <= 150 && !FURNITURE.matcher(text).matches() && !NOISE.matcher(text).matches();
    }

    /**
     * The portal and job behind a link. When the link shows the job number, only a clean link is kept, without the tracking
     * and sign-in tokens that alert emails add. A redirect link without a number is kept whole: nothing else leads to the job.
     */
    private static Optional<Link> link(String href) {
        Portal portal = Portal.of(href);
        if (portal == Portal.OTHER) return Optional.empty();
        String url = Texts.safeUrl(href).orElseThrow();
        Matcher m = switch (portal) {
            case LINKEDIN -> LINKEDIN.matcher(url);
            case NAUKRI -> NAUKRI.matcher(url);
            default -> INDEED.matcher(url);
        };
        if (!m.find()) return Optional.of(new Link(portal, null, url));
        String id = m.group(1);
        return Optional.of(new Link(portal, id, switch (portal) {
            case LINKEDIN -> "https://www.linkedin.com/jobs/view/" + id + "/";
            case NAUKRI -> url.replaceAll("[?#].*", "");
            default -> "https://" + URI.create(url).getHost() + "/viewjob?jk=" + id;
        }));
    }

    // ---- job lists

    private Contents list(byte[] content) {
        JsonNode root;
        try {
            // Chat assistants like to wrap JSON in a code fence.
            root = Json.tree(new String(content, StandardCharsets.UTF_8).replace("\ufeff", "").strip()
                    .replaceFirst("^```\\w*\\s*", "").replaceFirst("\\s*```$", ""));
        } catch (JacksonException e) {
            throw new UserFacingException("This file is not a valid job list. The user guide shows the format.", e);
        }
        JsonNode rows = root.isObject() ? root.path("jobs") : root;
        if (!rows.isArray()) throw new UserFacingException("This file is not a valid job list. The user guide shows the format.");
        Map<String, Listing> found = new LinkedHashMap<>();
        int unreadable = 0;
        for (JsonNode row : rows) {
            String title = text(row, "title");
            String company = text(row, "company");
            String url = Texts.safeUrl(text(row, "url")).orElse(null);
            if (title == null || company == null || url == null) {
                unreadable++;
                continue;
            }
            Link link = link(url).orElse(null);
            boolean known = link != null && link.id() != null;
            String id = known ? link.id() : Texts.sha256(url + "|" + Texts.normalize(title)).substring(0, 32);
            String description = text(row, "description");
            found.putIfAbsent(id, new Listing(Portal.of(url), id, title, company, text(row, "location"), known ? link.url() : url,
                    description != null && description.length() >= MIN_DESCRIPTION ? description : null, text(row, "salary")));
        }
        return new Contents(List.copyOf(found.values()), unreadable);
    }

    private static String text(JsonNode row, String field) {
        JsonNode v = row.path(field);
        return v.isString() || v.isNumber() ? Texts.blankToNull(v.asString()) : null;
    }
}
