package com.cummins.cotrack;

import com.fasterxml.jackson.databind.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={
    "spring.datasource.url=jdbc:h2:mem:workflows;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
    "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.datasource.username=sa",
    "spring.datasource.password=",
    "spring.jpa.hibernate.ddl-auto=create-drop",
    "COTRACK_ADMIN_EMAIL=admin@example.invalid",
    "COTRACK_ADMIN_PASSWORD=Test-only-Password-4939"
})
@AutoConfigureMockMvc
class WorkflowTest {
    private static final String PASSWORD="Test-only-Password-4939";
    private static final String HEADER="X-CO-Track-Request";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    record Token(MockHttpSession session,String name,String value){}
    private Token token(MockHttpSession session)throws Exception{
        var r=get("/api/account/csrf");if(session!=null)r.session(session);
        var res=mvc.perform(r).andExpect(status().isOk()).andReturn();
        var j=json.readTree(res.getResponse().getContentAsByteArray());
        return new Token((MockHttpSession)res.getRequest().getSession(false),j.path("headerName").asText(),j.path("token").asText());
    }
    private ResultActions call(MockHttpServletRequestBuilder r,MockHttpSession s,Object body)throws Exception{
        var probe=r.buildRequest(new org.springframework.mock.web.MockServletContext());
        if(!Set.of("GET","HEAD","OPTIONS").contains(probe.getMethod())){
            var t=token(s);r.header(HEADER,"1").header(t.name,t.value);s=t.session;
        }
        if(s!=null)r.session(s);
        if(body!=null)r.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body));
        return mvc.perform(r);
    }
    private JsonNode result(ResultActions ra)throws Exception{
        return json.readTree(ra.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray());
    }
    private MockHttpSession login(String email,String pass)throws Exception{
        return (MockHttpSession)call(post("/api/account/login"),null,Map.of("email",email,"password",pass))
            .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }
    private void create(MockHttpSession admin,String email,String d,String... roles)throws Exception{
        call(post("/api/account/faculty"),admin,Map.of("email",email,"name",email.substring(0,email.indexOf('@')),"password",PASSWORD,"roles",List.of(roles),"department",d))
            .andExpect(status().isOk());
    }
    private ResultActions upload(long id,String division,String name,String marks,MockHttpSession session)throws Exception{
        var file=new MockMultipartFile("file","marks.csv","text/csv",("MAX_MARKS,,10\r\nRoll No,Student Name,CO1\r\n001,\""+name+"\","+marks+"\r\n").getBytes(StandardCharsets.UTF_8));
        return call(multipart("/api/courses/"+id+"/marks").file(file).param("assessment","T1").param("division",division),session,null);
    }
    private Map<String,Object> assignment(String div,String email,boolean coord,boolean chair,boolean edit){
        return Map.of("division",div,"email",email,"chair",chair,"coordinator",coord,"canEdit",edit,"canApprove",false,"canUpload",!coord);
    }
    private JsonNode course(MockHttpSession user,String dept,String year,String code)throws Exception{
        return result(call(post("/api/courses").param("department",dept).param("academicYear",year),user,
            Map.of("code",code,"name","Synthetic test subject","courseType","Theory","year","SY","semester",3,"credits",3,"iseMarks",20,"eseMarks",0,"prOrMarks",0,"outcomes",List.of("Analyze a sample circuit"))));
    }

    @Test void admissionsRolesCourseIsolationAndAudit()throws Exception{
        String a="alpha@example.test",b="beta@example.test",c="gamma@example.test",h="hod@example.test",t="scheduler@example.test",f="other@example.test",z="chair@example.test",s="delegate@example.test";
        var root=login("admin@example.invalid",PASSWORD);
        create(root,t,"ENTC","DEPARTMENT_ADMIN");
        create(root,f,"CSE","DEPARTMENT_ADMIN");
        create(root,s,"ENTC","SUPER_ADMIN");
        var admin=login(t,PASSWORD);var other=login(f,PASSWORD);var newRoot=login(s,PASSWORD);
        call(put("/api/account/faculty/admin@example.invalid/access"),root,Map.of("active",false)).andExpect(status().isBadRequest());
        call(put("/api/account/faculty/"+s+"/access"),admin,Map.of("active",false)).andExpect(status().isForbidden());
        call(post("/api/account/faculty"),admin,Map.of("email","forbidden@example.test","name","Blocked","department","CSE","roles",List.of("TEACHER"),"password",PASSWORD)).andExpect(status().isForbidden());
        create(admin,a,"ENTC","TEACHER");
        create(admin,b,"ENTC","TEACHER");
        create(admin,c,"ENTC","TEACHER","SUBJECT_COORDINATOR");
        create(admin,h,"ENTC","HOD","TEACHER");
        create(admin,z,"ENTC","CHAIRPERSON","TEACHER");
        var teacher=login(a,PASSWORD);var teacherB=login(b,PASSWORD);var coordinator=login(c,PASSWORD);var hod=login(h,PASSWORD);var chair=login(z,PASSWORD);
        call(get("/api/courses"),null,null).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/account/logout").session(teacher).header(HEADER,"1")).andExpect(status().isForbidden());
        call(put("/api/account/workspace"),teacher,Map.of("role","HOD")).andExpect(status().isForbidden());
        call(get("/api/account/me"),coordinator,null).andExpect(jsonPath("$.role").value("SUBJECT_COORDINATOR"));

        call(post("/api/academic-years"),admin,Map.of("year","2027-28","semesters",List.of(3))).andExpect(status().isOk());
        call(post("/api/academic-years"),other,Map.of("year","2027-28","semesters",List.of(3))).andExpect(status().isOk());
        var d=course(admin,"ENTC","2027-28","TEST101");
        long id=d.path("course").path("id").asLong(),co=d.path("outcomes").get(0).path("id").asLong();
        assertEquals("TEST101",d.path("course").path("code").asText());
        long outsider=course(other,"CSE","2027-28","TEST101").path("course").path("id").asLong();
        var base="/api/courses/"+id;var assigned="/api/account/assignments/"+id;
        call(get(base),teacher,null).andExpect(status().isForbidden());
        call(get("/api/courses/"+outsider),hod,null).andExpect(status().isForbidden());
        call(get(base+"/marks"),other,null).andExpect(status().isForbidden());
        call(post(assigned),admin,List.of(assignment("A",a,false,false,false),assignment("P",a,false,false,false),
            assignment("B",b,false,false,true))).andExpect(status().isOk());
        call(put("/api/account/subject-roles/"+id),admin,List.of(Map.of("role","SUBJECT_COORDINATOR","email",c,"canMap",true),Map.of("role","CHAIRPERSON","email",z)))
            .andExpect(status().isOk());
        call(get("/api/courses"),teacher,null).andExpect(jsonPath("$.length()").value(1));
        call(get("/api/account/permissions/"+id),teacher,null).andExpect(jsonPath("$.divisions.length()").value(2));
        call(get("/api/account/progress/"+id),teacher,null).andExpect(jsonPath("$.assignments.length()").value(2));
        call(put("/api/account/requirements/"+id),admin,List.of("T1")).andExpect(status().isOk());
        var m=result(call(put("/api/mappings"),teacherB,Map.of("outcomeId",co,"po","PO1","strength",3,"justification","Test")));
        long mid=m.path("mappingId").asLong(), version=m.path("version").asLong();
        call(put("/api/mappings"),teacher,Map.of("outcomeId",co,"po","PO1","mappingId",mid,"version",version,"strength",2)).andExpect(status().isForbidden());
        call(post("/api/mappings/"+mid+"/approve").param("version",Long.toString(version)),hod,null).andExpect(status().isForbidden());
        call(post("/api/mappings/"+mid+"/approve").param("version",Long.toString(version)),chair,null).andExpect(status().isForbidden());
        call(post("/api/mappings/"+mid+"/approve").param("version",Long.toString(version)),coordinator,null).andExpect(status().isOk());
        call(put("/api/mappings"),teacherB,Map.of("outcomeId",co,"po","PO1","mappingId",mid,"version",version,"strength",2)).andExpect(status().isConflict());
        call(get(base+"/mappings"),teacher,null).andExpect(jsonPath("$.approvedCount").value(1));
        upload(id,"A","Alpha, Test","10",teacher).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        upload(id,"P","Alpha P","0",teacher).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        upload(id,"A","Beta","8",teacherB).andExpect(status().isForbidden());
        upload(id,"B","Beta","AB",teacherB).andExpect(status().isOk()).andExpect(jsonPath("$.success").value(true));
        upload(id,"A","HOD","3",hod).andExpect(status().isForbidden());
        call(get(base+"/marks").param("division","B"),teacher,null).andExpect(status().isForbidden());
        call(get(base+"/attainment").param("division","A"),teacher,null).andExpect(status().isOk()).andExpect(jsonPath("$.poAttainment[0].attainment").value(3.0));
        call(get(base+"/report.xlsx").param("division","B"),teacher,null).andExpect(status().isForbidden());
        call(get(base+"/report.pdf").param("division","A"),teacher,null).andExpect(status().isOk());
        call(get(base+"/report.xlsx").param("division","A"),teacher,null).andExpect(status().isOk());

        call(get(base+"/attainment"),hod,null).andExpect(status().isOk());
        call(get(base+"/pso"),hod,null).andExpect(jsonPath("$.canEdit").value(false));
        String submissions=base+"/submissions";
        call(put(submissions),teacher,Map.of("action","submit","division","A","assessment","T1")).andExpect(jsonPath("$.status").value("SUBMITTED"));
        upload(id,"A","Changed","3",teacher).andExpect(status().isConflict());
        call(put(submissions),coordinator,Map.of("action","review","division","A","assessment","T1")).andExpect(jsonPath("$.status").value("UNDER_REVIEW"));
        call(put(submissions),coordinator,Map.of("action","finalize","division","A","assessment","T1")).andExpect(jsonPath("$.status").value("FINALIZED"));
        call(put(submissions),coordinator,Map.of("action","reopen","division","A","assessment","T1")).andExpect(status().isBadRequest());
        call(put(submissions),coordinator,Map.of("action","reopen","division","A","assessment","T1","reason","Verified upload correction")).andExpect(jsonPath("$.status").value("DRAFT"));
        call(put(base+"/mapping-finalization"),coordinator,Map.of("action","finalize")).andExpect(jsonPath("$.finalized").value(true));
        call(put("/api/mappings"),teacherB,Map.of("outcomeId",co,"po","PO2","strength",2)).andExpect(status().isConflict());
        call(put(base+"/mapping-finalization"),coordinator,Map.of("action","reopen","reason","Review requested")).andExpect(jsonPath("$.finalized").value(false));

        call(post(assigned),admin,List.of(assignment("A",b,false,false,true),assignment("P",a,false,false,false))).andExpect(status().isOk());
        call(get("/api/account/assignment-history/"+id),admin,null).andExpect(jsonPath("$[?(@.division=='A')].email").value(org.hamcrest.Matchers.hasItem(a)));
        call(get(base+"/marks").param("division","A"),teacher,null).andExpect(status().isForbidden());
        call(get("/api/account/progress/"+id),hod,null).andExpect(jsonPath("$.uploads[?(@.division=='A')].uploaded_by").value(org.hamcrest.Matchers.hasItem(a)));
        call(get("/api/audit"),hod,null).andExpect(status().isForbidden());
        call(get("/api/audit").param("department","CSE"),admin,null).andExpect(status().isForbidden());
        var audit=result(call(get("/api/audit"),newRoot,null));
        assertTrue(audit.path("entries").size()>5);assertFalse(audit.toString().contains(PASSWORD));assertFalse(audit.toString().contains("Alpha, Test"));

        call(put("/api/account/faculty/"+b+"/access"),admin,Map.of("active",false)).andExpect(status().isOk());
        call(get("/api/account/me"),teacherB,null).andExpect(status().isUnauthorized());
        call(post("/api/account/login"),null,Map.of("email",b,"password",PASSWORD)).andExpect(status().isUnauthorized());
        call(put("/api/account/faculty/"+b+"/access"),admin,Map.of("active",true)).andExpect(status().isOk());
        var restored=login(b,PASSWORD);
        call(put("/api/account/faculty/"+b+"/password"),admin,Map.of("next","Replacement-demo-4939")).andExpect(status().isOk());
        call(get("/api/account/me"),restored,null).andExpect(status().isUnauthorized());
        login(b,"Replacement-demo-4939");
        call(post("/api/account/role-transfer"),admin,Map.of("role","HOD","from",h,"to",a,"reason","Academic handover")).andExpect(status().isOk());
        call(get("/api/account/me"),hod,null).andExpect(status().isUnauthorized());
        var formerHod=login(h,PASSWORD);
        call(get(base),formerHod,null).andExpect(status().isForbidden());
        call(get("/api/account/me"),teacher,null).andExpect(status().isUnauthorized());
        var newlyAppointed=login(a,PASSWORD);
        call(get("/api/account/me"),newlyAppointed,null).andExpect(jsonPath("$.role").value("HOD"));
        call(put("/api/account/workspace"),newlyAppointed,Map.of("role","TEACHER")).andExpect(status().isOk());

        call(put("/api/academic-years/2027-28/archive"),admin,Map.of("archived",true)).andExpect(status().isOk());
        upload(id,"P","Archived","1",newlyAppointed).andExpect(status().isForbidden());
        call(get(base+"/attainment").param("division","P"),newlyAppointed,null).andExpect(status().isOk());
        call(post("/api/academic-years"),admin,Map.of("year","2028-29","sourceYear","2027-28","semesters",List.of(3))).andExpect(status().isOk());
        var scopes=result(call(get("/api/course-scopes"),admin,null));assertTrue(scopes.toString().contains("2028-29"));
        call(put("/api/account/faculty/admin@example.invalid/access"),newRoot,Map.of("active",false)).andExpect(status().isOk());
        call(get("/api/account/me"),root,null).andExpect(status().isUnauthorized());
    }
}
