package com.cummins.cotrack.web;

import jakarta.annotation.PostConstruct;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Append-only application audit trail. Callers must pass explicit, non-sensitive transition metadata. */
@Service
public class AuditLog {
    private static final String INDEX = "cotrack_audit_dept_id";
    private static final int MAX_PAGE = 100;
    private static final String COLUMNS = """
        select id, actor_email, department, action_type, record_ref, before_value, after_value,
               reason, occurred_ms
        from cotrack_audit
        """;
    private static final RowMapper<Entry> ENTRY = (rs, row) -> new Entry(
        rs.getLong("id"), rs.getString("actor_email"), rs.getString("department"),
        rs.getString("action_type"), rs.getString("record_ref"), rs.getString("before_value"),
        rs.getString("after_value"), rs.getString("reason"),
        Instant.ofEpochMilli(rs.getLong("occurred_ms"))
    );

    public record Entry(long id, String actor, String department, String action, String recordRef,
                        String beforeValue, String afterValue, String reason, Instant occurredAt) {}
    public record Page(List<Entry> entries, Long nextBeforeId) {}

    private final JdbcTemplate db;

    public AuditLog(JdbcTemplate db) {
        this.db = db;
    }

    @PostConstruct
    void init() {
        db.execute("""
            create table if not exists cotrack_audit (
                id bigint not null auto_increment primary key,
                actor_email varchar(190) not null,
                department varchar(80) not null,
                action_type varchar(80) not null,
                record_ref varchar(190) not null,
                before_value varchar(2000),
                after_value varchar(2000),
                reason varchar(1000),
                occurred_ms bigint not null
            )
            """);
        if (!hasDepartmentIndex()) {
            try {
                db.execute("create index " + INDEX + " on cotrack_audit (department, id)");
            } catch (DataAccessException e) {
                // Another app instance may have created the index while starting up.
                if (!hasDepartmentIndex()) throw e;
            }
        }
    }

    private boolean hasDepartmentIndex() {
        return Boolean.TRUE.equals(db.execute((ConnectionCallback<Boolean>) connection -> {
            DatabaseMetaData metadata = connection.getMetaData();
            String table = metadata.storesUpperCaseIdentifiers()
                ? "COTRACK_AUDIT" : "cotrack_audit";
            try (ResultSet indexes = metadata.getIndexInfo(connection.getCatalog(),
                    connection.getSchema(), table, false, false)) {
                while (indexes.next()) {
                    if (INDEX.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) return true;
                }
            }
            return false;
        }));
    }

    /**
     * Joins the calling transaction, so the record is discarded if the corresponding mutation rolls back.
     * Pass explicit record identifiers/statuses only. Never pass raw requests, serialized entities,
     * credential fields, student records, or session/token values.
     */
    @Transactional
    public void append(String actor, String department, String action, String recordRef,
                       String beforeValue, String afterValue, String reason) {
        String normalizedAction = required(action, 80, "Action").toUpperCase(Locale.ROOT);
        if (!normalizedAction.matches("[A-Z][A-Z0-9_]*")) {
            throw new IllegalArgumentException("Audit action must be an event key");
        }
        db.update("""
            insert into cotrack_audit
              (actor_email, department, action_type, record_ref, before_value, after_value, reason, occurred_ms)
            values (?, ?, ?, ?, ?, ?, ?, ?)
            """,
            required(actor, 190, "Actor"), required(department, 80, "Department"),
            normalizedAction, required(recordRef, 190, "Record reference"),
            value(beforeValue, 2000), value(afterValue, 2000), value(reason, 1000),
            Instant.now().toEpochMilli());
    }

    /** A null department is reserved for authorized system-wide access. */
    @Transactional(readOnly = true)
    public Page page(String department, Long beforeId, int limit) {
        int pageSize = Math.max(1, Math.min(limit, MAX_PAGE));
        long cursor = beforeId == null ? Long.MAX_VALUE : beforeId;
        if (cursor <= 0) throw ApiException.badRequest("The audit cursor must be positive.");
        List<Entry> entries = department == null
            ? db.query(COLUMNS + " where id < ? order by id desc limit ?", ENTRY, cursor, pageSize + 1)
            : db.query(COLUMNS + " where department = ? and id < ? order by id desc limit ?",
                       ENTRY, department, cursor, pageSize + 1);
        if (entries.size() <= pageSize) return new Page(List.copyOf(entries), null);
        List<Entry> page = List.copyOf(entries.subList(0, pageSize));
        return new Page(page, page.getLast().id());
    }

    private static String required(String text, int limit, String label) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Missing audit " + label);
        if (text.trim().length() > limit) throw new IllegalArgumentException("Audit " + label + " is too long");
        return text.trim();
    }

    private static String value(String text, int limit) {
        if (text == null || text.isBlank()) return null;
        String cleaned = text.strip().replaceAll("[\\p{Cc}\\p{Cf}&&[^\\n\\t]]", "");
        if (cleaned.length() <= limit) return cleaned;
        int end = limit - 1;
        if (Character.isHighSurrogate(cleaned.charAt(end - 1))) end--;
        return cleaned.substring(0, end) + "…";
    }
}
