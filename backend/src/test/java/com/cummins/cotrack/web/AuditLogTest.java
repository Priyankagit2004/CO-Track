package com.cummins.cotrack.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

class AuditLogTest {
    private static final String ACTOR = "admin@example.invalid";

    @Test
    void appendPaginationScopeAndRollback() {
        var ds = new DriverManagerDataSource(
            "jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1",
            "sa", "");
        var audit = new AuditLog(new JdbcTemplate(ds));
        audit.init();
        audit.init(); // Existing data and index survive subsequent startups.
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        tx.executeWithoutResult(status -> {
            audit.append(ACTOR, "ENTC", "ACCOUNT_CREATED", "teacher@example.invalid", null, "ACTIVE", null);
            audit.append(ACTOR, "COMP", "ACCOUNT_CREATED", "other@example.invalid", null, "ACTIVE", null);
            audit.append(ACTOR, "ENTC", "ACCESS_REVOKED", "teacher@example.invalid", "ACTIVE", "INACTIVE", null);
        });
        tx.executeWithoutResult(status -> {
            audit.append(ACTOR, "ENTC", "ASSIGNMENT_REMOVED", "subject:1", null, null, null);
            status.setRollbackOnly();
        });

        AuditLog.Page latest = audit.page("ENTC", null, 1);
        assertEquals(1, latest.entries().size());
        AuditLog.Entry revoked = latest.entries().getFirst();
        assertEquals("ACCESS_REVOKED", revoked.action());
        assertEquals("ACTIVE", revoked.beforeValue());
        assertEquals("INACTIVE", revoked.afterValue());
        assertEquals(revoked.id(), latest.nextBeforeId());
        assertFalse(revoked.occurredAt().isAfter(Instant.now()));

        AuditLog.Page older = audit.page("ENTC", latest.nextBeforeId(), 1);
        assertEquals("ACCOUNT_CREATED", older.entries().getFirst().action());
        assertNull(older.nextBeforeId());
        assertEquals(3, audit.page(null, null, 100).entries().size());
        assertTrue(audit.page("UNASSIGNED", null, 100).entries().isEmpty());
        assertThrows(IllegalArgumentException.class,
            () -> audit.append(ACTOR, "", "INVALID", "subject:1", null, null, null));
        assertThrows(ApiException.class, () -> audit.page(null, 0L, 100));
    }
}
