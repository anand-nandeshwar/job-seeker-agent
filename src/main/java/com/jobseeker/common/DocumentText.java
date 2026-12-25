package com.jobseeker.common;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import org.apache.tika.Tika;
import org.springframework.stereotype.Component;

/** Reads text out of uploaded documents. Files are only ever opened for reading. */
@Component
public class DocumentText {
    private static final int MAX_CHARS = 500_000;
    private final Tika tika = new Tika();

    public DocumentText() {
        tika.setMaxStringLength(MAX_CHARS);
    }

    public String extract(Path file) {
        String text;
        try {
            text = tika.parseToString(file);
        } catch (Exception e) {
            throw new UserFacingException("I could not read " + file.getFileName() + ". Is it damaged or password protected?", e);
        }
        if (Texts.blank(text)) {
            throw new UserFacingException("There is no text in this file. If it is a scan, please export a text version first.");
        }
        return text.replace("\r\n", "\n").replaceAll("[ \\t\\u00a0]+", " ").replaceAll("\\n\\s*\\n\\s*\\n+", "\n\n").strip();
    }

    public static String extension(String filename, Set<String> allowed) {
        String name = filename == null ? "" : filename;
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
        if (!allowed.contains(ext)) {
            throw new UserFacingException("Unsupported file type. Please use one of: " + String.join(", ", allowed.stream().sorted().toList()) + ".");
        }
        return ext;
    }
}
