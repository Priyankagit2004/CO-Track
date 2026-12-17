package com.cummins.cotrack.web;

import jakarta.annotation.PostConstruct;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import com.cummins.cotrack.service.MarksService;

@Service
class SubmissionWorkflow {
    final JdbcTemplate db;
    final Access access;
    final AcademicYears years;
    final AuditLog audit;
    SubmissionWorkflow(JdbcTemplate db,Access access,AcademicYears years,AuditLog audit){
        this.db=db;this.access=access;this.years=years;this.audit=audit;
    }
    @PostConstruct void init(){
        db.execute("""
            create table if not exists submission_workflow (
             course_id bigint not null, division varchar(12) not null, assessment varchar(8) not null,
             status varchar(20) not null, updated_at timestamp not null default current_timestamp,
             primary key(course_id,division,assessment))
            """);
        db.execute("""
            create table if not exists subject_finalization (
             course_id bigint primary key, finalized boolean not null, updated_at timestamp not null default current_timestamp)
            """);
    }
    String status(long id,String division,String exam){
        return db.queryForList("select status from submission_workflow where course_id=? and division=? and assessment=?",String.class,id,division,exam)
            .stream().findFirst().orElseGet(()->hasUpload(id,division,exam)?"UPLOADED":"NOT_STARTED");
    }
    private boolean hasUpload(long id,String division,String exam){
        return db.queryForObject("select count(*) from mark_entry where course_id=? and division=? and assessment=?",Integer.class,id,division,exam)>0;
    }
    private void save(long id,String division,String exam,String status){
        int rows=db.queryForObject("select count(*) from submission_workflow where course_id=? and division=? and assessment=?",Integer.class,id,division,exam);
        if(rows==0)db.update("insert into submission_workflow (course_id,division,assessment,status) values(?,?,?,?)",id,division,exam,status);
        else db.update("update submission_workflow set status=?,updated_at=current_timestamp where course_id=? and division=? and assessment=?",status,id,division,exam);
    }
    void ensureMarksMutable(long id,String division,String exam){
        if(Set.of("SUBMITTED","UNDER_REVIEW","FINALIZED").contains(status(id,division,exam)))
            throw ApiException.conflict("This submission is locked. Ask the coordinator to reopen it.");
    }
    void changedUpload(long id,String division,String exam,boolean hasMarks,String before){
        String status=hasMarks?"UPLOADED":"NOT_STARTED";save(id,division,exam,status);
        audit.append(access.email(),years.department(id),hasMarks?"MARKS_UPLOADED":"MARKS_REMOVED",ref(id,division,exam),before,status,null);
    }
    boolean subjectFinalized(long id){
        return db.queryForList("select finalized from subject_finalization where course_id=?",Boolean.class,id).stream().findFirst().orElse(false);
    }
    void ensureSubjectMutable(long id){
        if(subjectFinalized(id))throw ApiException.conflict("Subject mapping is finalized. A coordinator must reopen it with a reason.");
    }
    private String reason(String s){
        if(s==null||s.isBlank()||s.trim().length()>1000)throw ApiException.badRequest("Give a reason (1–1,000 characters) for reopening");
        return s.trim();
    }
    private String ref(long id,String d,String exam){return id+"/"+d+"/"+exam;}
    record Action(String division,String assessment,String action,String reason){}
    @Transactional public Map<String,Object> transition(long id,Action request){
        if(request.action()==null)throw ApiException.badRequest("Choose a submission action");
        access.view(id);years.lockEditable(id);access.lockCourse(id);
        String action=request.action().strip().toUpperCase(Locale.ROOT),exam=MarksService.normaliseAssessment(request.assessment()),division=Access.normalizeDivision(request.division());
        String before=status(id,division,exam), next, why=null;
        if("SUBMIT".equals(action)){
            access.require("TEACHER","SUBJECT_COORDINATOR");
            access.uploadDivision(id,division);
            if(!Set.of("UPLOADED","DRAFT").contains(before)||!hasUpload(id,division,exam))throw ApiException.conflict("Upload the marks before submitting");
            next="SUBMITTED";
        }else{
            access.coordinate(id);
            if(!access.readDivisions(id).contains(division))throw ApiException.forbidden("Division is not part of the subject");
            next=switch(action){
                case "REVIEW" -> {if(!before.equals("SUBMITTED"))throw ApiException.conflict("Only submitted marks can enter review");yield "UNDER_REVIEW";}
                case "FINALIZE" -> {if(!before.equals("UNDER_REVIEW"))throw ApiException.conflict("Review the submission before finalizing");yield "FINALIZED";}
                case "REOPEN" -> {if(!Set.of("SUBMITTED","UNDER_REVIEW","FINALIZED").contains(before))throw ApiException.conflict("This submission is already open");why=reason(request.reason());yield "DRAFT";}
                default -> throw ApiException.badRequest("Unsupported submission action");
            };
        }
        save(id,division,exam,next);
        audit.append(access.email(),years.department(id),"SUBMISSION_"+action,ref(id,division,exam),before,next,why);
        return Map.of("division",division,"assessment",exam,"status",next);
    }
    record SubjectAction(String action,String reason){}
    @Transactional public Map<String,Object> subject(long id,SubjectAction request){
        access.coordinate(id);years.lockEditable(id);access.lockCourse(id);access.approve(id);
        String action=request.action()==null?"":request.action().strip().toUpperCase(Locale.ROOT);
        boolean before=subjectFinalized(id), next;String why=null;
        if("FINALIZE".equals(action)){
            if(before)throw ApiException.conflict("Subject mapping is already finalized");
            int approved=db.queryForObject("select count(*) from co_po_mapping m join course_outcome o on o.id=m.outcome_id where o.course_id=? and m.status='APPROVED'",Integer.class,id);
            int pending=db.queryForObject("select count(*) from co_po_mapping m join course_outcome o on o.id=m.outcome_id where o.course_id=? and m.status<>'APPROVED'",Integer.class,id);
            int pendingPso=db.queryForObject("select count(*) from co_pso_mapping m join course_outcome o on o.id=m.outcome_id where o.course_id=? and m.status<>'APPROVED'",Integer.class,id);
            if(approved==0||pending>0||pendingPso>0)throw ApiException.conflict("Approve all CO–PO and CO–PSO mappings before finalizing");
            next=true;
        }else if("REOPEN".equals(action)){
            if(!before)throw ApiException.conflict("Subject mapping is already open");why=reason(request.reason());next=false;
        }else throw ApiException.badRequest("Unsupported subject action");
        int rows=db.queryForObject("select count(*) from subject_finalization where course_id=?",Integer.class,id);
        if(rows==0)db.update("insert into subject_finalization (course_id,finalized) values(?,?)",id,next);
        else db.update("update subject_finalization set finalized=?,updated_at=current_timestamp where course_id=?",next,id);
        audit.append(access.email(),years.department(id),"SUBJECT_"+action,Long.toString(id),before?"FINALIZED":"OPEN",next?"FINALIZED":"OPEN",why);
        return Map.of("finalized",next);
    }
}
