package com.jobseeker.company;

import com.jobseeker.common.DocumentText;
import com.jobseeker.common.UserFacingException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;

/** Extracts company names from PDF, Word, Excel, CSV and text lists. */
@Component
public class CompanyListParser {
    public static final Set<String> TYPES = Set.of("pdf", "doc", "docx", "xls", "xlsx", "csv", "txt");
    private static final Pattern HEADER = Pattern.compile(
            "(?i)\\W*(?:(?:list|name) of )?(?:target |priority |preferred )?(?:company|companies|employers?|organi[sz]ations?)(?:'s)?(?: (?:names?|list))?\\W*");

    private final DocumentText documents;

    public CompanyListParser(DocumentText documents) {
        this.documents = documents;
    }

    /** Distinct names in document order. */
    public List<String> parse(Path file, String extension) {
        List<String> names = switch (extension) {
            case "xls", "xlsx" -> spreadsheet(file);
            case "csv" -> fromTable(csv(file));
            default -> documents.extract(file).lines()
                    .flatMap(l -> l.chars().filter(c -> c == ',').count() >= 2 ? Pattern.compile(",").splitAsStream(l) : java.util.stream.Stream.of(l))
                    .toList();
        };
        Map<String, String> distinct = new LinkedHashMap<>();
        for (String raw : names) {
            String name = raw.replaceAll("^\\s*(?:[-•*●▪–]+|\\d{1,4}\\s*[.):-])\\s*", "").replaceAll("[\\s;,.|]+$", "").strip();
            if (plausible(name)) distinct.putIfAbsent(CompanyNames.normalize(name), name);
        }
        if (distinct.isEmpty()) throw new UserFacingException("I found no company names in this file. Please put one name per line or in a \"Company\" column.");
        return List.copyOf(distinct.values());
    }

    private static boolean plausible(String s) {
        return s.length() >= 2 && s.length() <= 80 && s.split("\\s+").length <= 8 && s.matches(".*\\p{L}.*")
                && !s.contains("@") && !s.matches("(?i)https?://.*") && !HEADER.matcher(s).matches();
    }

    private static List<String> spreadsheet(Path file) {
        DataFormatter format = new DataFormatter();
        List<String> names = new ArrayList<>();
        try (Workbook book = WorkbookFactory.create(file.toFile(), null, true)) {
            for (Sheet sheet : book) {
                List<List<String>> rows = new ArrayList<>();
                for (Row row : sheet) {
                    List<String> cells = new ArrayList<>();
                    for (int i = 0; i < Math.max(row.getLastCellNum(), 0); i++) cells.add(format.formatCellValue(row.getCell(i)));
                    rows.add(cells);
                }
                names.addAll(fromTable(rows));
            }
        } catch (IOException | RuntimeException e) {
            throw new UserFacingException("I could not read this spreadsheet. Is it damaged or password protected?", e);
        }
        return names;
    }

    /** Uses the "Company" column when there is one, else the first column that holds text. */
    static List<String> fromTable(List<List<String>> rows) {
        for (int r = 0; r < Math.min(rows.size(), 10); r++) {
            for (int c = 0; c < rows.get(r).size(); c++) {
                if (HEADER.matcher(rows.get(r).get(c)).matches()) return column(rows.subList(r + 1, rows.size()), c);
            }
        }
        int width = rows.stream().mapToInt(List::size).max().orElse(0);
        for (int c = 0; c < width; c++) {
            List<String> values = column(rows, c);
            if (values.stream().filter(v -> v.matches(".*\\p{L}{2}.*")).count() * 2 > values.size()) return values;
        }
        return List.of();
    }

    private static List<String> column(List<List<String>> rows, int c) {
        return rows.stream().filter(r -> r.size() > c).map(r -> r.get(c)).filter(v -> !v.isBlank()).toList();
    }

    private static List<List<String>> csv(Path file) {
        String text;
        try {
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8).replace("\uFEFF", "");
        } catch (IOException e) {
            throw new UserFacingException("I could not read this file.", e);
        }
        List<List<String>> rows = new ArrayList<>();
        List<String> row = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < text.length() && text.charAt(i + 1) == '"') cell.append(text.charAt(++i));
                else if (ch == '"') quoted = false;
                else cell.append(ch);
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',' || ch == ';' || ch == '\t') {
                row.add(cell.toString());
                cell.setLength(0);
            } else if (ch == '\n') {
                row.add(cell.toString().stripTrailing());
                cell.setLength(0);
                rows.add(row);
                row = new ArrayList<>();
            } else {
                cell.append(ch);
            }
        }
        row.add(cell.toString());
        rows.add(row);
        return rows;
    }
}
