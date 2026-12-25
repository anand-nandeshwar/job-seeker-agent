package com.jobseeker.report;

import com.jobseeker.application.JobApplication;
import com.jobseeker.config.AgentProperties;
import com.jobseeker.job.JobPosting;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Component;

@Component
public class TrackerExport {
    private static final List<String> HEADERS = List.of("Company", "Job title", "Company type", "Company tier", "Company quality score",
            "Resume match score", "Overall opportunity score", "Location", "Salary", "Job URL", "Job portal", "Job posting date",
            "Application date", "Resume version", "Recruiter details", "Application status", "Follow-up date", "Interview details", "Notes", "Confirmation");

    private final ZoneId zone;

    public TrackerExport(AgentProperties properties) {
        this.zone = ZoneId.of(properties.search().zone());
    }

    public byte[] excel(List<JobApplication> applications) {
        try (XSSFWorkbook book = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sheet = book.createSheet("Applications");
            CellStyle bold = book.createCellStyle();
            Font font = book.createFont();
            font.setBold(true);
            bold.setFont(font);
            Row head = sheet.createRow(0);
            for (int i = 0; i < HEADERS.size(); i++) {
                head.createCell(i).setCellValue(HEADERS.get(i));
                head.getCell(i).setCellStyle(bold);
                sheet.setColumnWidth(i, 22 * 256);
            }
            sheet.createFreezePane(0, 1);
            int r = 1;
            for (JobApplication a : applications) {
                JobPosting j = a.getJob();
                Object[] values = {j.getCompany().getName(), j.getTitle(), j.getCompany().modelLabel(), j.getCompany().tierLabel(),
                        j.getCompany().getQualityScore(), j.getMatchScore(), j.getOverallScore(), j.getLocation(), j.getSalaryText(), j.getUrl(),
                        j.sourceLabel(), day(j.getPostedAt()), day(a.getAppliedAt()),
                        a.getTailoredResumePath() != null ? "Tailored" : a.getResumeVersionId() != null ? "Original" : null,
                        a.getRecruiterDetails(), a.getStatus().label, a.getFollowUpOn() == null ? null : a.getFollowUpOn().toString(),
                        a.getInterviewDetails(), a.getNotes(), a.getConfirmation()};
                Row row = sheet.createRow(r++);
                for (int i = 0; i < values.length; i++) {
                    if (values[i] instanceof Double d) row.createCell(i).setCellValue(d);
                    else if (values[i] != null) row.createCell(i).setCellValue(values[i].toString());
                }
            }
            book.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private String day(Instant i) {
        return i == null ? null : i.atZone(zone).toLocalDate().toString();
    }
}
