package com.jobseeker.job;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Hiring platforms that publish an employer's openings through a public, documented feed. */
public enum BoardProvider {
    GREENHOUSE("Greenhouse", "(?:boards|job-boards)(?:\\.eu)?\\.greenhouse\\.io/(?:embed/job_board\\?for=)?([\\w-]+)"),
    LEVER("Lever", "jobs\\.lever\\.co/([\\w-]+)"),
    ASHBY("Ashby", "jobs\\.ashbyhq\\.com/([\\w-]+)"),
    SMARTRECRUITERS("SmartRecruiters", "(?:careers|jobs)\\.smartrecruiters\\.com/([\\w-]+)");

    public final String label;
    private final Pattern url;

    BoardProvider(String label, String url) {
        this.label = label;
        this.url = Pattern.compile("^https?://" + url, Pattern.CASE_INSENSITIVE);
    }

    public record Board(BoardProvider provider, String slug) {}

    public static Optional<Board> fromUrl(String link) {
        for (BoardProvider p : values()) {
            Matcher m = p.url.matcher(link == null ? "" : link);
            if (m.find()) return Optional.of(new Board(p, m.group(1)));
        }
        return Optional.empty();
    }
}
