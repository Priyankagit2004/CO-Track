package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import com.cummins.cotrack.web.ApiException;
import org.apache.poi.ss.usermodel.*;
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
    public static final List<String> ASSESSMENTS = List.of("T1", "T2", "ISE", "ESE", "PR_OR");
    private static final Pattern CO_HEADER = Pattern.compile("^CO\\s*(\\d+)$", Pattern.CASE_INSENSITIVE);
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

    /** Total marks available for an assessment component of this course (used to suggest per-question maximums). */
    private double componentTotal(Course c, String assessment) {
        return switch (assessment) {
            case "T1", "T2" -> c.getIseMarks() / 2.0;
            case "ISE" -> c.getIseMarks();
            case "ESE" -> c.getEseMarks();
            case "PR_OR" -> c.getPrOrMarks();
            default -> 0;
        };
    }

    public List<String> available(Long courseId) {
        var c=courseService.requireCourse(courseId);
        return ASSESSMENTS.stream().filter(a->componentTotal(c,a)>0).toList();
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
        double perCo = cos.isEmpty() ? 0 : Math.round(componentTotal(course, assessment) / cos.size() * 100.0) / 100.0;

        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet sh = wb.createSheet("Marks");

            Font boldWhite = wb.createFont();
            boldWhite.setBold(true);
            boldWhite.setColor(IndexedColors.WHITE.getIndex());
            CellStyle headStyle = wb.createCellStyle();
            headStyle.setFont(boldWhite);
            headStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            headStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            headStyle.setAlignment(HorizontalAlignment.CENTER);

            Font boldDark = wb.createFont();
            boldDark.setBold(true);

            CellStyle coMapStyle = wb.createCellStyle();
            coMapStyle.setFont(boldDark);
            coMapStyle.setFillForegroundColor(IndexedColors.PALE_BLUE.getIndex());
            coMapStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            coMapStyle.setAlignment(HorizontalAlignment.CENTER);

            CellStyle maxStyle = wb.createCellStyle();
            maxStyle.setFont(boldDark);
            maxStyle.setFillForegroundColor(IndexedColors.LIGHT_YELLOW.getIndex());
            maxStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            maxStyle.setAlignment(HorizontalAlignment.CENTER);

            // Row 1 (index 0): CO mapping per question (e.g., CO1, CO2...)
            Row rCo = sh.createRow(0);
            Cell a1 = rCo.createCell(0);
            a1.setCellValue("CO_MAP");
            a1.setCellStyle(coMapStyle);
            rCo.createCell(1).setCellStyle(coMapStyle);

            // Row 2 (index 1): MAX_MARKS per question
            Row rMax = sh.createRow(1);
            Cell a2 = rMax.createCell(0);
            a2.setCellValue("MAX_MARKS");
            a2.setCellStyle(maxStyle);
            rMax.createCell(1).setCellStyle(maxStyle);

            // Row 3 (index 2): Headers (Roll No, Student Name, Q1, Q2...)
            Row rHead = sh.createRow(2);
            String[] fixed = {"Roll No", "Student Name"};
            for (int i = 0; i < 2; i++) {
                Cell c = rHead.createCell(i);
                c.setCellValue(fixed[i]);
                c.setCellStyle(headStyle);
            }

            // Default one question per CO (users can insert/rename columns like Q1a, Q1b, Q2a and tag their CO in Row 1)
            for (int i = 0; i < cos.size(); i++) {
                int col = 2 + i;
                Cell coCell = rCo.createCell(col);
                coCell.setCellValue("CO" + cos.get(i).getCoNumber());
                coCell.setCellStyle(coMapStyle);

                Cell maxCell = rMax.createCell(col);
                maxCell.setCellValue(perCo);
                maxCell.setCellStyle(maxStyle);

                Cell hCell = rHead.createCell(col);
                hCell.setCellValue("Q" + (i + 1));
                hCell.setCellStyle(headStyle);
            }

            sh.setColumnWidth(0, 16 * 256);
            sh.setColumnWidth(1, 32 * 256);
            for (int i = 0; i < cos.size(); i++) sh.setColumnWidth(2 + i, 12 * 256);
            sh.createFreezePane(2, 3);

            Sheet help = wb.createSheet("Instructions");
            String[] lines = {
                    "CO-Track Question-Wise Marks Template - " + course.getCode() + " " + course.getName(),
                    "Assessment component: " + assessment,
                    "",
                    "1. Row 1 (CO_MAP): Enter which CO each question assesses (e.g., CO1, CO2, CO3). Multiple questions can map to the same CO.",
                    "2. Row 2 (MAX_MARKS): Enter the maximum marks for each question (yellow cells). Leave empty if a question is unused.",
                    "3. Row 3 (Headers): Must start with 'Roll No' and 'Student Name', followed by question labels (e.g., Q1a, Q1b, Q2, Q3...).",
                    "4. Student rows start at Row 4. Roll No must be unique.",
                    "5. Absent students: type AB or Absent, or leave blank. If all questions for a CO are AB/blank, the student is marked Absent (0) for that CO.",
                    "   If a student attempted at least one question for a CO, blank/AB on other sub-questions of that CO counts as 0.",
                    "6. Marks per question must be between 0 and that question's MAX_MARKS.",
                    "7. Uploading again for the same course and assessment replaces the earlier upload."
            };
            for (int i = 0; i < lines.length; i++) help.createRow(i).createCell(0).setCellValue(lines[i]);
            help.setColumnWidth(0, 130 * 256);

            wb.write(out);
            return out.toByteArray();
        } catch (Exception e) {
            throw new ApiException(org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR,
                    "Could not build template: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ upload

    @Transactional
    public UploadResultDto upload(Long courseId, String assessmentRaw, MultipartFile file, String division, String actor) {
        Course course = courseService.requireCourse(courseId);
        String assessment = normaliseAssessment(assessmentRaw);
        requireComponent(course, assessment);
        if (file == null || file.isEmpty()) throw ApiException.badRequest("Choose an .xlsx or .csv file to upload.");
        String fn = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
        boolean csv=fn.endsWith(".csv");
        if (!csv && !fn.endsWith(".xlsx")) throw ApiException.badRequest("Only .xlsx and UTF-8 .csv are supported.");

        Set<Integer> courseCos = new HashSet<>();
        outcomes.findByCourseIdOrderByCoNumberAsc(courseId).forEach(o -> courseCos.add(o.getCoNumber()));

        List<String> errors = new ArrayList<>();
        List<MarkEntry> entries = new ArrayList<>();
        Set<String> students = new LinkedHashSet<>();
        int absentCells = 0;
        Set<Integer> assessedCos = new TreeSet<>();

        try (InputStream in = file.getInputStream(); Workbook wb = csv ? MarksCsv.read(in) : WorkbookFactory.create(in)) {
            Sheet sh = wb.getSheetAt(0);
            FormulaEvaluator ev = wb.getCreationHelper().createFormulaEvaluator();
            Row row0 = sh.getRow(0);
            Row row1 = sh.getRow(1);
            if (row0 == null || row1 == null) {
                return fail(assessment, "The sheet is missing required header rows. Use the downloaded template.");
            }

            String a1 = text(row0.getCell(0), ev).toUpperCase(Locale.ROOT);
            boolean isQuestionWise = a1.startsWith("CO");

            // Map each active column index -> CO number and question max marks
            Map<Integer, Integer> colToCo = new LinkedHashMap<>();
            Map<Integer, Double> colMax = new HashMap<>();
            Map<Integer, String> colLabel = new HashMap<>();
            int studentStartRow;

            if (isQuestionWise) {
                // Question-wise format:
                // Row 0 = CO_MAP (CO1, CO1, CO2...)
                // Row 1 = MAX_MARKS (5, 5, 10...)
                // Row 2 = Headers (Roll No, Student Name, Q1a, Q1b, Q2...)
                Row row2 = sh.getRow(2);
                if (row2 == null) {
                    return fail(assessment, "Row 3 must contain headers ('Roll No', 'Student Name', Q1, Q2...).");
                }
                if (!text(row1.getCell(0), ev).toUpperCase(Locale.ROOT).startsWith("MAX")) {
                    return fail(assessment, "Cell A2 must say MAX_MARKS in question-wise format.");
                }
                if (!text(row2.getCell(0), ev).toLowerCase(Locale.ROOT).replace(" ", "").startsWith("rollno")
                        || !text(row2.getCell(1), ev).toLowerCase(Locale.ROOT).replace(" ", "").startsWith("studentname")) {
                    return fail(assessment, "Row 3 must start with the headers 'Roll No' and 'Student Name'.");
                }
                studentStartRow = 3;

                int lastCol = Math.max(Math.max(row0.getLastCellNum(), row1.getLastCellNum()), Math.max(row2.getLastCellNum(), 2));
                for (int c = 2; c < lastCol; c++) {
                    String coTag = text(row0.getCell(c), ev).trim();
                    String qHeader = text(row2.getCell(c), ev).trim();
                    Object mv = value(row1.getCell(c), ev);

                    if (coTag.isEmpty() && qHeader.isEmpty() && mv == null) continue;
                    String label = qHeader.isEmpty() ? ref(2, c) : qHeader;

                    if (coTag.isEmpty()) {
                        errors.add("Cell " + ref(0, c) + ": missing CO mapping (e.g. CO1) above question '" + label + "'.");
                        continue;
                    }
                    Matcher m = CO_HEADER.matcher(coTag);
                    if (!m.matches()) {
                        errors.add("Cell " + ref(0, c) + ": '" + coTag + "' is not a valid CO (expected CO1, CO2, ...).");
                        continue;
                    }
                    int co = Integer.parseInt(m.group(1));
                    if (!courseCos.contains(co)) {
                        errors.add("Cell " + ref(0, c) + ": " + coTag + " does not exist for course " + course.getCode() + ".");
                        continue;
                    }
                    if (mv == null) continue; // question not assessed / unused
                    if (!(mv instanceof Double d) || !Double.isFinite(d) || d <= 0) {
                        errors.add("MAX_MARKS " + ref(1, c) + " for '" + label + "' must be a number greater than 0.");
                        continue;
                    }
                    colToCo.put(c, co);
                    colMax.put(c, d);
                    colLabel.put(c, label);
                    assessedCos.add(co);
                }
            } else {
                // Backward-compatible direct CO-wise format:
                // Row 0 = MAX_MARKS
                // Row 1 = Roll No, Student Name, CO1, CO2...
                if (!a1.startsWith("MAX")) {
                    return fail(assessment, "Cell A1 must say CO_MAP (question-wise) or MAX_MARKS (CO-wise). Use the downloaded template.");
                }
                if (!text(row1.getCell(0), ev).toLowerCase(Locale.ROOT).replace(" ", "").startsWith("rollno")
                        || !text(row1.getCell(1), ev).toLowerCase(Locale.ROOT).replace(" ", "").startsWith("studentname")) {
                    return fail(assessment, "Row 2 must start with the headers 'Roll No' and 'Student Name'.");
                }
                studentStartRow = 2;

                Set<Integer> seenCo = new HashSet<>();
                int lastCol = Math.max(row1.getLastCellNum(), 2);
                for (int c = 2; c < lastCol; c++) {
                    String h = text(row1.getCell(c), ev).trim();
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
                    Object mv = value(row0.getCell(c), ev);
                    if (mv == null) continue;
                    if (!(mv instanceof Double d) || !Double.isFinite(d) || d <= 0) {
                        errors.add("MAX_MARKS " + ref(0, c) + " must be a number greater than 0 (or empty if " + h + " is not assessed).");
                        continue;
                    }
                    colToCo.put(c, co);
                    colMax.put(c, d);
                    colLabel.put(c, h);
                    assessedCos.add(co);
                }
            }

            if (colToCo.isEmpty() && errors.isEmpty()) {
                errors.add("No question/CO column has a MAX_MARKS value. Fill in MAX_MARKS for at least one column.");
            }

            // Calculate total max marks per CO across all questions mapped to that CO
            Map<Integer, Double> coTotalMax = new LinkedHashMap<>();
            for (Map.Entry<Integer, Integer> e : colToCo.entrySet()) {
                int col = e.getKey();
                int co = e.getValue();
                coTotalMax.merge(co, colMax.get(col), Double::sum);
            }

            // Parse student rows & aggregate question marks into per-CO MarkEntry records
            LocalDateTime now = LocalDateTime.now();
            Set<String> seenRoll = new HashSet<>();
            int last = sh.getLastRowNum();
            for (int r = studentStartRow; r <= last && errors.size() < MAX_ERRORS; r++) {
                Row row = sh.getRow(r);
                if (row == null) continue;
                String roll = rollText(row.getCell(0), ev);
                String name = text(row.getCell(1), ev).trim();
                boolean anyMark = false;
                for (int c : colToCo.keySet()) {
                    if (value(row.getCell(c), ev) != null) {
                        anyMark = true;
                        break;
                    }
                }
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
                if(roll.length()>40 || name.length()>160) {
                    errors.add("Row " + (r+1) + ": roll number or student name is too long.");
                    continue;
                }
                students.add(roll);

                // Accumulate per-CO obtained marks and track whether student attempted at least one question for that CO
                Map<Integer, Double> coObtained = new LinkedHashMap<>();
                Map<Integer, Boolean> coPresent = new LinkedHashMap<>();
                for (int co : coTotalMax.keySet()) {
                    coObtained.put(co, 0.0);
                    coPresent.put(co, false);
                }

                for (Map.Entry<Integer, Integer> e : colToCo.entrySet()) {
                    int c = e.getKey();
                    int co = e.getValue();
                    double qMax = colMax.get(c);
                    Object v = value(row.getCell(c), ev);

                    if (v == null || (v instanceof String s && s.trim().equalsIgnoreCase("AB"))
                            || (v instanceof String s2 && s2.trim().equalsIgnoreCase("ABSENT"))) {
                        // Question skipped or absent -> contributes 0 marks; coPresent remains unchanged
                    } else if (v instanceof Double d) {
                        if (!Double.isFinite(d) || d < 0 || d > qMax + 1e-9) {
                            errors.add(ref(r, c) + " (" + colLabel.get(c) + "): marks " + trim(d)
                                    + " must be between 0 and " + trim(qMax) + ".");
                            continue;
                        }
                        coObtained.merge(co, d, Double::sum);
                        coPresent.put(co, true);
                    } else {
                        errors.add(ref(r, c) + " (" + colLabel.get(c) + "): '" + v + "' is not a number (use AB for absent).");
                    }
                }

                for (Map.Entry<Integer, Double> coEntry : coTotalMax.entrySet()) {
                    int co = coEntry.getKey();
                    double max = coEntry.getValue();
                    boolean present = coPresent.getOrDefault(co, false);
                    double obtained = present ? coObtained.getOrDefault(co, 0.0) : 0.0;

                    MarkEntry me = new MarkEntry();
                    me.setCourse(course);
                    me.setAssessment(assessment);
                    me.setRollNo(roll);
                    me.setStudentName(name.isEmpty() ? null : name);
                    me.setCoNumber(co);
                    me.setMaxMarks(max);
                    me.setMarksObtained(obtained);
                    me.setAbsent(!present);
                    me.setUploadedAt(now);
                    if (!present) absentCells++;
                    entries.add(me);
                }
            }
            if (students.isEmpty() && errors.isEmpty()) {
                errors.add("No student rows found below row " + studentStartRow + ".");
            }
        } catch (ApiException e) {
            throw e;
        } catch (Exception e) {
            return fail(assessment, "Could not read the file as an Excel workbook: " + e.getMessage());
        }

        if (!errors.isEmpty()) {
            if (errors.size() >= MAX_ERRORS) errors.add("... more errors not shown. Fix the above and upload again.");
            return new UploadResultDto(false, assessment, 0, 0, 0, false, errors);
        }

        entries.forEach(m -> {m.setDivision(division);m.setUploadedBy(actor);});
        int removed = marks.deleteForAssessment(courseId, assessment, division);
        marks.saveAll(entries);
        return new UploadResultDto(true, assessment, students.size(), assessedCos.size(), absentCells, removed > 0, List.of());
    }

    private static UploadResultDto fail(String assessment, String msg) {
        return new UploadResultDto(false, assessment, 0, 0, 0, false, List.of(msg));
    }

    // ------------------------------------------------------------------ summary / delete

    @Transactional(readOnly = true)
    public List<AssessmentSummaryDto> summary(Long courseId,String division) {
        courseService.requireCourse(courseId);
        Map<String, Set<String>> students = new TreeMap<>();
        Map<String, Set<Integer>> cos = new HashMap<>();
        Map<String, Integer> absent = new HashMap<>();
        Map<String, LocalDateTime> at = new HashMap<>();
        for (MarkEntry m : marks.findByCourseId(courseId)) {
            if(division!=null && !division.equals(m.getDivision())) continue;
            students.computeIfAbsent(m.getAssessment(), k -> new HashSet<>()).add(Objects.toString(m.getDivision(),"")+"|"+m.getRollNo());
            cos.computeIfAbsent(m.getAssessment(), k -> new HashSet<>()).add(m.getCoNumber());
            if (m.isAbsent()) absent.merge(m.getAssessment(), 1, Integer::sum);
            if(m.getUploadedAt()!=null) at.merge(m.getAssessment(),m.getUploadedAt(),(x,y)->x.isAfter(y)?x:y);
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
    public void delete(Long courseId, String assessmentRaw, String division) {
        courseService.requireCourse(courseId);
        marks.deleteForAssessment(courseId, normaliseAssessment(assessmentRaw), division);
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