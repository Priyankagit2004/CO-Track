package com.cummins.cotrack.service;

import com.cummins.cotrack.model.*;
import jakarta.persistence.OptimisticLockException;
import org.hibernate.SessionFactory;
import org.hibernate.StaleStateException;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import java.sql.DriverManager;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class MappingVersionPersistenceTest {
    private SessionFactory schema(String jdbc, String action) {
        return new Configuration()
                .addAnnotatedClass(Course.class)
                .addAnnotatedClass(CourseOutcome.class)
                .addAnnotatedClass(ProgramOutcome.class)
                .addAnnotatedClass(CoPoMapping.class)
                .setProperty("hibernate.connection.url", jdbc)
                .setProperty("hibernate.connection.username", "sa")
                .setProperty("hibernate.hbm2ddl.auto", action)
                .buildSessionFactory();
    }

    @Test void existingMappingIsRetainedAndConcurrentWriteIsRejected() throws Exception {
        String jdbc = "jdbc:h2:mem:mapping-" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1";
        Long id;
        try (var original = schema(jdbc, "create"); var s = original.openSession()) {
            var tx = s.beginTransaction();
            var c = new Course();
            c.setCode("MAP");
            c.setName("Mapping sample");
            c.setCourseType("Theory");
            c.setSemester(3);
            c.setYear("SY");
            s.persist(c);
            var co = new CourseOutcome();
            co.setCourse(c);
            co.setCoNumber(1);
            co.setDescription("Analyze a circuit");
            s.persist(co);
            var po = new ProgramOutcome();
            po.setCode("PO1");
            po.setNumber(1);
            po.setTitle("Fundamentals");
            po.setDescription("Description");
            s.persist(po);
            var m = new CoPoMapping();
            m.setOutcome(co);
            m.setPo(po);
            m.setStrength(2);
            m.setJustification("Retain this legacy mapping");
            s.persist(m);
            tx.commit();
            id = m.getId();
        }
        // Emulate the older release without a version column on an already populated table.
        try (var conn = DriverManager.getConnection(jdbc, "sa", ""); var statement = conn.createStatement()) {
            statement.executeUpdate("alter table co_po_mapping drop column row_version");
        }
        try (var upgraded = schema(jdbc, "update"); var first = upgraded.openSession(); var second = upgraded.openSession()) {
            var firstTx = first.beginTransaction();
            var secondTx = second.beginTransaction();
            var firstCell = first.find(CoPoMapping.class, id);
            var secondCell = second.find(CoPoMapping.class, id);
            assertEquals(0L, firstCell.getVersion());
            assertEquals("Retain this legacy mapping", firstCell.getJustification());
            firstCell.setStrength(3);
            firstTx.commit();
            assertEquals(1L, firstCell.getVersion());
            secondCell.setStrength(1);
            var failure = assertThrows(RuntimeException.class, second::flush);
            assertTrue(failure instanceof OptimisticLockException || failure instanceof StaleStateException
                    || failure.getCause() instanceof StaleStateException, failure.toString());
            secondTx.rollback();
            try (var verifier = upgraded.openSession()) {
                assertEquals(3, verifier.find(CoPoMapping.class, id).getStrength());
            }
        }
    }
}
