package com.cummins.cotrack.web;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.service.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public class ApiControllers {
    private static final MediaType XLSX=MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
    private static final MediaType DOCX=MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    private final CourseService courses;
    private final Access access;
    private final MappingService mappings;
    private final MarksService marks;
    private final AttainmentService attainment;
    private final ReportService reports;
    private final AcademicYears years;
    private final AuditLog audit;
    private final SubmissionWorkflow submissions;

    public ApiControllers(CourseService courses,Access access,MappingService mappings,MarksService marks,
                          AttainmentService attainment,ReportService reports,AcademicYears years,AuditLog audit,SubmissionWorkflow submissions){
        this.courses=courses;this.access=access;this.mappings=mappings;this.marks=marks;this.attainment=attainment;
        this.reports=reports;this.years=years;this.audit=audit;this.submissions=submissions;
    }
    @GetMapping("/program-outcomes") public List<PoDto> pos(){access.email();return courses.listPos();}
    @GetMapping("/courses") public List<CourseDto> courses(){
        var u=access.identity();
        return courses.listCourses().stream().filter(c->access.visible(c.id(),u)).map(this::display).toList();
    }
    @GetMapping("/course-scopes") public Map<Long,AcademicYears.Scope> scopes(){
        var u=access.identity();var r=new LinkedHashMap<Long,AcademicYears.Scope>();
        for(var c:courses.listCourses())if(access.visible(c.id(),u))r.put(c.id(),years.scope(c.id()));
        return r;
    }
    private CourseDto display(CourseDto c){return CourseService.withDisplayCode(c,years.displayCode(c.id()));}
    private CourseDetailDto display(CourseDetailDto d){return new CourseDetailDto(display(d.course()),d.outcomes());}

    @DeleteMapping("/years/{year}") @Transactional public Map<String,String> deleteYear(
            @PathVariable String year, @RequestParam(required=false) String department){
        access.require("SUPER_ADMIN","DEPARTMENT_ADMIN","HOD");
        var u=access.identity();
        String d=department==null||department.isBlank()?u.department():Access.normalizeDepartment(department);
        if(!"SUPER_ADMIN".equals(u.role())&&!d.equals(u.department()))throw ApiException.forbidden("Department not authorized");
        String deletedKey=years.deleteYear(d,year);
        audit.append(u.email(),d,"ACADEMIC_YEAR_DELETED",deletedKey,deletedKey,null,null);
        return Map.of("status","deleted","year",deletedKey);
    }

    @PostMapping("/courses") @Transactional public CourseDetailDto createCourse(@RequestBody CreateCourseRequest req,
            @RequestParam(required=false) String department,@RequestParam(required=false) String academicYear){
        access.require("SUPER_ADMIN","DEPARTMENT_ADMIN");var u=access.identity();
        String d=department==null?u.department():Access.normalizeDepartment(department);
        if(!"SUPER_ADMIN".equals(u.role())&&!d.equals(u.department()))throw ApiException.forbidden("Department not authorized");
        String year=academicYear==null?AcademicYears.LEGACY_YEAR:AcademicYears.normalizeYear(academicYear);
        if(req.code()==null||req.code().isBlank())throw ApiException.badRequest("Course code is required");
        var result=courses.createCourse(new CreateCourseRequest(AcademicYears.internalCode(),req.name(),req.courseType(),req.year(),
            req.semester(),req.credits(),req.iseMarks(),req.eseMarks(),req.prOrMarks(),req.outcomes()));
        years.register(result.course().id(),d,year,req.code());
        audit.append(u.email(),d,"COURSE_CREATED",Long.toString(result.course().id()),null,req.code(),null);
        return display(result);
    }
    @GetMapping("/courses/{id}") public CourseDetailDto course(@PathVariable Long id){access.view(id);return display(courses.detail(id));}
    @DeleteMapping("/courses/{id}") @Transactional public Map<String,String> deleteCourse(@PathVariable Long id){
        access.require("SUPER_ADMIN","DEPARTMENT_ADMIN");access.view(id);years.lockEditable(id);access.lockCourse(id);
        if(count("select count(*) from teaching_assignment where course_id=?",id)>0||
            count("select count(*) from teaching_subject_access where course_id=?",id)>0||
            count("select count(*) from mark_entry where course_id=?",id)>0||
            count("select count(*) from subject_role_assignment where course_id=?",id)>0||
            count("select count(*) from subject_coordinator_assignment where course_id=?",id)>0||
            count("select count(*) from assignment_history where course_id=?",id)>0||
            count("select count(*) from co_po_mapping m join course_outcome o on o.id=m.outcome_id where o.course_id=?",id)>0||
            count("select count(*) from co_pso_mapping m join course_outcome o on o.id=m.outcome_id where o.course_id=?",id)>0)
            throw ApiException.conflict("This subject has academic records or assignments. Archive the year instead.");
        log(id,"COURSE_REMOVED",id.toString(),years.displayCode(id),null);
        access.db.update("delete from assessment_requirement where course_id=?",id);
        access.db.update("delete from subject_finalization where course_id=?",id);
        access.db.update("delete from submission_workflow where course_id=?",id);
        courses.deleteCourse(id);return Map.of("status","deleted");
    }
    private int count(String sql,long id){return access.db.queryForObject(sql,Integer.class,id);}
    private void prepareMapping(long id,boolean approval,boolean coordinatorOnly){
        access.view(id);years.lockEditable(id);access.lockCourse(id);
        if(approval)access.approve(id);else { if(coordinatorOnly)access.coordinate(id); access.edit(id); }
        submissions.ensureSubjectMutable(id);
    }
    private void log(long course,String action,String key,String previous,String after){
        audit.append(access.email(),years.department(course),action,key,previous,after,null);
    }
    private String mapState(long course,Long mapping){
        if(mapping==null)return null;
        return access.db.queryForList("""
            select m.status,m.strength from co_po_mapping m join course_outcome o on o.id=m.outcome_id
            where o.course_id=? and m.id=?
            """,course,mapping).stream().findFirst().map(Map::toString).orElse(null);
    }

    @PostMapping("/courses/{id}/outcomes") @Transactional public OutcomeDto addOutcome(@PathVariable Long id,@RequestBody CreateOutcomeRequest req){
        // Mapping edits by a teacher don't confer control of official CO text, except existing Bloom-level adjustments.
        prepareMapping(id,false,!"CHAIRPERSON".equals(access.role()));var result=courses.addOutcome(id,req);
        log(id,"OUTCOME_ADDED",Long.toString(result.id()),null,"CO"+result.coNumber());return result;
    }
    @PutMapping("/outcomes/{id}") @Transactional public OutcomeDto updateOutcome(@PathVariable Long id,@RequestBody UpdateOutcomeRequest req){
        long course=access.outcome(id);
        prepareMapping(course,false,req.description()!=null&&!"CHAIRPERSON".equals(access.role()));
        var result=courses.updateOutcome(id,req);log(course,"OUTCOME_UPDATED",id.toString(),null,"CO"+result.coNumber());return result;
    }
    @DeleteMapping("/courses/{courseId}/outcomes/{outcomeId}") @Transactional public Map<String,String> deleteOutcome(@PathVariable Long courseId,@PathVariable Long outcomeId){
        if(access.outcome(outcomeId)!=courseId)throw ApiException.forbidden("Wrong course");
        prepareMapping(courseId,false,!"CHAIRPERSON".equals(access.role()));
        if(count("select count(*) from mark_entry where course_id=?",courseId)>0)throw ApiException.conflict("Cannot remove or renumber an outcome after marks are recorded");
        if(count("select count(*) from co_pso_mapping where outcome_id=?",outcomeId)>0)throw ApiException.conflict("Remove the outcome's CO–PSO links before deleting it");
        courses.deleteOutcome(courseId,outcomeId);log(courseId,"OUTCOME_REMOVED",outcomeId.toString(),null,null);return Map.of("status","deleted");
    }
    @GetMapping("/courses/{id}/mappings") public MappingMatrixDto matrix(@PathVariable Long id){
        access.view(id);var m=mappings.matrix(id);return new MappingMatrixDto(display(m.course()),m.pos(),m.rows(),m.approvedCount(),m.pendingCount());
    }
    @GetMapping("/courses/{id}/mapping/template.xlsx") public ResponseEntity<byte[]> mappingExcelTemplate(@PathVariable Long id){
        access.view(id);return file(mappings.buildExcelTemplate(id),XLSX,years.displayCode(id)+"_CO_PO_mapping_template.xlsx");
    }
    @GetMapping("/courses/{id}/mapping/template.docx") public ResponseEntity<byte[]> mappingWordTemplate(@PathVariable Long id){
        access.view(id);return file(mappings.buildWordTemplate(id),DOCX,years.displayCode(id)+"_CO_PO_mapping_template.docx");
    }
    @PostMapping("/courses/{id}/mappings/suggest") @Transactional public SuggestResultDto suggest(@PathVariable Long id){
        prepareMapping(id,false,false);var r=mappings.suggest(id);
        log(id,"MAPPINGS_SUGGESTED",id.toString(),null,"created="+r.created()+", updated="+r.updated()+", removed="+r.removed());return r;
    }
    @PostMapping(value="/courses/{id}/mappings/upload",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @Transactional
    public MappingUploadResultDto uploadMapping(@PathVariable Long id,@RequestParam("file") MultipartFile file){
        prepareMapping(id,false,false);var r=mappings.uploadMappingFile(id,file,access.actor());
        if(r.success())log(id,"MAPPING_FILE_IMPORTED",id.toString(),null,"created="+r.importedCount()+", updated="+r.updatedCount());
        return r;
    }
    @PutMapping("/mappings") @Transactional public MappingCellDto update(@RequestBody MappingUpdateRequest req){
        if(req.outcomeId()==null)throw ApiException.badRequest("Choose a course outcome");
        long id=access.outcome(req.outcomeId());prepareMapping(id,false,false);
        var previous=mapState(id,req.mappingId());var r=mappings.update(req);var ref=r.mappingId()==null?req.outcomeId()+"/"+req.po():r.mappingId().toString();
        log(id,"MAPPING_UPDATED",ref,previous,r.status()+"/"+r.strength());return r;
    }
    @PostMapping("/mappings/move") @Transactional public MappingCellDto move(@RequestBody MappingMoveRequest req){
        if(req.mappingId()==null)throw ApiException.badRequest("Choose a mapping");
        long id=access.mapping(req.mappingId());prepareMapping(id,false,false);
        var r=mappings.move(req);log(id,"MAPPING_MOVED",req.mappingId().toString(),null,r.po());return r;
    }
    @PostMapping("/mappings/accept") @Transactional public MappingCellDto acceptSuggestion(@RequestBody MappingActionRequest req){
        if(req.mappingId()==null)throw ApiException.badRequest("Choose a mapping to approve");
        return approveMapping(req.mappingId(),req.version());
    }
    @PostMapping("/mappings/decline") @Transactional public MappingCellDto declineSuggestion(@RequestBody MappingActionRequest req){
        if(req.mappingId()==null)throw ApiException.badRequest("Choose a mapping");
        long id=access.mapping(req.mappingId());prepareMapping(id,false,false);
        var before=mapState(id,req.mappingId());var r=mappings.declineSuggestion(req);log(id,"MAPPING_REMOVED",req.mappingId().toString(),before,null);return r;
    }
    private MappingCellDto approveMapping(long mapping,Long revision){
        long id=access.mapping(mapping);prepareMapping(id,true,false);
        var r=mappings.approve(mapping,revision,access.actor());log(id,"MAPPING_APPROVED",Long.toString(mapping),null,r.status());return r;
    }
    @PostMapping("/mappings/{id}/approve") @Transactional public MappingCellDto approve(@PathVariable Long id,@RequestParam(required=false) Long version){
        return approveMapping(id,version);
    }
    @PostMapping("/courses/{id}/mappings/approve-all") @Transactional public Map<String,Integer> approveAll(@PathVariable Long id,@RequestBody MappingBulkApprovalRequest req){
        prepareMapping(id,true,false);int n=mappings.approveAll(id,req,access.actor());log(id,"MAPPINGS_APPROVED",id.toString(),null,"approved="+n);
        return Map.of("approved",n);
    }
    @GetMapping("/courses/{id}/marks/template") public ResponseEntity<byte[]> template(@PathVariable Long id,@RequestParam String assessment){
        access.view(id);
        return file(marks.template(id,assessment),XLSX,years.displayCode(id)+"_"+MarksService.normaliseAssessment(assessment)+"_marks_template.xlsx");
    }
    @PostMapping(value="/courses/{id}/marks",consumes=MediaType.MULTIPART_FORM_DATA_VALUE) @Transactional
    public UploadResultDto upload(@PathVariable Long id,@RequestParam String assessment,@RequestParam(required=false) String division,@RequestParam("file") MultipartFile file){
        access.view(id);years.lockEditable(id);access.lockCourse(id);
        String d=access.uploadDivision(id,division),exam=MarksService.normaliseAssessment(assessment);
        submissions.ensureMarksMutable(id,d,exam);var before=submissions.status(id,d,exam);
        var result=marks.upload(id,exam,file,d,access.actor());
        if(result.success())submissions.changedUpload(id,d,exam,true,before);
        return result;
    }
    @GetMapping("/courses/{id}/marks") public List<AssessmentSummaryDto> marksSummary(@PathVariable Long id,@RequestParam(required=false) String division){
        return marks.summary(id,access.reportDivision(id,division));
    }
    @DeleteMapping("/courses/{id}/marks/{assessment}") @Transactional
    public Map<String,String> deleteMarks(@PathVariable Long id,@PathVariable String assessment,@RequestParam(required=false) String division){
        access.view(id);years.lockEditable(id);access.lockCourse(id);
        String d=access.uploadDivision(id,division),exam=MarksService.normaliseAssessment(assessment);
        submissions.ensureMarksMutable(id,d,exam);var before=submissions.status(id,d,exam);
        marks.delete(id,exam,d);submissions.changedUpload(id,d,exam,false,before);return Map.of("status","deleted");
    }
    @GetMapping("/courses/{id}/settings") public SettingsDto settings(@PathVariable Long id){access.view(id);return courses.getSettings(id);}
    @PutMapping("/courses/{id}/settings") @Transactional public SettingsDto updateSettings(@PathVariable Long id,@RequestBody SettingsDto req){
        prepareMapping(id,false,true);var old=courses.getSettings(id);var r=courses.updateSettings(id,req);log(id,"ATTAINMENT_SETTINGS_CHANGED",id.toString(),old.toString(),r.toString());return r;
    }
    @GetMapping("/courses/{id}/attainment") public AttainmentDto attainment(@PathVariable Long id,@RequestParam(required=false) String division){
        String d=access.reportDivision(id,division);access.complete(id,d);return attainment.compute(id,d);
    }
    @GetMapping("/courses/{id}/report.pdf") public ResponseEntity<byte[]> pdf(@PathVariable Long id,@RequestParam(required=false) String division){
        String d=access.reportDivision(id,division);access.complete(id,d);
        return file(reports.pdf(id,d),MediaType.APPLICATION_PDF,years.displayCode(id)+(d==null?"":"_"+d)+"_attainment_report.pdf");
    }
    @GetMapping("/courses/{id}/report.xlsx") public ResponseEntity<byte[]> xlsx(@PathVariable Long id,@RequestParam(required=false) String division){
        String d=access.reportDivision(id,division);access.complete(id,d);
        return file(reports.excel(id,d),XLSX,years.displayCode(id)+(d==null?"":"_"+d)+"_attainment_report.xlsx");
    }
    private static ResponseEntity<byte[]> file(byte[] bytes,MediaType type,String name){
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(name,java.nio.charset.StandardCharsets.UTF_8).build().toString()).contentType(type).body(bytes);
    }
}