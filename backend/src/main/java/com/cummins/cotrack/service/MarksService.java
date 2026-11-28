package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import com.cummins.cotrack.web.ApiException;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class MarksService {
    public static final List<String> ASSESSMENTS = List.of("ISE", "ESE", "PR_OR", "T1", "T2");
    private static final Pattern CO_HEADER = Pattern.compile("^CO(\\d+)$", Pattern.CASE_INSENSITIVE);
    private static final int MAX_ERRORS = 50;
    private static final int MAX_STUDENTS = 3000;

    private final CourseService courseService;
    private final CourseOutcomeRepository outcomes;
    private final MarkEntryRepository marks;

    public MarksService(CourseService courseService, CourseOutcomeRepository outcomes, MarkEntryRepository marks) {
        this.courseService = courseService;
        this.outcomes = outcomes;
        this.marks = marks;
    }

    public static String normaliseAssessment(String a) {
        String x = a == null ? "" : a.trim().toUpperCase(Locale.ROOT).replace("/", "_").replace("-", "_");
        if (!ASSESSMENTS.contains(x))
            throw ApiException.badRequest("Assessment must be one of " + ASSESSMENTS + ".");
        return x;
    }

    /** Total marks available for an assessment component of this course (used to suggest per-CO maximums). */
    private double componentTotal(Course c, String assessment) {
        return switch (assessment) {
            case "ISE" -> c.getIseMarks();
            case "ESE" -> c.getEseMarks();
            case "PR_OR" -> c.getPrOrMarks();
            case "T1", "T2" -> c.getIseMarks() / 2.0;
            default -> 0;
        };
    }

    private void requireComponent(Course c, String assessment) {
        if (componentTotal(c, assessment) <= 0) {
            String label = switch (assessment) {
                case "T1", "T2" -> "ISE (tests)";
                case "PR_OR" -> "Pr/Or";
                default -> assessment;
            };
            throw ApiException.badRequest(c.getCode() + " has no " + label + " component (ISE " + c.getIseMarks()
                    + ", ESE " + c.getEseMarks() + ", Pr/Or " + c.getPrOrMarks() + ").");
        }
    }

    // ------------------------------------------------------------------ template

    @Transactional(readOnly = true)
    public byte[] template(Long courseId, String assessmentRaw) {
        Course course = courseService.requireCourse(courseId);
        String assessment = normaliseAssessment(assessmentRaw);
        requireComponent(course, assessment);
        List<CourseOutcome> cos = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        double perCo = Math.round(componentTotal(course, assessment) / cos.size() * 100.0) / 100.0;

        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet("Marks");

            Font bold = wb.createFont();
            bold.setBold(true);
            bold.setColor(IndexedColors.WHITE.getIndex());
            CellStyle head = wb.createCellStyle();
            head.setFont(bold);
            head.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            head.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            head.setAlignment(HorizontalAlignment.CENTER);

            Font boldDark = wb.createFont();
            boldDark.setBold(true);
            CellStyle maxStyle = wb.createCellStyle();
            maxStyle.setFont(boldDark);
            maxStyle.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
            maxStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            maxStyle.setAlignment(HorizontalAlignment.CENTER);

            Row r1 = sh.createRow(0);
            Cell a1 = r1.createCell(0);
            a1.setCellValue("MAX_MARKS");
            a1.setCellStyle(maxStyle);
            r1.createCell(1).setCellStyle(maxStyle);
            Row r2 = sh.createRow(1);
            String[] fixed = {"Roll No", "Student Name"};
            for (int i = 0; i < 2; i++) {
                Cell c = r2.createCell(i);
                c.setCellValue(fixed[i]);
                c.setCellStyle(head);
            }
            for (int i = 0; i < cos.size(); i++) {
                Cell m = r1.createCell(2 + i);
                m.setCellValue(perCo);
                m.setCellStyle(maxStyle);
                Cell h = r2.createCell(2 + i);
                h.setCellValue("CO" + cos.get(i).getCoNumber());
                h.setCellStyle(head);
            }
            sh.setColumnWidth(0, 16 * 256);
            sh.setColumnWidth(1, 32 * 256);
            for (int i = 0; i < cos.size(); i++) sh.setColumnWidth(2 + i, 10 * 256);
            sh.createFreezePane(2, 2);

            Sheet help = wb.createSheet("Instructions");
            String[] lines = {
                    "CO-Track marks template - " + course.getCode() + " " + course.getName(),
                    "Assessment component: " + assessment,
                    "",
                    "1. Row 1 holds MAX_MARKS for each CO column. Edit the yellow cells to the real maximum marks of this assessment.",
                    "   Leave a MAX_MARKS cell empty if that CO was not assessed in this component (the column is then ignored).",
                    "2. Row 2 is the header row (Roll No, Student Name, CO1, CO2, ...). Do not rename or reorder the CO columns' names.",
                    "3. Enter student data from row 3 downwards. Roll No must be unique.",
                    "4. Absent students: type AB or Absent, or leave the cell blank. They are recorded with 0 marks and",
                    "   are still counted in the total number of students.",
                    "5. Marks must be numbers between 0 and the MAX_MARKS of that column.",
                    "6. Uploading again for the same course and assessment replaces the earlier upload."
            };
            for (int i = 0; i < lines.length; i++) help.createRow(i).createCell(0).setCellValue(lines[i]);
            help.setColumnWidth(0, 120 * 256);

            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new ApiException(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not build template: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ upload

    @Transactional
    public UploadResultDto upload(Long courseId, String assessmentRaw, MultipartFile file) {
        Course course = courseService.requireCourse(courseId);
        String assessment = normaliseAssessment(assessmentRaw);
        requireComponent(course, assessment);
        if (file == null || file.isEmpty()) throw ApiException.badRequest("Choose an .xlsx file to upload.");
        String fn = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        if (!fn.endsWith(".xlsx")) throw ApiException.badRequest("Only .xlsx files are supported. Download the template and fill it in.");

        Set<Integer> courseCos = new HashSet<>();
        outcomes.findByCourseIdOrderByCoNumberAsc(courseId).forEach(o -> courseCos.add(o.getCoNumber()));

        List<String> errors = new ArrayList<>();
        List<MarkEntry> entries = new ArrayList<>();
        Set<String> students = new LinkedHashSet<>();
        int absentCells = 0;
        Set<Integer> assessedCos = new TreeSet<>();

        try (InputStream in = file.getInputStream(); Workbook wb = WorkbookFactory.create(in)) {
            Sheet sh = wb.getSheetAt(0);
            FormulaEvaluator ev = wb.getCreationHelper().createFormulaEvaluator();
            Row maxRow = sh.getRow(0);
            Row headRow = sh.getRow(1);
            if (maxRow == null || headRow == null) {
                return fail(assessment, "The sheet must have the MAX_MARKS row (row 1) and the header row (row 2). Use the downloaded template.");
            }
            if (!text(maxRow.getCell(0), ev).toUpperCase(Locale.ROOT).startsWith("MAX")) {
                return fail(assessment, "Cell A1 must say MAX_MARKS. Use the downloaded template.");
            }
            if (!text(headRow.getCell(0), ev).toLowerCase(Locale.ROOT).replace(" ", "").startsWith("rollno")
                    || !text(headRow.getCell(1), ev).toLowerCase(Locale.ROOT).replace(" ", "").startsWith("studentname")) {
                return fail(assessment, "Row 2 must start with the headers 'Roll No' and 'Student Name'.");
            }

            // CO columns
            Map<Integer, Integer> colToCo = new LinkedHashMap<>();
            Map<Integer, Double> colMax = new HashMap<>();
            Set<Integer> seenCo = new HashSet<>();
            int lastCol = Math.max(headRow.getLastCellNum(), 2);
            for (int c = 2; c < lastCol; c++) {
                String h = text(headRow.getCell(c), ev).trim();
                if (h.isEmpty()) continue;
                Matcher m = CO_HEADER.matcher(h);
                if (!m.matches()) {
                    errors.add("Header " + ref(1, c) + ": '" + h + "' is not a CO column (expected CO1, CO2, ...).");
                    continue;
                }
                int co = Integer.parseInt(m.group(1));
                if (!courseCos.contains(co)) {
                    errors.add("Header " + ref(1, c) + ": " + h + " does not exist for course " + course.getCode() + ".");
                    continue;
                }
                if (!seenCo.add(co)) {
                    errors.add("Header " + ref(1, c) + ": " + h + " appears more than once.");
                    continue;
                }
                Cell mc = maxRow.getCell(c);
                Object mv = value(mc, ev);
                if (mv == null) continue; // CO not assessed in this component
                if (!(mv instanceof Double d) || d <= 0) {
                    errors.add("MAX_MARKS " + ref(0, c) + " must be a number greater than 0 (or empty if " + h + " is not assessed).");
                    continue;
                }
                colToCo.put(c, co);
                colMax.put(c, d);
                assessedCos.add(co);
            }
            if (colToCo.isEmpty() && errors.isEmpty())
                errors.add("No CO column has a MAX_MARKS value. Fill row 1 for at least one CO.");

            // student rows
            LocalDateTime now = LocalDateTime.now();
            Set<String> seenRoll = new HashSet<>();
            int last = sh.getLastRowNum();
            for (int r = 2; r <= last && errors.size() < MAX_ERRORS; r++) {
                Row row = sh.getRow(r);
                if (row == null) continue;
                String roll = rollText(row.getCell(0), ev);
                String name = text(row.getCell(1), ev).trim();
                boolean anyMark = false;
                for (int c : colToCo.keySet()) if (value(row.getCell(c), ev) != null) { anyMark = true; break; }
                if (roll.isEmpty() && name.isEmpty() && !anyMark) continue; // empty row
                if (roll.isEmpty()) {
                    errors.add("Row " + (r + 1) + ": Roll No is missing.");
                    continue;
                }
                if (!seenRoll.add(roll.toLowerCase(Locale.ROOT))) {
                    errors.add("Row " + (r + 1) + ": duplicate Roll No '" + roll + "'.");
                    continue;
                }
                if (seenRoll.size() > MAX_STUDENTS) {
                    errors.add("More than " + MAX_STUDENTS + " students in one sheet is not supported.");
                    break;
                }
                students.add(roll);
                for (Map.Entry<Integer, Integer> e : colToCo.entrySet()) {
                    int c = e.getKey();
                    double max = colMax.get(c);
                    Object v = value(row.getCell(c), ev);
                    MarkEntry me = new MarkEntry();
                    me.setCourse(course);
                    me.setAssessment(assessment);
                    me.setRollNo(roll);
                    me.setStudentName(name.isEmpty() ? null : name);
                    me.setCoNumber(e.getValue());
                    me.setMaxMarks(max);
                    me.setUploadedAt(now);
                    if (v == null || (v instanceof String s && s.trim().equalsIgnoreCase("AB"))
                            || (v instanceof String s2 && s2.trim().equalsIgnoreCase("ABSENT"))) {
                        me.setAbsent(true);
                        me.setMarksObtained(0.0);
                        absentCells++;
                    } else if (v instanceof Double d) {
                        if (d < 0 || d > max + 1e-9) {
                            errors.add(ref(r, c) + ": marks " + trim(d) + " must be between 0 and " + trim(max) + ".");
                            continue;
                        }
                        me.setAbsent(false);
                        me.setMarksObtained(d);
                    } else {
                        errors.add(ref(r, c) + ": '" + v + "' is not a number (use AB for absent).");
                        continue;
                    }
                    entries.add(me);
                }
            }
            if (students.isEmpty() && errors.isEmpty()) errors.add("No student rows found below row 2.");
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            return fail(assessment, "Could not read the file as an Excel workbook: " + e.getMessage());
        }

        if (!errors.isEmpty()) {
            if (errors.size() >= MAX_ERRORS) errors.add("... more errors not shown. Fix the above and upload again.");
            return new UploadResultDto(false, assessment, 0, 0, 0, false, errors);
        }

        int removed = marks.deleteForAssessment(courseId, assessment);
        marks.saveAll(entries);
        return new UploadResultDto(true, assessment, students.size(), assessedCos.size(), absentCells, removed > 0, List.of());
    }

    private static UploadResultDto fail(String assessment, String msg) {
        return new UploadResultDto(false, assessment, 0, 0, 0, false, List.of(msg));
    }

    // ------------------------------------------------------------------ summary / delete

    @Transactional(readOnly = true)
    public List<AssessmentSummaryDto> summary(Long courseId) {
        courseService.requireCourse(courseId);
        Map<String, Set<String>> students = new TreeMap<>();
        Map<String, Set<Integer>> cos = new HashMap<>();
        Map<String, Integer> absent = new HashMap<>();
        Map<String, LocalDateTime> at = new HashMap<>();
        for (MarkEntry m : marks.findByCourseId(courseId)) {
            students.computeIfAbsent(m.getAssessment(), k -> new HashSet<>()).add(m.getRollNo());
            cos.computeIfAbsent(m.getAssessment(), k -> new HashSet<>()).add(m.getCoNumber());
            if (m.isAbsent()) absent.merge(m.getAssessment(), 1, Integer::sum);
            at.put(m.getAssessment(), m.getUploadedAt());
        }
        List<AssessmentSummaryDto> out = new ArrayList<>();
        for (String a : ASSESSMENTS) {
            if (!students.containsKey(a)) continue;
            out.add(new AssessmentSummaryDto(a, students.get(a).size(), cos.get(a).size(),
                    absent.getOrDefault(a, 0), at.get(a)));
        }
        return out;
    }

    @Transactional
    public void delete(Long courseId, String assessmentRaw) {
        courseService.requireCourse(courseId);
        marks.deleteForAssessment(courseId, normaliseAssessment(assessmentRaw));
    }

    // ------------------------------------------------------------------ cell helpers

    private static String ref(int rowIdx, int colIdx) {
        return org.apache.poi.ss.util.CellReference.convertNumToColString(colIdx) + (rowIdx + 1);
    }

    private static String trim(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    /** null = blank; Double = numeric; String = text. */
    private static Object value(Cell cell, FormulaEvaluator ev) {
        if (cell == null) return null;
        CellType t = cell.getCellType();
        if (t == CellType.FORMULA) {
            CellValue cv = ev.evaluate(cell);
            if (cv == null) return null;
            return switch (cv.getCellType()) {
                case NUMERIC -> cv.getNumberValue();
                case STRING -> cv.getStringValue().isBlank() ? null : cv.getStringValue();
                case BOOLEAN -> String.valueOf(cv.getBooleanValue());
                default -> null;
            };
        }
        return switch (t) {
            case NUMERIC -> cell.getNumericCellValue();
            case STRING -> cell.getStringCellValue().isBlank() ? null : cell.getStringCellValue();
            case BOOLEAN -> String.valueOf(cell.getBooleanCellValue());
            default -> null;
        };
    }

    private static String text(Cell cell, FormulaEvaluator ev) {
        Object v = value(cell, ev);
        if (v == null) return "";
        if (v instanceof Double d) return trim(d);
        return v.toString().trim();
    }

    private static String rollText(Cell cell, FormulaEvaluator ev) {
        return text(cell, ev);
    }
}
