package com.cummins.cotrack.web;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.*;

@Service
public class Access {
    static final List<String> ROLES=List.of("SUPER_ADMIN","DEPARTMENT_ADMIN","HOD","SUBJECT_COORDINATOR","CHAIRPERSON");
    static final Set<String> ACADEMIC=Set.of("SUBJECT_COORDINATOR","CHAIRPERSON");
    static final Set<String> OVERSIGHT=Set.of("SUPER_ADMIN","DEPARTMENT_ADMIN","HOD");
    static final String BOOTSTRAP_LOCK="access-grants";
    static final BCryptPasswordEncoder BCRYPT=new BCryptPasswordEncoder(12);
    final JdbcTemplate db;
    private final AcademicYears years;
    @Value("${COTRACK_ADMIN_PASSWORD:}") String initial;
    @Value("${COTRACK_ADMIN_EMAIL:admin@example.invalid}") String adminEmail;

    public Access(JdbcTemplate db,AcademicYears years){this.db=db;this.years=years;}

    @PostConstruct void init(){
        db.execute("create table if not exists faculty_account (email varchar(190) primary key, name varchar(160) not null, password_hash varchar(250) not null, role varchar(30) not null, active boolean not null)");
        column("faculty_account","session_version","bigint default 0 not null");
        column("faculty_account","department","varchar(80) default 'ENTC' not null");
        db.execute("create table if not exists faculty_role (email varchar(190) not null, role varchar(30) not null, primary key(email,role), foreign key(email) references faculty_account(email))");
        db.execute("create table if not exists access_write_lock (lock_name varchar(40) primary key)");
        if(db.queryForObject("select count(*) from access_write_lock",Integer.class)==0)
            db.update("insert into access_write_lock (lock_name) values(?)",BOOTSTRAP_LOCK);
        db.execute("create table if not exists teaching_assignment (course_id bigint not null, division varchar(12) not null, email varchar(190) not null, chair boolean not null, primary key(course_id,division))");
        column("teaching_assignment","coordinator","boolean default false not null");
        column("teaching_assignment","can_edit","boolean default false not null");
        column("teaching_assignment","can_approve","boolean default false not null");
        column("teaching_assignment","can_upload","boolean default true not null");
        column("teaching_assignment","effective_from","date null");
        column("teaching_assignment","effective_until","date null");
        db.execute("""
            create table if not exists teaching_subject_access (
              course_id bigint not null, email varchar(190) not null,
              primary key(course_id,email), foreign key(email) references faculty_account(email))
            """);
        db.execute("""
            create table if not exists subject_role_assignment (
              course_id bigint not null, role varchar(30) not null, email varchar(190) not null,
              can_approve boolean not null, effective_from date null, effective_until date null,
              primary key(course_id,role), foreign key(email) references faculty_account(email))
            """);
        db.execute("""
            create table if not exists subject_coordinator_assignment (
              course_id bigint not null, email varchar(190) not null, can_map boolean not null,
              effective_from date null, effective_until date null, primary key(course_id,email),
              foreign key(email) references faculty_account(email))
            """);
        db.execute("""
            create table if not exists subject_oversight_division (
              course_id bigint not null, role varchar(30) not null, email varchar(190) not null,
              division varchar(12) not null, primary key(course_id,role,email,division),
              foreign key(email) references faculty_account(email))
            """);
        db.execute("""
            create table if not exists assignment_history (
              id bigint auto_increment primary key, course_id bigint not null, division varchar(12) not null,
              email varchar(190) not null, chair boolean not null, coordinator boolean not null,
              can_edit boolean not null, can_approve boolean not null, can_upload boolean not null,
              effective_from date null,effective_until date null, replaced_by varchar(190) not null,
              replaced_at timestamp not null default current_timestamp)
            """);
        db.execute("create table if not exists assessment_requirement (course_id bigint not null, assessment varchar(8) not null, primary key(course_id,assessment))");

        db.update("""
            insert into faculty_role (email,role)
            select a.email,case a.role when 'ADMIN' then 'SUPER_ADMIN' when 'TIMETABLE' then 'DEPARTMENT_ADMIN' when 'FACULTY' then 'SUBJECT_COORDINATOR' else a.role end
            from faculty_account a where a.role<>'NONE' and a.role<>'TEACHER' and not exists(select 1 from faculty_role r where r.email=a.email)
            """);
        if(db.queryForObject("select count(*) from faculty_account",Integer.class)==0 && initial.length()>=12 && initial.length()<=128) {
            var email=normalizeEmail(adminEmail);
            db.update("insert into faculty_account (email,name,password_hash,role,active,department) values(?,?,?,?,?,?)",email,"System Administrator",hash(initial),"SUPER_ADMIN",true,"ENTC");
            db.update("insert into faculty_role (email,role) values(?,?)",email,"SUPER_ADMIN");
        }
    }

    private void column(String table,String column,String type){
        Boolean present=db.query("select * from "+table+" where 1=0",(ResultSetExtractor<Boolean>)r->{
            var m=r.getMetaData();
            for(int i=1;i<=m.getColumnCount();i++)if(m.getColumnName(i).equalsIgnoreCase(column))return true;
            return false;
        });
        if(!Boolean.TRUE.equals(present))db.execute("alter table "+table+" add column "+column+" "+type);
    }

    static String normalizeEmail(String value){
        var e=value==null?"":value.trim().toLowerCase(Locale.ROOT);
        if(e.length()>190 || !e.matches("[^@\\s]+@[^@\\s]+\\.[^@\\s]+"))throw ApiException.badRequest("Enter a valid email");
        return e;
    }

    static String normalizeDepartment(String value){
        String result=value==null?"":value.strip().toUpperCase(Locale.ROOT);
        if(!result.matches("[A-Z0-9][A-Z0-9 &_.-]{1,79}"))throw ApiException.badRequest("Enter a valid department code");
        return result;
    }

    static String normalizeDivision(String value){
        String result=value==null?"":value.strip().toUpperCase(Locale.ROOT);
        if(!result.matches("[A-Z0-9][A-Z0-9_-]{0,11}"))throw ApiException.badRequest("Enter a division code (1–12 letters, digits, underscores or hyphens)");
        return result;
    }

    private static String prehash(String password){
        try{return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(("CO-Track password\u0000"+password).getBytes(StandardCharsets.UTF_8)));}
        catch(Exception ex){throw new IllegalStateException(ex);}
    }

    static String hash(String password){
        if(password==null || password.length()<12 || password.length()>128)throw ApiException.badRequest("Use 12–128 characters for the password");
        return "{bcrypt-sha256}"+BCRYPT.encode(prehash(password));
    }

    static boolean matches(String password,String stored){
        if(password==null||password.length()>128||stored==null)return false;
        if(stored.startsWith("{bcrypt-sha256}"))return BCRYPT.matches(prehash(password),stored.substring("{bcrypt-sha256}".length()));
        var parts=stored.split(":",2);
        if(parts.length!=2)return false;
        PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),Base64.getDecoder().decode(parts[0]),600000,256);
        try {
            byte[] derived=SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            return MessageDigest.isEqual(Base64.getDecoder().decode(parts[1]),derived);
        } catch(Exception ex){return false;} finally {spec.clearPassword();}
    }

    record Identity(String email,String name,String department,String role,List<String> roles,long version) {
        Map<String,Object> profile(){return Map.of("email",email,"name",name,"department",department,"role",role,"roles",roles,"active",true);}
    }

    static HttpServletRequest request(){return ((ServletRequestAttributes)RequestContextHolder.currentRequestAttributes()).getRequest();}

    List<String> roles(String email){
        var result=db.queryForList("select role from faculty_role where email=?",String.class,email);
        return ROLES.stream().filter(result::contains).toList();
    }

    Identity identity(){
        var req=request();var s=req.getSession(false);
        if(s==null||!(s.getAttribute("email") instanceof String e))throw ApiException.unauthorized("Sign in required");
        var rows=db.queryForList("select email,name,department,session_version from faculty_account where email=? and active=true",e);
        if(rows.isEmpty()||!Objects.equals(s.getAttribute("version"),((Number)rows.getFirst().get("session_version")).longValue())){
            try{s.invalidate();}catch(IllegalStateException ignored){}
            throw ApiException.unauthorized("Your session ended. Sign in again.");
        }
        var r=rows.getFirst();var roles=roles(e);
        if(roles.isEmpty())throw ApiException.unauthorized("No workspace is assigned");
        String role=s.getAttribute("workspace") instanceof String w && roles.contains(w)?w:roles.getFirst();
        return new Identity(e,(String)r.get("name"),(String)r.get("department"),role,roles,((Number)r.get("session_version")).longValue());
    }
    public void requireAuthenticated(){identity();}
    String email(){return identity().email();}
    String role(){return identity().role();}
    String department(){return identity().department();}
    void require(String... roles){if(!Arrays.asList(roles).contains(role()))throw ApiException.forbidden("Permission denied");}

    boolean inDepartment(long id,Identity u){return "SUPER_ADMIN".equals(u.role())||years.department(id).equals(u.department());}
    private static final String EFFECTIVE=" and (effective_from is null or effective_from<=current_date) and (effective_until is null or effective_until>=current_date)";

    private boolean assignedForRole(long id, Identity u, String checkRole){
        if(!u.roles().contains(checkRole)) return false;
        if("SUBJECT_COORDINATOR".equals(checkRole)){
            if(hasCoordinatorRoster(id)) return coordinatorGrant(id,u.email(),false);
            return db.queryForObject("select count(*) from teaching_assignment where course_id=? and email=? and coordinator=true"+EFFECTIVE,Integer.class,id,u.email())>0;
        }
        if("CHAIRPERSON".equals(checkRole)){
            boolean inRoleTable=db.queryForObject("select count(*) from subject_role_assignment where course_id=? and role='CHAIRPERSON' and email=?"+EFFECTIVE,Integer.class,id,u.email())>0;
            if(inRoleTable) return true;
            return db.queryForObject("select count(*) from teaching_assignment where course_id=? and email=? and chair=true"+EFFECTIVE,Integer.class,id,u.email())>0;
        }
        return false;
    }

    public String effectiveRoleForCourse(long id, Identity u){
        if(OVERSIGHT.contains(u.role())) return u.role();
        if(assignedForRole(id, u, "CHAIRPERSON")) return "CHAIRPERSON";
        if(assignedForRole(id, u, "SUBJECT_COORDINATOR")) return "SUBJECT_COORDINATOR";
        return u.role();
    }

    public void syncWorkspaceForCourse(long id){
        var u=identity();
        if(!inDepartment(id, u)) return;
        String resolved=effectiveRoleForCourse(id, u);
        if(u.roles().contains(resolved) && !resolved.equals(u.role())){
            var s=request().getSession(false);
            if(s!=null) s.setAttribute("workspace", resolved);
        }
    }

    boolean assigned(long id,Identity u){
        return assignedForRole(id, u, "CHAIRPERSON")
            || assignedForRole(id, u, "SUBJECT_COORDINATOR");
    }
    private boolean hasCoordinatorRoster(long id){
        return db.queryForObject("select count(*) from subject_coordinator_assignment where course_id=?",Integer.class,id)>0;
    }
    private boolean coordinatorGrant(long id,String email,boolean mapping){
        return db.queryForObject("select count(*) from subject_coordinator_assignment where course_id=? and email=?"
            +(mapping?" and can_map=true":"")+EFFECTIVE,Integer.class,id,email)>0;
    }
    private boolean coordinatorCanMap(long id,Identity u){
        return hasCoordinatorRoster(id)?coordinatorGrant(id,u.email(),true):assigned(id,u);
    }
    boolean visible(long id,Identity u){return inDepartment(id,u)&&(OVERSIGHT.contains(u.role())||assigned(id,u));}
    void view(long id){if(!visible(id,identity()))throw ApiException.forbidden("Subject not assigned");}
    void writable(long id){
        if(years.archived(id))throw ApiException.conflict("This academic year is archived and read-only");
    }
    boolean canEdit(long id){
        var u=identity();
        if(!inDepartment(id,u)||years.archived(id))return false;
        if(assignedForRole(id, u, "CHAIRPERSON")) return true;
        return db.queryForObject("select count(*) from teaching_assignment where course_id=? and email=? and can_edit=true"+EFFECTIVE,Integer.class,id,u.email())>0;
    }
    boolean canApprove(long id){
        var u=identity();
        if(!inDepartment(id,u)||years.archived(id))return false;
        if(!assignedForRole(id, u, "CHAIRPERSON"))return false;
        if(db.queryForObject("select count(*) from subject_role_assignment where course_id=? and role='CHAIRPERSON'",Integer.class,id)>0)
            return db.queryForObject("select count(*) from subject_role_assignment where course_id=? and role='CHAIRPERSON' and email=? and can_approve=true"+EFFECTIVE,Integer.class,id,u.email())>0;
        return db.queryForObject("select count(*) from teaching_assignment where course_id=? and email=? and chair=true and can_approve=true"+EFFECTIVE,Integer.class,id,u.email())>0;
    }
    void edit(long id){if(!canEdit(id))throw ApiException.forbidden("No mapping edit permission for this subject");}
    void coordinate(long id){
        var u=identity();
        if(!inDepartment(id,u)||!assignedForRole(id,u,"SUBJECT_COORDINATOR"))
            throw ApiException.forbidden("Permission denied");
        writable(id);
    }
    void approve(long id){if(!canApprove(id))throw ApiException.forbidden("No approval permission for this subject");}
    List<String> assignedDivisions(long id){
        var u=identity();
        if(!inDepartment(id,u))return List.of();
        return db.queryForList("select division from teaching_assignment where course_id=? and email=?"+EFFECTIVE+" order by division",String.class,id,u.email());
    }
    List<String> oversightDivisions(long id,String role,String email){
        return db.queryForList("""
            select division from subject_oversight_division
            where course_id=? and role=? and email=? order by division
            """,String.class,id,role,email);
    }
    private List<String> oversightScope(long id,Identity person){
        if(Set.of("CHAIRPERSON","SUBJECT_COORDINATOR").contains(person.role()))
            return oversightDivisions(id,person.role(),person.email());
        return List.of();
    }
    boolean combinedVisible(long id){
        var user=identity();
        if(!inDepartment(id,user))return false;
        if(OVERSIGHT.contains(user.role())) return oversightScope(id,user).isEmpty();
        if(assignedForRole(id,user,"CHAIRPERSON")) return true;
        if(assignedForRole(id,user,"SUBJECT_COORDINATOR")) return oversightDivisions(id,"SUBJECT_COORDINATOR",user.email()).isEmpty();
        return false;
    }
    List<String> uploadDivisions(long id){
        var u=identity();
        if(!inDepartment(id,u)||years.archived(id)||!assigned(id,u))return List.of();
        var explicit=oversightScope(id,u);
        return db.queryForList("select division from teaching_assignment where course_id=? and email=? and can_upload=true"+EFFECTIVE+" order by division",String.class,id,u.email())
            .stream().filter(d->explicit.isEmpty()||explicit.contains(d)).toList();
    }
    List<String> readDivisions(long id){
        view(id);
        var u=identity();
        if(assignedForRole(id,u,"CHAIRPERSON") || OVERSIGHT.contains(u.role())){
            return db.queryForList("""
                select division from teaching_assignment where course_id=?
                union select division from mark_entry where course_id=? and division is not null
                union select division from subject_oversight_division where course_id=?
                order by division
                """,String.class,id,id,id);
        }
        var explicit=oversightDivisions(id,"SUBJECT_COORDINATOR",u.email());
        if(!explicit.isEmpty()) return explicit;
        if(assignedForRole(id,u,"SUBJECT_COORDINATOR")){
            return db.queryForList("""
                select division from teaching_assignment where course_id=?
                union select division from mark_entry where course_id=? and division is not null
                order by division
                """,String.class,id,id);
        }
        return assignedDivisions(id);
    }
    private String resolveDivision(List<String> allowed,String value,boolean optional){
        if(value==null||value.isBlank()){
            if(allowed.size()==1)return allowed.getFirst();
            if(optional)return null;
            throw ApiException.badRequest("Select one assigned division");
        }
        String normalized=normalizeDivision(value);
        if(!allowed.contains(normalized))throw ApiException.forbidden("Division not assigned");
        return normalized;
    }
    String uploadDivision(long id,String value){
        List<String> ds=uploadDivisions(id);
        if(ds.isEmpty())throw ApiException.forbidden("No upload permission for this subject");
        return resolveDivision(ds,value,false);
    }
    String reportDivision(long id,String value){
        if((value==null||value.isBlank())&&combinedVisible(id)){view(id);return null;}
        return resolveDivision(readDivisions(id),value,false);
    }

    List<String> required(long id){
        var custom=db.queryForList("select assessment from assessment_requirement where course_id=? order by case assessment when 'T1' then 1 when 'T2' then 2 when 'ISE' then 3 when 'ESE' then 4 else 5 end",String.class,id);
        if(!custom.isEmpty())return custom;
        return db.query("select ise_marks,ese_marks,pr_or_marks from course where id=?",(r,n)->{
            List<String> result=new ArrayList<>();if(r.getInt(1)>0)result.addAll(List.of("T1","T2"));if(r.getInt(2)>0)result.add("ESE");if(r.getInt(3)>0)result.add("PR_OR");return result;
        },id).stream().findFirst().orElseThrow(()->ApiException.notFound("Subject not found"));
    }
    void complete(long id,String division){
        var divisions=division==null?db.queryForList("select division from teaching_assignment where course_id=? order by division",String.class,id):List.of(division);
        if(divisions.isEmpty())throw ApiException.badRequest("No faculty assignments");
        var required=required(id);
        if(required.isEmpty())throw ApiException.badRequest("Set the required assessments first");
        for(String d:divisions)for(String exam:required)
            if(db.queryForObject("select count(*) from mark_entry where course_id=? and division=? and assessment=?",Integer.class,id,d,exam)==0)
                throw ApiException.badRequest("Upload pending: Division "+d+" / "+exam);
    }
    void lockCourse(long id){
        if(db.queryForList("select id from course where id=? for update",Long.class,id).isEmpty())throw ApiException.notFound("Subject not found");
    }
    void lockAccountChanges(){db.queryForObject("select lock_name from access_write_lock where lock_name=? for update",String.class,BOOTSTRAP_LOCK);}
    String actor(){return email();}
    long outcome(long id){return db.queryForList("select course_id from course_outcome where id=?",Long.class,id).stream().findFirst().orElseThrow(()->ApiException.notFound("CO not found"));}
    long mapping(long id){return db.queryForList("select o.course_id from co_po_mapping m join course_outcome o on o.id=m.outcome_id where m.id=?",Long.class,id).stream().findFirst().orElseThrow(()->ApiException.notFound("Mapping not found"));}
}