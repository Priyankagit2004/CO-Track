package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import com.cummins.cotrack.web.ApiException;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddressList;
import org.apache.poi.xssf.usermodel.XSSFDataValidationHelper;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class MappingService {
    public static final Set<String> ROLES = Set.of("FACULTY", "COORDINATOR", "HOD");
    private static final Pattern CO_PATTERN = Pattern.compile("(?i)\\bCO\\s*0*(\\d+)\\b");
    private static final Pattern PO_PATTERN = Pattern.compile("(?i)\\bPO\\s*0*(\\d+)\\b");

    private final CourseService courseService;
    private final CourseOutcomeRepository outcomes;
    private final ProgramOutcomeRepository posRepo;
    private final MappingRepository mappings;
    private final SuggestionEngine engine;

    public MappingService(CourseService courseService, CourseOutcomeRepository outcomes,
                          ProgramOutcomeRepository posRepo, MappingRepository mappings, SuggestionEngine engine) {
        this.courseService = courseService;
        this.outcomes = outcomes;
        this.posRepo = posRepo;
        this.mappings = mappings;
        this.engine = engine;
    }

    public static String actor(String name, String role) {
        if (name == null || name.isBlank())
            throw ApiException.forbidden("Enter your name and role (top bar) before editing or approving.");
        String r = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
        if (!ROLES.contains(r))
            throw ApiException.forbidden("Only Faculty, Coordinator or HOD can edit or approve mappings.");
        return name.trim() + " (" + r + ")";
    }

    @Transactional(readOnly = true)
    public MappingMatrixDto matrix(Long courseId) {
        Course course = courseService.requireCourse(courseId);
        List<ProgramOutcome> pos = posRepo.findAllByOrderByNumberAsc();
        List<CourseOutcome> cos = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        Map<String, CoPoMapping> byKey = new HashMap<>();
        for (CoPoMapping m : mappings.findAllForCourse(courseId))
            byKey.put(m.getOutcome().getId() + ":" + m.getPo().getCode(), m);

        int approved = 0, pending = 0;
        List<MappingRowDto> rows = new ArrayList<>();
        for (CourseOutcome co : cos) {
            List<MappingCellDto> cells = new ArrayList<>();
            for (ProgramOutcome po : pos) {
                CoPoMapping m = byKey.get(co.getId() + ":" + po.getCode());
                if (m == null) {
                    cells.add(emptyCell(po.getCode()));
                } else {
                    if (m.getStatus() == MappingStatus.APPROVED) approved++;
                    else pending++;
                    cells.add(cell(m));
                }
            }
            rows.add(new MappingRowDto(co.getId(), co.getCoNumber(), co.getDescription(),
                    courseService.resolveBloomLevels(co), co.isPlaceholder(), cells));
        }
        return new MappingMatrixDto(CourseService.toDto(course), pos.stream().map(CourseService::toDto).toList(),
                rows, approved, pending);
    }

    @Transactional
    public SuggestResultDto suggest(Long courseId) {
        Course course = courseService.requireCourse(courseId);
        Map<Integer, ProgramOutcome> poByNo = new HashMap<>();
        posRepo.findAll().forEach(p -> poByNo.put(p.getNumber(), p));

        int created = 0, updated = 0, removed = 0, skippedApproved = 0, skippedEdited = 0;
        List<CourseOutcome> cos = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        Map<Long, Map<Long, CoPoMapping>> byCo = new HashMap<>();
        for (CoPoMapping m : mappings.findAllForCourse(courseId))
            byCo.computeIfAbsent(m.getOutcome().getId(), k -> new HashMap<>()).put(m.getPo().getId(), m);

        for (CourseOutcome co : cos) {
            Map<Long, CoPoMapping> rowMap = byCo.getOrDefault(co.getId(), new HashMap<>());
            Set<Long> proposed = new HashSet<>();
            for (SuggestionEngine.Suggestion s : engine.suggest(co.getDescription(), course.getCourseType())) {
                ProgramOutcome po = poByNo.get(s.poNumber());
                if (po == null) continue;
                proposed.add(po.getId());
                CoPoMapping m = rowMap.get(po.getId());
                if (m == null) {
                    m = new CoPoMapping();
                    m.setOutcome(co);
                    m.setPo(po);
                    created++;
                } else if (m.getStatus() == MappingStatus.APPROVED) {
                    skippedApproved++;
                    continue;
                } else if (m.isUserEdited()) {
                    skippedEdited++;
                    continue;
                } else {
                    updated++;
                }
                m.setStrength(s.strength());
                m.setConfidence(s.confidence());
                m.setJustification(s.justification());
                m.setStatus(MappingStatus.SUGGESTED);
                m.setUpdatedAt(LocalDateTime.now());
                mappings.save(m);
            }
            for (CoPoMapping m : rowMap.values()) {
                if (!proposed.contains(m.getPo().getId())
                        && m.getStatus() != MappingStatus.APPROVED && !m.isUserEdited()) {
                    mappings.delete(m);
                    removed++;
                }
            }
        }
        flushMappings();
        return new SuggestResultDto(created, updated, removed, skippedApproved, skippedEdited);
    }

    @Transactional
    public MappingCellDto update(MappingUpdateRequest req) {
        if (req.outcomeId() == null || req.po() == null)
            throw ApiException.badRequest("outcomeId and po are required.");
        CourseOutcome co = outcomes.findById(req.outcomeId())
                .orElseThrow(() -> ApiException.notFound("CO not found"));
        ProgramOutcome po = posRepo.findByCode(req.po().trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> ApiException.badRequest("Unknown program outcome " + req.po() + " (valid: PO1-PO11)."));

        CoPoMapping m = mappings.findByOutcomeIdAndPoId(co.getId(), po.getId()).orElse(null);
        requireRevision(m, req.mappingId(), req.version());
        int strength = req.strength() != null ? req.strength() : (m != null ? m.getStrength() : 0);
        if (strength < 0 || strength > 3) throw ApiException.badRequest("Strength must be 0, 1, 2 or 3.");
        String just = req.justification() != null ? req.justification().trim()
                : (m != null ? m.getJustification() : null);
        if (just != null && just.length() > 1500) throw ApiException.badRequest("Justification is too long (max 1500).");

        if (m == null) {
            if (strength == 0)
                return emptyCell(po.getCode());
            m = new CoPoMapping();
            m.setOutcome(co);
            m.setPo(po);
        } else if (m.getStrength() == strength && Objects.equals(emptyToNull(m.getJustification()), emptyToNull(just))) {
            return cell(m);
        }
        m.setStrength(strength);
        m.setJustification(just);
        m.setUserEdited(true);
        m.setStatus(MappingStatus.SUGGESTED);
        m.setApprovedBy(null);
        m.setApprovedAt(null);
        m.setUpdatedAt(LocalDateTime.now());
        return saveCell(m);
    }

    @Transactional
    public MappingCellDto declineSuggestion(MappingActionRequest req) {
        CoPoMapping m = loadRevision(req.mappingId(), req.version());
        String poCode = m.getPo().getCode();
        mappings.delete(m);
        flushMappings();
        return emptyCell(poCode);
    }

    @Transactional
    public MappingCellDto move(MappingMoveRequest req) {
        CoPoMapping m = loadRevision(req.mappingId(), req.version());
        if (req.targetPo() == null || req.targetPo().isBlank()) throw ApiException.badRequest("Select a target PO.");
        ProgramOutcome po = posRepo.findByCode(req.targetPo().trim().toUpperCase(Locale.ROOT))
                .orElseThrow(() -> ApiException.badRequest("Unknown target program outcome."));
        if (m.getPo().getId().equals(po.getId())) return cell(m);
        if (mappings.findByOutcomeIdAndPoId(m.getOutcome().getId(), po.getId()).isPresent()) throw changed();
        m.setPo(po);
        m.setConfidence(null);
        m.setStatus(MappingStatus.SUGGESTED);
        m.setApprovedBy(null);
        m.setApprovedAt(null);
        m.setUserEdited(true);
        m.setUpdatedAt(LocalDateTime.now());
        return saveCell(m);
    }

    @Transactional
    public MappingCellDto approve(Long mappingId, Long version, String approver) {
        CoPoMapping m = loadRevision(mappingId, version);
        if (m.getStrength() <= 0) throw ApiException.badRequest("Set a strength above zero before approving.");
        approveOne(m, approver);
        return saveCell(m);
    }

    @Transactional
    public int approveAll(Long courseId, MappingBulkApprovalRequest req, String approver) {
        courseService.requireCourse(courseId);
        if (req == null || req.mappings() == null) throw ApiException.badRequest("Provide the mapping revisions to approve.");
        List<CoPoMapping> pending = mappings.findAllForCourse(courseId).stream()
                .filter(m -> m.getStrength() > 0 && m.getStatus() != MappingStatus.APPROVED).toList();
        Set<MappingRevision> current = new HashSet<>();
        pending.forEach(m -> current.add(new MappingRevision(m.getId(), m.getVersion())));
        if (req.mappings().size() != current.size() || !current.equals(new HashSet<>(req.mappings()))) throw changed();
        pending.forEach(m -> approveOne(m, approver));
        flushMappings();
        return pending.size();
    }

    @Transactional
    public MappingUploadResultDto uploadMappingFile(Long courseId, MultipartFile file, String actor) {
        Course course = courseService.requireCourse(courseId);
        if (file == null || file.isEmpty()) {
            throw ApiException.badRequest("Please choose an Excel (.xlsx) or Word (.docx) file to upload.");
        }
        String name = Objects.toString(file.getOriginalFilename(), "").toLowerCase(Locale.ROOT);
        List<List<String>> rows = new ArrayList<>();
        try (InputStream in = file.getInputStream()) {
            if (name.endsWith(".xlsx")) {
                rows.addAll(readXlsxRows(in));
            } else if (name.endsWith(".docx")) {
                rows.addAll(readDocxRows(in));
            } else {
                throw ApiException.badRequest("Unsupported file type. Upload a .xlsx or .docx file.");
            }
        } catch (IOException e) {
            throw ApiException.badRequest("Could not read uploaded file: " + e.getMessage());
        }

        Map<Integer, CourseOutcome> coByNum = new HashMap<>();
        for (CourseOutcome co : outcomes.findByCourseIdOrderByCoNumberAsc(courseId)) {
            coByNum.put(co.getCoNumber(), co);
        }
        Map<Integer, ProgramOutcome> poByNum = new HashMap<>();
        for (ProgramOutcome po : posRepo.findAllByOrderByNumberAsc()) {
            poByNum.put(po.getNumber(), po);
        }

        int imported = 0, updated = 0, bloomUpdated = 0;
        List<String> errors = new ArrayList<>();

        for (int idx = 0; idx < rows.size(); idx++) {
            List<String> row = rows.get(idx);
            if (row.isEmpty() || row.stream().allMatch(String::isBlank)) continue;

            Matcher coMatcher = CO_PATTERN.matcher(row.get(0));
            if (!coMatcher.find()) continue;

            int coNum = Integer.parseInt(coMatcher.group(1));
            CourseOutcome co = coByNum.get(coNum);
            if (co == null) {
                errors.add("Row " + (idx + 1) + ": CO" + coNum + " does not exist in this course.");
                continue;
            }

            if (row.size() >= 2 && looksLikeBloomSpec(row.get(1))) {
                List<Integer> blooms = CourseService.parseBloomCsv(row.get(1));
                if (!blooms.isEmpty()) {
                    co.setBloomLevels(CourseService.formatBloomCsv(blooms));
                    outcomes.save(co);
                    bloomUpdated++;
                }
            }

            // Row format A: [CO1, PO2, (optional Strength), (optional Justification)]
            if (row.size() >= 2 && PO_PATTERN.matcher(row.get(1)).find()) {
                Matcher poMatcher = PO_PATTERN.matcher(row.get(1));
                poMatcher.find();
                int poNum = Integer.parseInt(poMatcher.group(1));
                ProgramOutcome po = poByNum.get(poNum);
                if (po == null || poNum > 11) {
                    errors.add("Row " + (idx + 1) + ": Invalid PO" + poNum + " (only PO1-PO11 supported).");
                    continue;
                }

                String col3 = row.size() >= 3 ? row.get(2).trim() : "";
                Integer parsed = parseStrength(col3);
                int strength;
                String just;

                if (parsed != null) {
                    strength = parsed;
                    just = row.size() >= 4 && !row.get(3).isBlank()
                            ? row.get(3).trim()
                            : inferJustification(co, course.getCourseType(), poNum, "Imported from mapping file");
                } else {
                    // Strength column is missing or blank; infer from SuggestionEngine (default 2)
                    strength = inferStrength(co, course.getCourseType(), poNum);
                    String rawJust = !col3.isEmpty() ? col3 : (row.size() >= 4 ? row.get(3).trim() : "");
                    just = !rawJust.isEmpty()
                            ? rawJust
                            : inferJustification(co, course.getCourseType(), poNum, "Imported from mapping file (strength inferred)");
                }

                if (upsertUploadedMapping(co, po, strength, just)) {
                    imported++;
                } else {
                    updated++;
                }
            } else {
                // Row format B: Matrix row [CO1, (optional bloom), PO1..PO11 strengths or checkmarks...]
                int startCol = (row.size() >= 2 && looksLikeBloomSpec(row.get(1))) ? 2 : 1;
                int poIdx = 1;
                for (int c = startCol; c < row.size() && poIdx <= 11; c++, poIdx++) {
                    String val = row.get(c).trim();
                    if (val.isEmpty() || val.equals("-") || val.equalsIgnoreCase("NA")) continue;
                    Integer parsed = parseStrength(val);
                    int strength;
                    if (parsed != null) {
                        strength = parsed;
                    } else if (isPresenceMark(val)) {
                        strength = inferStrength(co, course.getCourseType(), poIdx);
                    } else {
                        errors.add("Row " + (idx + 1) + " PO" + poIdx + ": Invalid strength '" + val + "'.");
                        continue;
                    }
                    ProgramOutcome po = poByNum.get(poIdx);
                    if (po != null) {
                        String just = inferJustification(co, course.getCourseType(), poIdx, "Imported from matrix file");
                        if (upsertUploadedMapping(co, po, strength, just)) {
                            imported++;
                        } else {
                            updated++;
                        }
                    }
                }
            }
        }

        flushMappings();
        return new MappingUploadResultDto(errors.isEmpty(), imported, updated, bloomUpdated, errors);
    }

    @Transactional(readOnly = true)
    public byte[] buildExcelTemplate(Long courseId) {
        Course course = courseService.requireCourse(courseId);
        List<CourseOutcome> cos = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        List<ProgramOutcome> pos = posRepo.findAllByOrderByNumberAsc();

        try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFSheet ws = wb.createSheet("CO-PO Mapping");

            CellStyle titleStyle = wb.createCellStyle();
            Font titleFont = wb.createFont();
            titleFont.setBold(true);
            titleFont.setFontHeightInPoints((short) 13);
            titleStyle.setFont(titleFont);

            CellStyle headerStyle = wb.createCellStyle();
            Font headerFont = wb.createFont();
            headerFont.setBold(true);
            headerFont.setColor(IndexedColors.WHITE.getIndex());
            headerStyle.setFont(headerFont);
            headerStyle.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
            headerStyle.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            Row titleRow = ws.createRow(0);
            titleRow.createCell(0).setCellValue("CO-PO Mapping Template - " + course.getCode() + " " + course.getName());
            titleRow.getCell(0).setCellStyle(titleStyle);

            Row noteRow = ws.createRow(1);
            noteRow.createCell(0).setCellValue("Strength (1, 2, or 3) and Justification are optional. Leave Strength blank to infer automatically.");

            Row header = ws.createRow(3);
            String[] cols = {"CO", "PO", "Strength (Optional)", "Justification (Optional)"};
            for (int i = 0; i < cols.length; i++) {
                Cell c = header.createCell(i);
                c.setCellValue(cols[i]);
                c.setCellStyle(headerStyle);
            }

            int r = 4;
            for (CourseOutcome co : cos) {
                Row row = ws.createRow(r++);
                row.createCell(0).setCellValue("CO" + co.getCoNumber());
                row.createCell(1).setCellValue("");
                row.createCell(2).setCellValue("");
                row.createCell(3).setCellValue("");
            }

            DataValidationHelper dvHelper = new XSSFDataValidationHelper(ws);
            DataValidation poDv = dvHelper.createValidation(
                    dvHelper.createExplicitListConstraint(new String[]{"PO1","PO2","PO3","PO4","PO5","PO6","PO7","PO8","PO9","PO10","PO11"}),
                    new CellRangeAddressList(4, 29, 1, 1));
            ws.addValidationData(poDv);

            DataValidation strDv = dvHelper.createValidation(
                    dvHelper.createExplicitListConstraint(new String[]{"1", "2", "3"}),
                    new CellRangeAddressList(4, 29, 2, 2));
            ws.addValidationData(strDv);

            ws.setColumnWidth(0, 12 * 256);
            ws.setColumnWidth(1, 12 * 256);
            ws.setColumnWidth(2, 22 * 256);
            ws.setColumnWidth(3, 55 * 256);

            Sheet ref = wb.createSheet("Course & PO Reference");
            Row refHeader = ref.createRow(0);
            refHeader.createCell(0).setCellValue("Code");
            refHeader.createCell(1).setCellValue("Description");
            refHeader.getCell(0).setCellStyle(headerStyle);
            refHeader.getCell(1).setCellStyle(headerStyle);

            int rr = 1;
            for (CourseOutcome co : cos) {
                Row row = ref.createRow(rr++);
                row.createCell(0).setCellValue("CO" + co.getCoNumber());
                row.createCell(1).setCellValue(co.getDescription());
            }
            rr++;
            for (ProgramOutcome po : pos) {
                Row row = ref.createRow(rr++);
                row.createCell(0).setCellValue(po.getCode());
                row.createCell(1).setCellValue(po.getTitle());
            }
            ref.setColumnWidth(0, 14 * 256);
            ref.setColumnWidth(1, 80 * 256);

            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw ApiException.badRequest("Could not generate Excel template: " + e.getMessage());
        }
    }

    @Transactional(readOnly = true)
    public byte[] buildWordTemplate(Long courseId) {
        Course course = courseService.requireCourse(courseId);
        List<CourseOutcome> cos = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);

        try (XWPFDocument doc = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph title = doc.createParagraph();
            XWPFRun tr = title.createRun();
            tr.setBold(true);
            tr.setFontSize(14);
            tr.setText("CO-PO Mapping Template - " + course.getCode() + " " + course.getName());

            XWPFParagraph note = doc.createParagraph();
            XWPFRun nr = note.createRun();
            nr.setFontSize(10);
            nr.setText("Fill in PO (PO1-PO11). Strength (1, 2, or 3) and Justification are optional; leave Strength blank to infer automatically.");

            XWPFTable table = doc.createTable(cos.size() + 1, 4);
            String[] headers = {"CO", "PO", "Strength (Optional)", "Justification (Optional)"};
            for (int c = 0; c < headers.length; c++) {
                table.getRow(0).getCell(c).setText(headers[c]);
            }
            for (int i = 0; i < cos.size(); i++) {
                XWPFTableRow row = table.getRow(i + 1);
                row.getCell(0).setText("CO" + cos.get(i).getCoNumber());
                row.getCell(1).setText("");
                row.getCell(2).setText("");
                row.getCell(3).setText("");
            }

            doc.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw ApiException.badRequest("Could not generate Word template: " + e.getMessage());
        }
    }

    private int inferStrength(CourseOutcome co, String courseType, int poNum) {
        return engine.suggest(co.getDescription(), courseType).stream()
                .filter(s -> s.poNumber() == poNum)
                .mapToInt(SuggestionEngine.Suggestion::strength)
                .findFirst()
                .orElse(2);
    }

    private String inferJustification(CourseOutcome co, String courseType, int poNum, String fallback) {
        return engine.suggest(co.getDescription(), courseType).stream()
                .filter(s -> s.poNumber() == poNum)
                .map(SuggestionEngine.Suggestion::justification)
                .findFirst()
                .orElse(fallback);
    }

    private static boolean isPresenceMark(String s) {
        String t = s.trim().toLowerCase(Locale.ROOT);
        return t.equals("x") || t.equals("yes") || t.equals("y") || t.equals("✓") || t.equals("✔") || t.equals("mapped");
    }

    private boolean upsertUploadedMapping(CourseOutcome co, ProgramOutcome po, int strength, String justification) {
        CoPoMapping m = mappings.findByOutcomeIdAndPoId(co.getId(), po.getId()).orElse(null);
        boolean isNew = (m == null);
        if (m == null) {
            m = new CoPoMapping();
            m.setOutcome(co);
            m.setPo(po);
        }
        m.setStrength(strength);
        m.setJustification(justification == null || justification.isBlank() ? "Uploaded mapping" : justification);
        m.setUserEdited(true);
        m.setStatus(MappingStatus.SUGGESTED);
        m.setApprovedBy(null);
        m.setApprovedAt(null);
        m.setUpdatedAt(LocalDateTime.now());
        mappings.save(m);
        return isNew;
    }

    private static boolean looksLikeBloomSpec(String text) {
        if (text == null || text.isBlank()) return false;
        String t = text.trim();
        return t.matches("(?i)^(?:L|BT)?[1-6](?:\\s*[,;/]\\s*(?:L|BT)?[1-6])*$");
    }

    private static Integer parseStrength(String s) {
        if (s == null || s.isBlank()) return null;
        String t = s.trim().toLowerCase(Locale.ROOT);
        return switch (t) {
            case "0", "none", "no" -> 0;
            case "1", "low", "weak", "slight" -> 1;
            case "2", "medium", "med", "moderate" -> 2;
            case "3", "high", "strong" -> 3;
            default -> null;
        };
    }

    private static List<List<String>> readXlsxRows(InputStream in) throws IOException {
        List<List<String>> out = new ArrayList<>();
        DataFormatter formatter = new DataFormatter();
        try (Workbook wb = new XSSFWorkbook(in)) {
            Sheet sheet = wb.getNumberOfSheets() > 0 ? wb.getSheetAt(0) : null;
            if (sheet == null) return out;
            for (Row r : sheet) {
                List<String> cells = new ArrayList<>();
                for (int c = 0; c < r.getLastCellNum(); c++) {
                    Cell cell = r.getCell(c);
                    cells.add(cell == null ? "" : formatter.formatCellValue(cell).trim());
                }
                out.add(cells);
            }
        }
        return out;
    }

    private static List<List<String>> readDocxRows(InputStream in) throws IOException {
        List<List<String>> out = new ArrayList<>();
        try (XWPFDocument doc = new XWPFDocument(in)) {
            for (XWPFTable table : doc.getTables()) {
                for (XWPFTableRow row : table.getRows()) {
                    List<String> cells = new ArrayList<>();
                    for (XWPFTableCell cell : row.getTableCells()) {
                        cells.add(cell.getText().trim());
                    }
                    out.add(cells);
                }
            }
        }
        return out;
    }

    private CoPoMapping loadRevision(Long mappingId, Long version) {
        if (mappingId == null) throw ApiException.badRequest("Choose a mapping.");
        CoPoMapping m = mappings.findById(mappingId).orElseThrow(MappingService::changed);
        requireRevision(m, mappingId, version);
        return m;
    }

    private static void requireRevision(CoPoMapping m, Long mappingId, Long version) {
        if (m == null) {
            if (mappingId != null || version != null) throw changed();
        } else if (version == null || !Objects.equals(mappingId, m.getId()) ||
                !Objects.equals(version, m.getVersion())) {
            throw changed();
        }
    }

    private static ApiException changed() {
        return new ApiException(HttpStatus.CONFLICT,
                "This mapping changed after you opened it. Review the latest version before trying again.");
    }

    private MappingCellDto saveCell(CoPoMapping m) {
        try { return cell(mappings.saveAndFlush(m)); }
        catch (OptimisticLockingFailureException | DataIntegrityViolationException e) { throw changed(); }
    }

    private void flushMappings() {
        try { mappings.flush(); }
        catch (OptimisticLockingFailureException | DataIntegrityViolationException e) { throw changed(); }
    }

    private void approveOne(CoPoMapping m, String approver) {
        if (m.getStatus() == MappingStatus.APPROVED) return;
        m.setStatus(MappingStatus.APPROVED);
        m.setApprovedBy(approver);
        m.setApprovedAt(LocalDateTime.now());
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static MappingCellDto emptyCell(String po) {
        return new MappingCellDto(null, po, 0, null, null, null, null, null, false, null);
    }

    private static MappingCellDto cell(CoPoMapping m) {
        return new MappingCellDto(m.getId(), m.getPo().getCode(), m.getStrength(), m.getConfidence(),
                m.getJustification(), m.getStatus().name(), m.getApprovedBy(), m.getApprovedAt(), m.isUserEdited(), m.getVersion());
    }
}