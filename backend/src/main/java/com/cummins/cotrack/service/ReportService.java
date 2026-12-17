package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.lowagie.text.Document;
import com.lowagie.text.Font;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

@Service
public class ReportService {
    private static final Color NAVY = new Color(0x19, 0x32, 0x4D);
    private static final Color BORDER = new Color(0xDC, 0xE3, 0xEA);

    private final AttainmentService attainment;
    private final MappingService mappingService;

    public ReportService(AttainmentService attainment, MappingService mappingService) {
        this.attainment = attainment;
        this.mappingService = mappingService;
    }

    private static String fmt(Double d) {
        return d == null ? "-" : String.format("%.2f", d);
    }

    // ---------------------------------------------------------------- PDF

    public byte[] pdf(Long courseId,String division) {
        AttainmentDto a = attainment.compute(courseId,division);
        CourseDto c = a.course();
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Document doc = new Document(PageSize.A4.rotate(), 36, 36, 36, 36);
            PdfWriter.getInstance(doc, out);
            doc.open();

            Font h1 = new Font(Font.HELVETICA, 15, Font.BOLD, NAVY);
            Font h2 = new Font(Font.HELVETICA, 11, Font.BOLD, NAVY);
            Font body = new Font(Font.HELVETICA, 9);
            Font small = new Font(Font.HELVETICA, 8, Font.NORMAL, Color.GRAY);
            Font th = new Font(Font.HELVETICA, 9, Font.BOLD, Color.WHITE);

            doc.add(new Paragraph("CO-Track - Course & Program Outcome Attainment Report", h1));
            doc.add(new Paragraph("Department of Electronics and Telecommunication Engineering, MKSSS's Cummins College of Engineering for Women, Pune", small));
            doc.add(new Paragraph(" ", body));
            doc.add(new Paragraph(c.code() + " - " + c.name() + "   |   " + c.year() + " Sem " + c.semester()
                    + "   |   " + c.courseType() + "   |   Credits " + c.credits(), h2));
            doc.add(new Paragraph("Marks scheme - ISE " + c.iseMarks() + ", ESE " + c.eseMarks() + ", Pr/Or " + c.prOrMarks()
                    + ", Total " + c.totalMarks(), body));
            SettingsDto s = a.settings();
            doc.add(new Paragraph("Thresholds - student pass >= " + s.passPercent() + "% of CO max; level 1 if P <= "
                    + s.level1Upper() + "%, level 2 if P <= " + s.level2Upper() + "%, else level 3. Assessments used: "
                    + (a.assessments().isEmpty() ? "none uploaded" : String.join(", ", a.assessments())), body));
            doc.add(new Paragraph("Generated " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm")), small));
            doc.add(new Paragraph(" ", body));

            doc.add(new Paragraph("CO Attainment", h2));
            int cols = 3 + a.assessments().size();
            PdfPTable t = new PdfPTable(cols);
            t.setWidthPercentage(100);
            float[] w = new float[cols];
            w[0] = 6; w[1] = 54;
            for (int i = 2; i < cols - 1; i++) w[i] = 14;
            w[cols - 1] = 8;
            t.setWidths(w);
            header(t, th, "CO", "Description");
            for (String as : a.assessments()) header(t, th, as + " (% pass / lvl)");
            header(t, th, "level");
            for (CoAttainmentDto co : a.coAttainment()) {
                cell(t, "CO" + co.coNumber(), body);
                cell(t, co.description(), body);
                for (String as : a.assessments()) {
                    PerAssessmentDto p = co.perAssessment().stream().filter(x -> x.assessment().equals(as)).findFirst().orElse(null);
                    cell(t, p == null ? "-" : String.format("%.1f%% / %d", p.percentPassed(), p.level()), body);
                }
                cell(t, fmt(co.level()), body);
            }
            doc.add(t);
            doc.add(new Paragraph(" ", body));

            doc.add(new Paragraph("PO Attainment (approved mappings only)", h2));
            PdfPTable pt = new PdfPTable(4);
            pt.setWidthPercentage(100);
            pt.setWidths(new float[]{8, 60, 16, 16});
            header(pt, th, "PO", "Title", "Attainment", "Mapped COs");
            for (PoAttainmentDto p : a.poAttainment()) {
                cell(pt, p.po(), body);
                cell(pt, p.title(), body);
                cell(pt, fmt(p.attainment()), body);
                cell(pt, String.valueOf(p.contributingMappings()), body);
            }
            doc.add(pt);
            if (a.unapprovedMappings() > 0) {
                doc.add(new Paragraph(a.unapprovedMappings() + " CO-PO mapping(s) are not approved yet and are excluded from PO attainment.", small));
            }
            doc.close();
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("PDF generation failed: " + e.getMessage(), e);
        }
    }

    private static void header(PdfPTable t, Font f, String... labels) {
        for (String l : labels) {
            PdfPCell c = new PdfPCell(new Phrase(l, f));
            c.setBackgroundColor(NAVY);
            c.setPadding(4);
            c.setBorderColor(BORDER);
            t.addCell(c);
        }
    }

    private static void cell(PdfPTable t, String v, Font f) {
        PdfPCell c = new PdfPCell(new Phrase(v, f));
        c.setPadding(4);
        c.setBorderColor(BORDER);
        t.addCell(c);
    }

    // ---------------------------------------------------------------- Excel

    public byte[] excel(Long courseId,String division) {
        AttainmentDto a = attainment.compute(courseId,division);
        MappingMatrixDto mx = mappingService.matrix(courseId);
        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            org.apache.poi.ss.usermodel.Font bold = wb.createFont();
            bold.setBold(true);
            bold.setColor(IndexedColors.WHITE.getIndex());
            CellStyle head = wb.createCellStyle();
            head.setFont(bold);
            head.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            head.setWrapText(true);
            CellStyle wrap = wb.createCellStyle();
            wrap.setWrapText(true);
            wrap.setVerticalAlignment(VerticalAlignment.TOP);

            // CO attainment
            Sheet co = wb.createSheet("CO Attainment");
            Row h = co.createRow(0);
            int c = 0;
            put(h, c++, "CO", head);
            put(h, c++, "Description", head);
            for (String as : a.assessments()) {
                put(h, c++, as + " total students", head);
                put(h, c++, as + " absent", head);
                put(h, c++, as + " passed", head);
                put(h, c++, as + " % passed", head);
                put(h, c++, as + " level", head);
            }
            put(h, c, "level", head);
            int r = 1;
            for (CoAttainmentDto x : a.coAttainment()) {
                Row row = co.createRow(r++);
                int k = 0;
                row.createCell(k++).setCellValue("CO" + x.coNumber());
                Cell d = row.createCell(k++);
                d.setCellValue(x.description());
                d.setCellStyle(wrap);
                for (String as : a.assessments()) {
                    PerAssessmentDto p = x.perAssessment().stream().filter(q -> q.assessment().equals(as)).findFirst().orElse(null);
                    if (p == null) { k += 5; continue; }
                    row.createCell(k++).setCellValue(p.totalStudents());
                    row.createCell(k++).setCellValue(p.absent());
                    row.createCell(k++).setCellValue(p.passed());
                    row.createCell(k++).setCellValue(p.percentPassed());
                    row.createCell(k++).setCellValue(p.level());
                }
                if (x.level() != null) row.createCell(k).setCellValue(x.level());
            }
            co.setColumnWidth(0, 8 * 256);
            co.setColumnWidth(1, 60 * 256);

            // PO attainment
            Sheet po = wb.createSheet("PO Attainment");
            Row ph = po.createRow(0);
            put(ph, 0, "PO", head);
            put(ph, 1, "Title", head);
            put(ph, 2, "Attainment", head);
            put(ph, 3, "Mapped COs", head);
            r = 1;
            for (PoAttainmentDto p : a.poAttainment()) {
                Row row = po.createRow(r++);
                row.createCell(0).setCellValue(p.po());
                row.createCell(1).setCellValue(p.title());
                if (p.attainment() != null) row.createCell(2).setCellValue(p.attainment());
                row.createCell(3).setCellValue(p.contributingMappings());
            }
            po.setColumnWidth(1, 45 * 256);
            po.setColumnWidth(2, 14 * 256);

            // CO-PO matrix (approved strengths)
            Sheet mx2 = wb.createSheet("CO-PO Matrix");
            Row mh = mx2.createRow(0);
            put(mh, 0, "CO", head);
            for (int i = 0; i < mx.pos().size(); i++) put(mh, 1 + i, mx.pos().get(i).code(), head);
            r = 1;
            for (MappingRowDto row : mx.rows()) {
                Row xr = mx2.createRow(r++);
                xr.createCell(0).setCellValue("CO" + row.coNumber());
                for (int i = 0; i < row.cells().size(); i++) {
                    MappingCellDto cell = row.cells().get(i);
                    if ("APPROVED".equals(cell.status()) && cell.strength() > 0)
                        xr.createCell(1 + i).setCellValue(cell.strength());
                }
            }

            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Excel generation failed: " + e.getMessage(), e);
        }
    }

    private static void put(Row row, int col, String v, CellStyle style) {
        Cell c = row.createCell(col);
        c.setCellValue(v);
        c.setCellStyle(style);
    }
}
