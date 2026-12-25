package com.jobseeker.application;

import com.jobseeker.application.ApplicationPackage.Role;
import com.jobseeker.application.ApplicationPackage.TailoredResume;
import com.jobseeker.common.Texts;
import com.jobseeker.resume.CandidateProfile;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.springframework.stereotype.Component;

/** Writes a tailored resume as a new, single-column Word file that applicant tracking systems can read. */
@Component
public class ResumeDocument {
    public void write(TailoredResume r, CandidateProfile person, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try (XWPFDocument doc = new XWPFDocument(); OutputStream out = Files.newOutputStream(target)) {
            line(doc, Objects.requireNonNullElse(person.name(), ""), true, 18, 0);
            line(doc, r.headline(), false, 12, 0);
            line(doc, Stream.of(person.email(), person.phone()).filter(Objects::nonNull).collect(Collectors.joining(" | ")), false, 10, 6);
            section(doc, "Summary", List.of(r.summary()));
            section(doc, "Skills", r.skills().isEmpty() ? List.of() : List.of(String.join(", ", r.skills())));
            heading(doc, "Experience");
            for (Role role : r.experience()) {
                line(doc, Stream.of(role.title(), role.employer(), role.period()).filter(s -> !Texts.blank(s)).collect(Collectors.joining(" | ")), true, 11, 2);
                for (String b : role.bullets()) {
                    XWPFParagraph p = doc.createParagraph();
                    p.setIndentationLeft(360);
                    p.setIndentationHanging(180);
                    run(p, "• " + b, false, 10);
                }
            }
            section(doc, "Certifications", r.certifications());
            section(doc, "Education", r.education());
            doc.write(out);
        }
    }

    private static void section(XWPFDocument doc, String title, List<String> lines) {
        List<String> text = lines.stream().filter(l -> !Texts.blank(l)).toList();
        if (text.isEmpty()) return;
        heading(doc, title);
        text.forEach(l -> line(doc, l, false, 10, 2));
    }

    private static void heading(XWPFDocument doc, String title) {
        XWPFParagraph p = doc.createParagraph();
        p.setSpacingBefore(200);
        run(p, title.toUpperCase(), true, 11);
    }

    private static void line(XWPFDocument doc, String text, boolean bold, int size, int after) {
        if (Texts.blank(text)) return;
        XWPFParagraph p = doc.createParagraph();
        p.setSpacingAfter(after * 20);
        run(p, text, bold, size);
    }

    private static void run(XWPFParagraph p, String text, boolean bold, int size) {
        XWPFRun run = p.createRun();
        run.setFontFamily("Calibri");
        run.setFontSize(size);
        run.setBold(bold);
        run.setText(text);
    }
}
