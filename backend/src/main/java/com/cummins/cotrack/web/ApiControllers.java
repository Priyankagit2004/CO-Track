package com.cummins.cotrack.web;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.service.*;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class ApiControllers {
    private static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final CourseService courses;
    private final MappingService mappings;
    private final MarksService marks;
    private final AttainmentService attainment;
    private final ReportService reports;

    public ApiControllers(CourseService courses, MappingService mappings, MarksService marks,
                          AttainmentService attainment, ReportService reports) {
        this.courses = courses;
        this.mappings = mappings;
        this.marks = marks;
        this.attainment = attainment;
        this.reports = reports;
    }

    // ---------------------------------------------------------------- courses / POs

    @GetMapping("/program-outcomes")
    public List<PoDto> pos() {
        return courses.listPos();
    }

    @GetMapping("/courses")
    public List<CourseDto> courses() {
        return courses.listCourses();
    }

    @PostMapping("/courses")
    public CourseDetailDto createCourse(@RequestBody CreateCourseRequest req,
                                        @RequestHeader(value = "X-User", required = false) String user,
                                        @RequestHeader(value = "X-User-Role", required = false) String role) {
        MappingService.actor(user, role);
        return courses.createCourse(req);
    }

    @GetMapping("/courses/{id}")
    public CourseDetailDto course(@PathVariable Long id) {
        return courses.detail(id);
    }

    @DeleteMapping("/courses/{id}")
    public Map<String, String> deleteCourse(@PathVariable Long id,
                                            @RequestHeader(value = "X-User", required = false) String user,
                                            @RequestHeader(value = "X-User-Role", required = false) String role) {
        MappingService.actor(user, role);
        courses.deleteCourse(id);
        return Map.of("status", "deleted");
    }

    @PostMapping("/courses/{id}/outcomes")
    public OutcomeDto addOutcome(@PathVariable Long id, @RequestBody CreateOutcomeRequest req,
                                 @RequestHeader(value = "X-User", required = false) String user,
                                 @RequestHeader(value = "X-User-Role", required = false) String role) {
        MappingService.actor(user, role);
        return courses.addOutcome(id, req);
    }

    /** Edit any CO wording (official or auto-drafted). */
    @PutMapping("/outcomes/{id}")
    public OutcomeDto editPlaceholder(@PathVariable Long id, @RequestBody Map<String, String> body,
                                      @RequestHeader(value = "X-User", required = false) String user,
                                      @RequestHeader(value = "X-User-Role", required = false) String role) {
        MappingService.actor(user, role);
        return courses.replacePlaceholderText(id, body.get("description"));
    }

    @DeleteMapping("/courses/{courseId}/outcomes/{outcomeId}")
    public Map<String, String> deleteOutcome(@PathVariable Long courseId, @PathVariable Long outcomeId,
                                             @RequestHeader(value = "X-User", required = false) String user,
                                             @RequestHeader(value = "X-User-Role", required = false) String role) {
        MappingService.actor(user, role);
        courses.deleteOutcome(courseId, outcomeId);
        return Map.of("status", "deleted");
    }

    // ---------------------------------------------------------------- mapping

    @GetMapping("/courses/{id}/mappings")
    public MappingMatrixDto matrix(@PathVariable Long id) {
        return mappings.matrix(id);
    }

    @PostMapping("/courses/{id}/mappings/suggest")
    public SuggestResultDto suggest(@PathVariable Long id,
                                    @RequestHeader(value = "X-User", required = false) String user,
                                    @RequestHeader(value = "X-User-Role", required = false) String role) {
        MappingService.actor(user, role);
        return mappings.suggest(id);
    }

    @PutMapping("/mappings")
    public MappingCellDto update(@RequestBody MappingUpdateRequest req,
                                 @RequestHeader(value = "X-User", required = false) String user,
                                 @RequestHeader(value = "X-User-Role", required = false) String role) {
        MappingService.actor(user, role);
        return mappings.update(req);
    }

    @PostMapping("/mappings/{id}/approve")
    public MappingCellDto approve(@PathVariable Long id,
                                  @RequestHeader(value = "X-User", required = false) String user,
                                  @RequestHeader(value = "X-User-Role", required = false) String role) {
        return mappings.approve(id, MappingService.actor(user, role));
    }

    @PostMapping("/courses/{id}/mappings/approve-all")
    public Map<String, Integer> approveAll(@PathVariable Long id,
                                           @RequestHeader(value = "X-User", required = false) String user,
                                           @RequestHeader(value = "X-User-Role", required = false) String role) {
        return Map.of("approved", mappings.approveAll(id, MappingService.actor(user, role)));
    }

    // ---------------------------------------------------------------- marks

    @GetMapping("/courses/{id}/marks/template")
    public ResponseEntity<byte[]> template(@PathVariable Long id, @RequestParam String assessment) {
        byte[] data = marks.template(id, assessment);
        String code = courses.detail(id).course().code();
        return file(data, XLSX, code + "_" + MarksService.normaliseAssessment(assessment) + "_marks_template.xlsx");
    }

    @PostMapping(value = "/courses/{id}/marks", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public UploadResultDto upload(@PathVariable Long id, @RequestParam String assessment,
                                  @RequestParam("file") MultipartFile file) {
        return marks.upload(id, assessment, file);
    }

    @GetMapping("/courses/{id}/marks")
    public List<AssessmentSummaryDto> marksSummary(@PathVariable Long id) {
        return marks.summary(id);
    }

    @DeleteMapping("/courses/{id}/marks/{assessment}")
    public Map<String, String> deleteMarks(@PathVariable Long id, @PathVariable String assessment) {
        marks.delete(id, assessment);
        return Map.of("status", "deleted");
    }

    // ---------------------------------------------------------------- attainment

    @GetMapping("/courses/{id}/settings")
    public SettingsDto settings(@PathVariable Long id) {
        return courses.getSettings(id);
    }

    @PutMapping("/courses/{id}/settings")
    public SettingsDto updateSettings(@PathVariable Long id, @RequestBody SettingsDto req) {
        return courses.updateSettings(id, req);
    }

    @GetMapping("/courses/{id}/attainment")
    public AttainmentDto attainment(@PathVariable Long id) {
        return attainment.compute(id);
    }

    @GetMapping("/courses/{id}/report.pdf")
    public ResponseEntity<byte[]> pdf(@PathVariable Long id) {
        String code = courses.detail(id).course().code();
        return file(reports.pdf(id), MediaType.APPLICATION_PDF, code + "_attainment_report.pdf");
    }

    @GetMapping("/courses/{id}/report.xlsx")
    public ResponseEntity<byte[]> xlsx(@PathVariable Long id) {
        String code = courses.detail(id).course().code();
        return file(reports.excel(id), XLSX, code + "_attainment_report.xlsx");
    }

    private static ResponseEntity<byte[]> file(byte[] data, MediaType type, String filename) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .contentType(type)
                .body(data);
    }
}