package com.jobseeker.company;

import static org.assertj.core.api.Assertions.assertThat;

import com.jobseeker.TestSupport;
import com.jobseeker.ai.AiClient.Research;
import com.jobseeker.ai.AiClient.Source;
import com.jobseeker.common.DocumentText;
import com.jobseeker.company.CompanyResearcher.Draft;
import com.jobseeker.company.CompanyResearcher.DraftFact;
import com.jobseeker.company.CompanyResearcher.DraftRating;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CompanyTest {
    @TempDir
    Path dir;
    private final CompanyListParser parser = new CompanyListParser(new DocumentText());

    @Test
    void readsListsInEveryFormatAndRemovesDuplicates() throws Exception {
        Path csv = Files.writeString(dir.resolve("a.csv"), "No,Company Name,City\n1,\"Acme, Inc.\",Pune\n2,Globex Pvt Ltd,Pune\n3,GLOBEX,Pune\n");
        assertThat(parser.parse(csv, "csv")).containsExactly("Acme, Inc", "Globex Pvt Ltd");
        Path txt = Files.writeString(dir.resolve("a.txt"), "Target companies\n1. Acme\n- Globex\n\nInitech Technologies\n");
        assertThat(parser.parse(txt, "txt")).containsExactly("Acme", "Globex", "Initech Technologies");
        Path xlsx = dir.resolve("a.xlsx");
        try (XSSFWorkbook b = new XSSFWorkbook(); OutputStream out = Files.newOutputStream(xlsx)) {
            var s = b.createSheet();
            s.createRow(0).createCell(1).setCellValue("Company");
            s.createRow(1).createCell(1).setCellValue("Acme");
            b.write(out);
        }
        assertThat(parser.parse(xlsx, "xlsx")).containsExactly("Acme");
        Path docx = dir.resolve("a.docx");
        try (XWPFDocument d = new XWPFDocument(); OutputStream out = Files.newOutputStream(docx)) {
            d.createParagraph().createRun().setText("Acme");
            d.createParagraph().createRun().setText("Globex");
            d.write(out);
        }
        assertThat(parser.parse(docx, "docx")).containsExactly("Acme", "Globex");
    }

    @Test
    void scoresOnlyWhatHasASourceTheSearchReturned() {
        Company c = new Company();
        c.setName("Acme");
        String real = "https://acme.example/report";
        Draft draft = new Draft(BusinessModel.SAAS, Optional.of(2), "Established product", Confidence.HIGH, List.of(
                new DraftRating(QualityCriterion.STABILITY, Optional.of(80), "Profitable", List.of(real)),
                new DraftRating(QualityCriterion.COMPENSATION, Optional.of(95), "Pays well", List.of("https://made-up.example/pay")),
                new DraftRating(QualityCriterion.BRAND, Optional.of(60), "Known", List.of(real + "/"))),
                List.of(new DraftFact("Listed company", real), new DraftFact("Has 1 million staff", "https://made-up.example")),
                List.of(), List.of(), "", "https://acme.example", "javascript:alert(1)", "", "");
        new CompanyResearcher(TestSupport.NO_AI, Clock.systemUTC()).apply(c, draft, new Research("", List.of(new Source("Report", real))));
        assertThat(c.assessment().score(QualityCriterion.COMPENSATION)).isNull();
        assertThat(c.assessment().facts()).hasSize(1);
        assertThat(c.getQualityScore()).isEqualTo(75.0);
        assertThat(c.getQualityCoverage()).isEqualTo(0.2);
        assertThat(c.getTier()).isEqualTo(2);
        assertThat(c.getTierConfidence()).isEqualTo(Confidence.LOW);
        assertThat(c.getCareersUrl()).isNull();
    }
}
