package com.cummins.cotrack.web;

import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.context.annotation.DependsOn;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Department PSOs are separate from the university PO catalog and do not alter the PO attainment formula. */
@Service
@DependsOn("entityManagerFactory")
public class PsoMappings {
    public record Pso(String code,String title,boolean active,long version) {}
    public record Link(long id,long outcomeId,String code,int strength,String justification,String status,long version,String approvedBy) {}
    public record Outcome(long id,int number,String description) {}
    public record Definition(String code,String title,Boolean active,Long version) {}
    public record Change(long outcomeId,String code,int strength,String justification,Long id,Long version) {}
    public record Revision(Long version) {}

    private final JdbcTemplate db;
    public PsoMappings(JdbcTemplate db){ this.db=db; }

    @PostConstruct void initialize(){
        db.execute("""
            create table if not exists department_pso (
              department varchar(80) not null, code varchar(24) not null,
              title varchar(240) not null, active boolean not null, row_version bigint not null,
              primary key(department,code)
            )
            """);
        db.execute("""
            create table if not exists co_pso_mapping (
              id bigint primary key auto_increment, outcome_id bigint not null,
              department varchar(80) not null, pso_code varchar(24) not null,
              strength int not null, justification varchar(1500),
              status varchar(12) not null, row_version bigint not null, approved_by varchar(190),
              unique(outcome_id,department,pso_code),
              foreign key(outcome_id) references course_outcome(id) on delete cascade,
              foreign key(department,pso_code) references department_pso(department,code)
            )
            """);
    }

    static String code(String raw){
        String c=raw==null?"":raw.strip().toUpperCase(Locale.ROOT);
        if(!c.matches("[A-Z][A-Z0-9_-]{0,23}"))throw ApiException.badRequest("Enter a valid PSO code such as PSO1.");
        return c;
    }

    List<Outcome> outcomes(long course){
        return db.query("select id,co_number,description from course_outcome where course_id=? order by co_number",
                (r,n)->new Outcome(r.getLong(1),r.getInt(2),r.getString(3)),course);
    }

    List<Pso> catalog(String dept,long course,boolean all,boolean archived){
        return db.query("""
            select code,title,active,row_version from department_pso p where department=?
            and ((?=true and p.active=true) or ?=true or exists
              (select 1 from co_pso_mapping m join course_outcome o on o.id=m.outcome_id
               where m.department=p.department and m.pso_code=p.code and o.course_id=?)) order by code
            """, (r,n)->new Pso(r.getString(1),r.getString(2),r.getBoolean(3),r.getLong(4)),
                dept,!archived,all,course);
    }

    private Pso lockDefinition(String dept,String code){
        return db.query("select code,title,active,row_version from department_pso where department=? and code=? for update",
            (r,n)->new Pso(r.getString(1),r.getString(2),r.getBoolean(3),r.getLong(4)),dept,code).stream().findFirst().orElse(null);
    }

    Pso define(String dept,Definition request){
        String c=code(request.code()), title=request.title()==null?"":request.title().strip();
        if(title.isEmpty()||title.length()>240||request.active()==null)throw ApiException.badRequest("Enter a title of 1–240 characters and an active status.");
        var old=lockDefinition(dept,c);boolean active=request.active();
        if(old==null){
            if(request.version()!=null)throw changed();
            try{db.update("insert into department_pso (department,code,title,active,row_version) values (?,?,?,?,0)",dept,c,title,active);}
            catch(DuplicateKeyException e){throw changed();}
            return new Pso(c,title,active,0);
        }
        if(request.version()==null||request.version()!=old.version())throw changed();
        if(!title.equals(old.title())&&db.queryForObject("select count(*) from co_pso_mapping where department=? and pso_code=?",Integer.class,dept,c)>0)
            throw ApiException.conflict("A PSO's title cannot be changed once it is used. Retire it and add a new code to preserve historical records.");
        if(db.update("update department_pso set title=?,active=?,row_version=row_version+1 where department=? and code=? and row_version=?",
                title,active,dept,c,old.version())!=1)throw changed();
        return new Pso(c,title,active,old.version()+1);
    }

    private static final String LINK_SELECT="""
        select m.id,m.outcome_id,m.pso_code,m.strength,m.justification,m.status,m.row_version,m.approved_by
        from co_pso_mapping m join course_outcome o on o.id=m.outcome_id where o.course_id=? and m.department=?
        """;

    private static final org.springframework.jdbc.core.RowMapper<Link> LINK=(r,n)->new Link(
        r.getLong(1),r.getLong(2),r.getString(3),r.getInt(4),r.getString(5),r.getString(6),r.getLong(7),r.getString(8));

    List<Link> links(long course,String dept){ return db.query(LINK_SELECT+" order by m.outcome_id,m.pso_code",LINK,course,dept); }

    Link byId(long course,String dept,long id){
        return db.query(LINK_SELECT+" and m.id=?",LINK,course,dept,id).stream().findFirst().orElse(null);
    }

    private Link byCell(long course,String dept,long outcome,String c){
        return db.query(LINK_SELECT+" and m.outcome_id=? and m.pso_code=?",LINK,course,dept,outcome,c).stream().findFirst().orElse(null);
    }

    Link update(long course,String dept,Change r){
        String c=code(r.code());
        if(r.strength()<1||r.strength()>3)throw ApiException.badRequest("Choose strength 1, 2 or 3.");
        if(db.queryForObject("select count(*) from course_outcome where id=? and course_id=?",Integer.class,r.outcomeId(),course)==0)
            throw ApiException.notFound("Course outcome not found for this offering.");
        String just=r.justification()==null?"":r.justification().strip();
        if(just.length()>1500)throw ApiException.badRequest("Justification cannot exceed 1,500 characters.");
        Pso p=lockDefinition(dept,c);
        if(p==null||!p.active())throw ApiException.conflict("Choose an active PSO from this department's catalog.");
        Link old=byCell(course,dept,r.outcomeId(),c);
        if(old==null){
            if(r.id()!=null||r.version()!=null)throw changed();
            try{db.update("""
                insert into co_pso_mapping (outcome_id,department,pso_code,strength,justification,status,row_version)
                values (?,?,?,?,?,'DRAFT',0)
                """,r.outcomeId(),dept,c,r.strength(),just);}
            catch(DuplicateKeyException e){throw changed();}
        }else{
            requireRevision(old,r.id(),r.version());
            if(db.update("""
                update co_pso_mapping set strength=?,justification=?,status='DRAFT',approved_by=null,row_version=row_version+1
                where id=? and row_version=?
                """,r.strength(),just,old.id(),old.version())!=1)throw changed();
        }
        return byCell(course,dept,r.outcomeId(),c);
    }

    Link approve(long course,String dept,long id,Long version,String actor){
        var old=byId(course,dept,id);
        requireRevision(old,id,version);
        if(old.status().equals("APPROVED"))return old;
        if(db.update("update co_pso_mapping set status='APPROVED',approved_by=?,row_version=row_version+1 where id=? and row_version=?",
                actor,id,old.version())!=1)throw changed();
        return byId(course,dept,id);
    }

    Link delete(long course,String dept,long id,Long version){
        var old=byId(course,dept,id);
        requireRevision(old,id,version);
        if(db.update("delete from co_pso_mapping where id=? and row_version=?",id,old.version())!=1)throw changed();
        return old;
    }

    private static void requireRevision(Link old,Long id,Long version){
        if(old==null||!Objects.equals(id,old.id())||!Objects.equals(version,old.version()))throw changed();
    }

    private static ApiException changed(){ return ApiException.conflict("This CO–PSO record changed. Refresh and review it before trying again."); }
}
