package com.cummins.cotrack.web;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

class PsoMappingsTest {
    @Test void departmentAndOfferingIsolationAndStaleWrites() {
        var source=new DriverManagerDataSource("jdbc:h2:mem:pso-"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
        var db=new JdbcTemplate(source);
        db.execute("create table course_outcome(id bigint primary key,course_id bigint not null,co_number int,description varchar(1000))");
        db.update("insert into course_outcome values(11,1,1,'Analyze a circuit'),(21,2,1,'Analyze a circuit')");
        var pso=new PsoMappings(db);
        pso.initialize();
        assertTrue(pso.catalog("ENTC",1,false,false).isEmpty());
        var definition=pso.define("ENTC",new PsoMappings.Definition("PSO1","Department test outcome",true,null));
        pso.define("OTHER",new PsoMappings.Definition("PSO1","Other department outcome",true,null));
        var link=pso.update(1,"ENTC",new PsoMappings.Change(11,"PSO1",2,"Example rationale",null,null));
        assertEquals(0,link.version());
        assertEquals("DRAFT",link.status());
        assertTrue(pso.links(2,"ENTC").isEmpty());
        assertTrue(pso.links(1,"OTHER").isEmpty());
        assertEquals(404,assertThrows(ApiException.class,()->pso.update(2,"ENTC",new PsoMappings.Change(11,"PSO1",2,"Bad scope",null,null))).getStatus().value());
        var approved=pso.approve(1,"ENTC",link.id(),link.version(),"coordinator@example.test");
        assertEquals("APPROVED",approved.status());
        assertEquals(409,assertThrows(ApiException.class,()->pso.update(1,"ENTC",new PsoMappings.Change(11,"PSO1",1,"Stale edit",link.id(),link.version()))).getStatus().value());
        assertEquals(409,assertThrows(ApiException.class,()->pso.define("ENTC",new PsoMappings.Definition("PSO1","Overwrite historical title",true,definition.version()))).getStatus().value());
        pso.define("ENTC",new PsoMappings.Definition("PSO1",definition.title(),false,definition.version()));
        assertFalse(pso.catalog("ENTC",1,false,true).getFirst().active());
        assertTrue(pso.catalog("ENTC",2,false,false).isEmpty());
        assertEquals(409,assertThrows(ApiException.class,()->pso.delete(1,"ENTC",approved.id(),link.version())).getStatus().value());
        assertEquals(1,pso.links(1,"ENTC").size());
    }
}
