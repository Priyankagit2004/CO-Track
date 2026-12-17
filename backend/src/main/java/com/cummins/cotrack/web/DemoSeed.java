package com.cummins.cotrack.web;

import java.util.*;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Opt-in H2-only demonstration. Never runs under the normal deployment profiles. */
@Component @Profile("demo") @Order(Integer.MAX_VALUE)
class DemoSeed implements ApplicationRunner {
    private final Access a;
    private final AcademicYears years;
    @Value("${COTRACK_DEMO_PASSWORD:}") String password;
    @Value("${spring.datasource.url:}") String datasource;
    DemoSeed(Access a,AcademicYears years){this.a=a;this.years=years;}

    @Override @Transactional public void run(ApplicationArguments args){
        if(!datasource.startsWith("jdbc:h2:")||password.length()<12||password.length()>128)
            throw new IllegalStateException("The demo profile requires H2 and COTRACK_DEMO_PASSWORD (12–128 characters)");
        a.lockAccountChanges();
        final String marker="co-track-demo-v1";
        if(a.db.queryForObject("select count(*) from access_write_lock where lock_name=?",Integer.class,marker)>0)return;

        final String teacherA="teacher.a@example.invalid",teacherB="teacher.b@example.invalid",teacherP="teacher.p@example.invalid",
                     coordinator="coordinator@example.invalid",chair="chair@example.invalid";
        var entries=List.of(
            new Person("department.admin@example.invalid","Demo Department Admin","DEPARTMENT_ADMIN"),
            new Person("hod@example.invalid","Demo HOD","HOD"),
            new Person(chair,"Demo Chairperson","CHAIRPERSON"),
            new Person(coordinator,"Demo Subject Coordinator","SUBJECT_COORDINATOR"),
            new Person(teacherA,"Demo Teacher A","TEACHER"),
            new Person(teacherB,"Demo Teacher B","TEACHER"),
            new Person(teacherP,"Demo Teacher P","TEACHER"));
        for(Person p:entries){
            if(a.db.queryForObject("select count(*) from faculty_account where email=?",Integer.class,p.email())!=0)
                throw new IllegalStateException("The demo is only safe with a fresh H2 copy; a demo email already exists");
        }
        for(Person p:entries){
            a.db.update("insert into faculty_account (email,name,password_hash,role,active,department) values(?,?,?,?,?,?)",p.email(),p.name(),Access.hash(password),p.role(),true,"ENTC");
            a.db.update("insert into faculty_role (email,role) values(?,?)",p.email(),p.role());
        }
        var ids=a.db.queryForList("""
            select c.id from course c where c.ise_marks>0 and c.ese_marks>0
            and not exists(select 1 from teaching_assignment t where t.course_id=c.id)
            and not exists(select 1 from subject_role_assignment s where s.course_id=c.id)
            and not exists(select 1 from mark_entry m where m.course_id=c.id)
            and not exists(select 1 from course_scope s where s.course_id=c.id)
            order by c.semester,c.code
            """,Long.class);
        if(!ids.isEmpty()&&!years.archived(ids.getFirst())){
            long id=ids.getFirst();years.lockEditable(id);a.lockCourse(id);
            a.db.update("insert into teaching_assignment (course_id,division,email,chair,can_edit) values(?,?,?,?,?)",id,"A",teacherA,false,true);
            a.db.update("insert into teaching_assignment (course_id,division,email,chair,can_edit) values(?,?,?,?,?)",id,"B",teacherB,false,false);
            a.db.update("insert into teaching_assignment (course_id,division,email,chair,can_edit) values(?,?,?,?,?)",id,"P",teacherP,false,false);
            a.db.update("insert into subject_role_assignment (course_id,role,email,can_approve) values(?,?,?,?)",id,"SUBJECT_COORDINATOR",coordinator,true);
            a.db.update("insert into subject_role_assignment (course_id,role,email,can_approve) values(?,?,?,?)",id,"CHAIRPERSON",chair,false);
        }
        a.db.update("insert into access_write_lock (lock_name) values(?)",marker);
    }
    record Person(String email,String name,String role){}
}
