package com.cummins.cotrack.web;

import jakarta.annotation.PostConstruct;
import java.sql.Statement;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.context.annotation.DependsOn;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * An offering uses an existing Course ID, so COs, mappings, assessments, and
 * settings continue to reference the same entity while becoming year-specific.
 * Rows predating this metadata remain addressable through ENTC/LEGACY.
 */
@Service
@DependsOn("entityManagerFactory")
public class AcademicYears {
    public static final String LEGACY_YEAR = "LEGACY";
    public static final String LEGACY_DEPARTMENT = "ENTC";
    public static final String STARTER_YEAR = "2026-2027";
    private static final int LEGACY_START_YEAR = 2025;
    private static final Pattern YEAR_RANGE = Pattern.compile("([1-9][0-9]{3})-([0-9]{2}|[0-9]{4})");
    private static final List<Integer> ALL_SEMESTERS = List.of(1, 2, 3, 4, 5, 6, 7, 8);

    public record Scope(String department, String year, String displayCode, boolean archived) {}
    public record Year(String department, String year, boolean archived, List<Integer> semesters, int offerings) {}
    private record CatalogCourse(long id, String code, String name, String type, String studyYear,
                                 int semester, int credits, int ise, int ese, int practical, int total) {}

    private final JdbcTemplate db;

    public AcademicYears(JdbcTemplate db) { this.db = db; }

    @PostConstruct
    void initialize() {
        db.execute("""
                create table if not exists academic_year (
                  department varchar(80) not null,
                  academic_year varchar(32) not null,
                  archived boolean not null default false,
                  created_at timestamp not null default current_timestamp,
                  primary key (department, academic_year)
                )
                """);
        db.execute("""
                create table if not exists academic_year_semester (
                  department varchar(80) not null,
                  academic_year varchar(32) not null,
                  semester integer not null,
                  primary key (department, academic_year, semester),
                  foreign key (department, academic_year) references academic_year (department, academic_year)
                )
                """);
        db.execute("""
                create table if not exists course_scope (
                  course_id bigint not null primary key,
                  department varchar(80) not null,
                  academic_year varchar(32) not null,
                  display_code varchar(32) not null,
                  unique (department, academic_year, display_code),
                  foreign key (department, academic_year) references academic_year (department, academic_year),
                  foreign key (course_id) references course (id) on delete cascade
                )
                """);
        if (!exists(LEGACY_DEPARTMENT, LEGACY_YEAR)) {
            try {
                db.update("insert into academic_year (department, academic_year) values (?, ?)",
                        LEGACY_DEPARTMENT, LEGACY_YEAR);
            } catch (DuplicateKeyException ignored) {
                // Another app instance initialized the same legacy row.
            }
        }
    }

    public static String normalizeDepartment(String value) {
        String d = value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
        if (!d.matches("[A-Z0-9][A-Z0-9 &_\\-.]{1,79}"))
            throw ApiException.badRequest("Enter a valid department code.");
        return d;
    }

    public static String normalizeYear(String value) {
        String y = value == null ? "" : value.strip().toUpperCase(Locale.ROOT)
                .replace('–', '-').replace('—', '-').replace('‑', '-');
        if (!y.matches("[A-Z0-9][A-Z0-9_-]{0,31}"))
            throw ApiException.badRequest("Enter an academic year such as 2027-28.");
        return y;
    }

    private static Integer calendarStart(String key) {
        var matcher = YEAR_RANGE.matcher(key);
        if (!matcher.matches()) return null;
        int start = Integer.parseInt(matcher.group(1));
        if (start >= 9999) return null;
        String endLabel = matcher.group(2);
        int expected = endLabel.length() == 2 ? (start + 1) % 100 : start + 1;
        return Integer.parseInt(endLabel) == expected ? start : null;
    }

    private Integer semanticStart(String department, String key) {
        if (LEGACY_DEPARTMENT.equals(department) && LEGACY_YEAR.equals(key)) return LEGACY_START_YEAR;
        return calendarStart(key);
    }

    /** Keep the stored ID stable even if a request uses the long or short year label. */
    private String resolveYearKey(String department, String normalized) {
        var keys = db.queryForList("select academic_year from academic_year where department=? order by academic_year",
                String.class, department);
        if (keys.contains(normalized)) return normalized;
        Integer start = semanticStart(department, normalized);
        if (start == null) return null;
        return keys.stream().filter(key -> start.equals(semanticStart(department, key))).findFirst().orElse(null);
    }

    private String requireYearKey(String department, String year) {
        String key = resolveYearKey(department, normalizeYear(year));
        if (key == null) throw ApiException.notFound("Academic year not found for this department.");
        return key;
    }

    /** Called after the catalog seeder. Repeated starts never alter existing offerings. */
    @Transactional
    public void ensureStarterYear() {
        lockArchived(LEGACY_DEPARTMENT, LEGACY_YEAR);
        if (resolveYearKey(LEGACY_DEPARTMENT, STARTER_YEAR) == null)
            create(LEGACY_DEPARTMENT, STARTER_YEAR, LEGACY_YEAR, null);
    }

    /** A unique internal alias; display the canonical code from course_scope to users. */
    public static String internalCode() {
        return "OFF-" + UUID.randomUUID().toString().replace("-", "").substring(0, 28).toUpperCase(Locale.ROOT);
    }

    public Scope scope(long id) {
        return db.query("""
                select coalesce(s.department,'ENTC'),coalesce(s.academic_year,'LEGACY'),
                       coalesce(s.display_code,c.code),y.archived
                from course c left join course_scope s on s.course_id=c.id
                join academic_year y on y.department=coalesce(s.department,'ENTC')
                     and y.academic_year=coalesce(s.academic_year,'LEGACY')
                where c.id=?
                """, (r,n) -> new Scope(r.getString(1), r.getString(2), r.getString(3), r.getBoolean(4)), id)
                .stream().findFirst().orElseThrow(() -> ApiException.notFound("Subject not found."));
    }

    public String department(long id) { return scope(id).department(); }
    public String year(long id) { return scope(id).year(); }
    public boolean archived(long id) { return scope(id).archived(); }
    public String displayCode(long id) { return scope(id).displayCode(); }

    /** Call inside a write transaction to prevent archive and edit from interleaving. */
    public void lockEditable(long id) {
        Scope s = scope(id);
        if (lockArchived(s.department(), s.year()))
            throw ApiException.forbidden("Archived years cannot be changed.");
    }

    private boolean exists(String dept, String year) {
        return !db.queryForList("select academic_year from academic_year where department=? and academic_year=?",
                String.class, dept, year).isEmpty();
    }

    private boolean lockArchived(String dept, String year) {
        return db.queryForList("select archived from academic_year where department=? and academic_year=? for update",
                Boolean.class, dept, year).stream().findFirst()
                .orElseThrow(() -> ApiException.notFound("Academic year not found for this department."));
    }

    private List<Integer> semesters(String department, String year) {
        var configured = db.queryForList("""
                select semester from academic_year_semester
                where department=? and academic_year=? order by semester
                """, Integer.class, department, year);
        return configured.isEmpty() ? ALL_SEMESTERS : configured;
    }

    public List<Year> list(String dept) {
        String sql = """
                select y.department,y.academic_year,y.archived,
                       (select count(*) from course_scope s
                          where s.department=y.department and s.academic_year=y.academic_year)
                       + case when y.department='ENTC' and y.academic_year='LEGACY'
                         then (select count(*) from course c where not exists
                              (select 1 from course_scope s where s.course_id=c.id)) else 0 end
                from academic_year y
                """;
        String order = " order by y.department, case when y.academic_year='LEGACY' then 1 else 0 end, y.academic_year desc";
        record Raw(String department, String year, boolean archived, int offerings) {}
        var rows = db.query(sql + (dept == null ? "" : " where y.department=?") + order,
                (r,n) -> new Raw(r.getString(1),r.getString(2),r.getBoolean(3),r.getInt(4)),
                dept == null ? new Object[0] : new Object[]{normalizeDepartment(dept)});
        return rows.stream().map(y -> new Year(y.department(), y.year(), y.archived(),
                semesters(y.department(), y.year()), y.offerings())).toList();
    }

    @Transactional
    public void register(long id, String dept, String year) {
        register(id, dept, year, db.queryForObject("select code from course where id=?", String.class, id));
    }

    @Transactional
    public void register(long id, String dept, String year, String displayCode) {
        String d = normalizeDepartment(dept), y = requireYearKey(d, year);
        if (lockArchived(d,y)) throw ApiException.forbidden("Archived years cannot be changed.");
        if (displayCode == null || displayCode.isBlank() || displayCode.strip().length() > 32)
            throw ApiException.badRequest("Subject code must be between 1 and 32 characters.");
        Integer semester = db.queryForObject("select semester from course where id=?", Integer.class, id);
        if (!semesters(d,y).contains(semester)) throw ApiException.badRequest("This semester is not enabled for the selected year.");
        String canonical = displayCode.strip().toUpperCase(Locale.ROOT);
        if (LEGACY_DEPARTMENT.equals(d) && LEGACY_YEAR.equals(y)
                && !db.queryForList("""
                       select c.id from course c
                       where c.id<>? and upper(c.code)=?
                         and not exists (select 1 from course_scope s where s.course_id=c.id)
                       """, Long.class, id, canonical).isEmpty())
            throw new ApiException(HttpStatus.CONFLICT, "This subject code is already used in the selected year.");
        try {
            db.update("insert into course_scope (course_id,department,academic_year,display_code) values (?,?,?,?)",
                    id,d,y,canonical);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT, "This subject code is already used in the selected year.");
        }
    }

    @Transactional
    public Year create(String dept, String year, String sourceYear, List<Integer> requestedSemesters) {
        String d = normalizeDepartment(dept), y = normalizeYear(year);
        if (LEGACY_YEAR.equals(y)) throw ApiException.badRequest("LEGACY is reserved for existing records.");
        if (calendarStart(y) == null)
            throw ApiException.badRequest("Enter two consecutive calendar years, such as 2027-2028 or 2027-28.");
        // Serialize year creation so concurrent short and long aliases cannot both be inserted.
        lockArchived(LEGACY_DEPARTMENT, LEGACY_YEAR);
        if (resolveYearKey(d, y) != null)
            throw new ApiException(HttpStatus.CONFLICT, "That academic year already exists in this department.");
        if (requestedSemesters != null && (requestedSemesters.isEmpty()
                || requestedSemesters.stream().anyMatch(s -> s == null || !ALL_SEMESTERS.contains(s))
                || new HashSet<>(requestedSemesters).size() != requestedSemesters.size()))
            throw ApiException.badRequest("Select at least one distinct semester from 1 to 8.");
        var configured = requestedSemesters == null ? ALL_SEMESTERS
                : requestedSemesters.stream().sorted().toList();
        String source = sourceYear == null || sourceYear.isBlank() ? null : requireYearKey(d, sourceYear);
        try {
            db.update("insert into academic_year (department,academic_year) values (?,?)", d,y);
        } catch (DuplicateKeyException ex) {
            throw new ApiException(HttpStatus.CONFLICT,"That academic year already exists in this department.");
        }
        for (int s : configured) db.update("insert into academic_year_semester values (?,?,?)", d,y,s);
        int count = 0;
        if (source != null) {
            var rows = catalog(d, source);
            for (var c : rows) {
                if (!configured.contains(c.semester())) continue;
                long id = cloneCourse(c);
                register(id,d,y,c.code());
                db.update("""
                        insert into course_outcome (course_id,co_number,description,bloom_levels,placeholder)
                        select ?,co_number,description,bloom_levels,placeholder
                          from course_outcome where course_id=?
                        """, id,c.id());
                count++;
            }
        }
        return new Year(d,y,false,configured,count);
    }

    private List<CatalogCourse> catalog(String dept, String year) {
        return db.query("""
                select c.id,coalesce(s.display_code,c.code),c.name,c.course_type,c.study_year,
                       c.semester,c.credits,c.ise_marks,c.ese_marks,c.pr_or_marks,c.total_marks
                from course c left join course_scope s on s.course_id=c.id
                where coalesce(s.department,'ENTC')=? and coalesce(s.academic_year,'LEGACY')=?
                order by c.semester,c.id
                """, (r,n) -> new CatalogCourse(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),
                r.getString(5),r.getInt(6),r.getInt(7),r.getInt(8),r.getInt(9),r.getInt(10),r.getInt(11)),
                dept,year);
    }

    private long cloneCourse(CatalogCourse c) {
        var key = new GeneratedKeyHolder();
        db.update(connection -> {
            var stmt = connection.prepareStatement("""
                    insert into course (code,name,course_type,study_year,semester,credits,
                                        ise_marks,ese_marks,pr_or_marks,total_marks)
                    values (?,?,?,?,?,?,?,?,?,?)
                    """, Statement.RETURN_GENERATED_KEYS);
            stmt.setString(1,internalCode());
            stmt.setString(2,c.name());
            stmt.setString(3,c.type());
            stmt.setString(4,c.studyYear());
            stmt.setInt(5,c.semester());
            stmt.setInt(6,c.credits());
            stmt.setInt(7,c.ise());
            stmt.setInt(8,c.ese());
            stmt.setInt(9,c.practical());
            stmt.setInt(10,c.total());
            return stmt;
        }, key);
        return Objects.requireNonNull(key.getKey(),"Course insert did not return an ID").longValue();
    }

    @Transactional
    public void archive(String dept, String year, boolean archive) {
        String d = normalizeDepartment(dept), y = requireYearKey(d, year);
        lockArchived(d,y);
        db.update("update academic_year set archived=? where department=? and academic_year=?", archive,d,y);
    }

    @Transactional
    public String deleteYear(String dept, String year) {
        String d = normalizeDepartment(dept);
        String y = requireYearKey(d, year);
        if (LEGACY_YEAR.equals(y)) {
            throw ApiException.badRequest("LEGACY cannot be deleted.");
        }
        lockArchived(d, y);

        List<Long> courseIds = db.queryForList("""
                select course_id from course_scope
                where department=? and academic_year=?
                """, Long.class, d, y);

        if (!courseIds.isEmpty()) {
            String placeholders = String.join(",", Collections.nCopies(courseIds.size(), "?"));
            Object[] ids = courseIds.toArray();

            db.update("delete from mark_entry where course_id in (" + placeholders + ")", ids);
            db.update(
                "delete from co_po_mapping where outcome_id in (" +
                "select id from course_outcome where course_id in (" + placeholders + "))",
                ids
            );
            db.update(
                "delete from co_pso_mapping where outcome_id in (" +
                "select id from course_outcome where course_id in (" + placeholders + "))",
                ids
            );
            db.update("delete from course_outcome where course_id in (" + placeholders + ")", ids);
            db.update("delete from assessment_requirement where course_id in (" + placeholders + ")", ids);
            db.update("delete from subject_finalization where course_id in (" + placeholders + ")", ids);
            db.update("delete from submission_workflow where course_id in (" + placeholders + ")", ids);
            db.update("delete from teaching_assignment where course_id in (" + placeholders + ")", ids);
            db.update("delete from teaching_subject_access where course_id in (" + placeholders + ")", ids);
            db.update("delete from subject_role_assignment where course_id in (" + placeholders + ")", ids);
            db.update("delete from subject_coordinator_assignment where course_id in (" + placeholders + ")", ids);
            db.update("delete from subject_oversight_division where course_id in (" + placeholders + ")", ids);
            db.update("delete from assignment_history where course_id in (" + placeholders + ")", ids);
            db.update("delete from course where id in (" + placeholders + ")", ids);
        }

        db.update("delete from course_scope where department=? and academic_year=?", d, y);
        db.update("delete from academic_year_semester where department=? and academic_year=?", d, y);
        db.update("delete from academic_year where department=? and academic_year=?", d, y);
        return y;
    }
}