package com.jobseeker.job;

import com.jobseeker.common.UserFacingException;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

/** The text of an email saved as a PDF, in reading order, with the link each run of text sits on. */
final class PdfPieces extends PDFTextStripper {
    /** An alert email prints to a few pages. */
    private static final int MAX_PAGES = 30;

    /** href is null for text that is not a link. */
    record Run(String text, String href) {}

    private record Area(float left, float top, float right, float bottom, String href) {}

    private record Style(String font, float size, float y) {}

    private final List<Run> runs = new ArrayList<>();
    private final List<Area> areas = new ArrayList<>();
    private final StringBuilder text = new StringBuilder();
    private String href;
    private Style style;
    /** The style of the last run, to join a title that wraps onto a second line. */
    private Style previous;

    private PdfPieces() {
        setSortByPosition(true);
        setEndPage(MAX_PAGES);
    }

    static List<Run> read(byte[] content) {
        try (PDDocument document = Loader.loadPDF(content)) {
            PdfPieces pieces = new PdfPieces();
            pieces.getText(document);
            pieces.flush();
            return pieces.runs;
        } catch (IOException e) {
            throw new UserFacingException("I could not read this PDF. Is it damaged or password protected?", e);
        }
    }

    @Override
    protected void startPage(PDPage page) throws IOException {
        flush();
        previous = null;
        areas.clear();
        PDRectangle box = page.getCropBox();
        for (var annotation : page.getAnnotations()) {
            if (annotation instanceof PDAnnotationLink link && link.getAction() instanceof PDActionURI uri && uri.getURI() != null) {
                PDRectangle r = link.getRectangle();
                // Links are measured from the bottom of the page, text from the top.
                areas.add(new Area(r.getLowerLeftX() - box.getLowerLeftX(), box.getUpperRightY() - r.getUpperRightY(),
                        r.getUpperRightX() - box.getLowerLeftX(), box.getUpperRightY() - r.getLowerLeftY(), uri.getURI()));
            }
        }
    }

    @Override
    protected void writeString(String ignored, List<TextPosition> positions) {
        for (TextPosition p : positions) {
            float x = p.getXDirAdj() + p.getWidthDirAdj() / 2;
            float y = p.getYDirAdj() - p.getHeightDir() / 2;
            String under = areas.stream().filter(a -> x >= a.left && x <= a.right && y >= a.top && y <= a.bottom)
                    .map(Area::href).findFirst().orElse(null);
            if (!Objects.equals(under, href)) flush();
            if (text.isEmpty()) {
                href = under;
                style = new Style(p.getFont().getName(), p.getFontSizeInPt(), p.getYDirAdj());
            }
            text.append(p.getUnicode());
        }
    }

    @Override
    protected void writeWordSeparator() {
        text.append(' ');
    }

    @Override
    protected void writeLineSeparator() {
        flush();
    }

    private void flush() {
        String line = text.toString().replaceAll("[\\u00a0\\u200b\\u200c\\u034f\\ufeff\\s]+", " ").strip();
        text.setLength(0);
        if (line.isEmpty()) return;
        Run last = runs.isEmpty() ? null : runs.getLast();
        // Only the first line of a link can wrap. In a card that is one big link, the lines below it are the employer and the place.
        boolean first = runs.size() < 2 || !Objects.equals(runs.get(runs.size() - 2).href(), href);
        boolean wrapped = first && last != null && href != null && href.equals(last.href()) && previous != null
                && previous.font().equals(style.font()) && Math.abs(previous.size() - style.size()) < 0.5f
                && style.y() > previous.y() && style.y() - previous.y() < style.size() * 1.8f;
        if (wrapped) runs.set(runs.size() - 1, new Run(last.text() + " " + line, href));
        else runs.add(new Run(line, href));
        previous = style;
    }
}
