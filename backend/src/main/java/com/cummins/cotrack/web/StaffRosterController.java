package com.cummins.cotrack.web;

import java.util.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/staff-roster")
public class StaffRosterController {
    private final Access access;
    private final AcademicYears years;
    private final AuditLog audit;
    StaffRosterController(Access access,AcademicYears years,AuditLog audit){
        this.access=access;this.years=years;this.audit=audit;
    }
    record Row(String name,String email,Long courseId,boolean teach,boolean chair){}
    record Batch(List<Row> rows,boolean apply){}
    record Member(String name,String email,boolean active){}
    private void manage(long id){
        access.require("SUPER_ADMIN","DEPARTMENT_ADMIN");
        access.view(id);
    }
    private void ensureYearAndDepartment(long id){
        var s=years.scope(id);
        if(!s.department().equals("ENTC")||!Set.of("LEGACY","2025-26","2025-2026").contains(s.year()))
            throw ApiException.forbidden("This intake is restricted to ENTC 2025–2026");
        Integer sem=access.db.queryForObject("select semester from course where id=?",Integer.class,id);
        if(sem==null||!Set.of(1,3,5,7).contains(sem))throw ApiException.badRequest("This intake is for semester 1 assignments only");
    }
    @GetMapping("/{id}/members") public List<Member> members(@PathVariable long id){
        manage(id);
        return access.db.query("""
            select f.name,f.email,f.active from teaching_subject_access t join faculty_account f on t.email=f.email
            where t.course_id=? order by f.name,f.email
            """,(r,n)->new Member(r.getString(1),r.getString(2),r.getBoolean(3)),id);
    }
    @DeleteMapping("/{id}/members/{email}") @Transactional
    public void revoke(@PathVariable long id,@PathVariable String email){
        manage(id);years.lockEditable(id);access.lockCourse(id);
        String e=Access.normalizeEmail(email);
        if(access.db.update("delete from teaching_subject_access where course_id=? and email=?",id,e)>0)
            audit.append(access.email(),years.department(id),"SUBJECT_VIEW_REVOKED",Long.toString(id),e,null,null);
    }
    @PostMapping @Transactional public Map<String,Object> importRows(@RequestBody Batch b){
        access.require("SUPER_ADMIN","DEPARTMENT_ADMIN");
        if(!access.role().equals("SUPER_ADMIN")&&!access.department().equals("ENTC"))
            throw ApiException.forbidden("This roster is only for ENTC administrators");
        if(b.rows()==null||b.rows().isEmpty()||b.rows().size()>300)throw ApiException.badRequest("Provide 1–300 verified assignments");
        if(b.apply())access.lockAccountChanges();
        Map<String,String> names=new TreeMap<>();
        Map<Long,String> chairs=new TreeMap<>();
        Set<Long> courses=new TreeSet<>();
        Set<String> pairs=new HashSet<>();
        List<Row> rows=new ArrayList<>();
        for(var row:b.rows()){
            if(row==null||row.courseId()==null||(!row.teach()&&!row.chair())||row.name()==null||row.name().isBlank()||row.name().strip().length()>160)
                throw ApiException.badRequest("Missing faculty name or course ID");
            String e=Access.normalizeEmail(row.email()),name=row.name().strip();long id=row.courseId();
            if(e.equals(access.email()))throw ApiException.badRequest("Do not use the current administrator email for a faculty member");
            if(!pairs.add(id+"/"+e))throw ApiException.badRequest("Duplicate faculty and subject pair");
            if(names.putIfAbsent(e,name)!=null&&!names.get(e).equals(name))throw ApiException.badRequest("One email is assigned to multiple names");
            if(row.chair()&&chairs.putIfAbsent(id,e)!=null)throw ApiException.badRequest("Only one course chairperson can be appointed");
            courses.add(id);rows.add(new Row(name,e,id,row.teach(),row.chair()));
        }
        for(long id:courses){
            manage(id);ensureYearAndDepartment(id);
            if(b.apply()){years.lockEditable(id);access.lockCourse(id);}
            else access.writable(id);
        }
        for(var chair:chairs.entrySet()){
            var existing=access.db.queryForList("""
                select email from subject_role_assignment where course_id=? and role='CHAIRPERSON'
                union select email from teaching_assignment where course_id=? and chair=true
                """,String.class,chair.getKey(),chair.getKey());
            if(existing.stream().anyMatch(e->!e.equals(chair.getValue())))
                throw ApiException.conflict("A course already has a different chairperson (course ID "+chair.getKey()+")");
        }
        List<String> missing=new ArrayList<>();
        for(var person:names.entrySet()){
            var accounts=access.db.queryForList("select email,name,department,active from faculty_account where email=?",person.getKey());
            if(accounts.isEmpty()){missing.add(person.getKey());continue;}
            var account=accounts.getFirst();
            if(!"ENTC".equals(account.get("department"))||!Boolean.TRUE.equals(account.get("active"))
                ||!canonicalName(person.getValue()).equals(canonicalName((String)account.get("name")))
                ||access.roles(person.getKey()).stream().anyMatch(Set.of("SUPER_ADMIN","DEPARTMENT_ADMIN")::contains))
                throw ApiException.conflict("Existing account needs administrator review: "+person.getValue());
        }
        if(!b.apply())return Map.of("accountsToCreate",missing.size(),"staff",names.size(),"subjects",courses.size(),"assignments",rows.size(),"chairs",chairs.size());

        Map<String,String> credentials=new LinkedHashMap<>();
        for(String e:missing){
            String password=UUID.randomUUID().toString()+"!a9";
            access.db.update("insert into faculty_account (email,name,password_hash,role,active,department) values(?,?,?,?,?,?)",
                e,names.get(e),Access.hash(password),chairs.containsValue(e)?"CHAIRPERSON":"TEACHER",true,"ENTC");
            credentials.put(e,password);
            audit.append(access.email(),"ENTC","ACCOUNT_CREATED",e,null,"2025–2026 teaching roster",null);
        }
        for(String e:names.keySet()){
            if(rows.stream().anyMatch(r->r.email().equals(e)&&r.teach()))grantRole(e,"TEACHER");
            if(chairs.containsValue(e))grantRole(e,"CHAIRPERSON");
        }
        for(var row:rows){
            if(row.teach()&&access.db.queryForObject("select count(*) from teaching_subject_access where course_id=? and email=?",Integer.class,row.courseId(),row.email())==0){
                access.db.update("insert into teaching_subject_access (course_id,email) values(?,?)",row.courseId(),row.email());
                audit.append(access.email(),"ENTC","SUBJECT_VIEW_GRANTED",Long.toString(row.courseId()),null,row.email(),null);
            }
            if(row.chair()&&access.db.queryForObject("select count(*) from subject_role_assignment where course_id=? and role='CHAIRPERSON'",Integer.class,row.courseId())==0
               && access.db.queryForObject("select count(*) from teaching_assignment where course_id=? and email=? and chair=true",Integer.class,row.courseId(),row.email())==0){
                access.db.update("insert into subject_role_assignment (course_id,role,email,can_approve) values(?, 'CHAIRPERSON', ?, false)",row.courseId(),row.email());
                audit.append(access.email(),"ENTC","SUBJECT_CHAIR_APPOINTED",Long.toString(row.courseId()),null,row.email(),null);
            }
        }
        return Map.of("accountsCreated",credentials.size(),"assignments",rows.size(),"credentials",credentials);
    }
    private void grantRole(String email,String role){
        if(!access.roles(email).contains(role)){
            access.db.update("insert into faculty_role (email,role) values(?,?)",email,role);
            access.db.update("update faculty_account set session_version=session_version+1 where email=?",email);
            audit.append(access.email(),"ENTC","ROLE_GRANTED",email,null,role,null);
        }
    }
    private static String canonicalName(String raw){
        return raw.toLowerCase(Locale.ROOT).replaceFirst("^(dr|prof|mr|mrs|ms)[\\s.]+","").replaceAll("[^\\p{L}\\p{N}]","");
    }
}
