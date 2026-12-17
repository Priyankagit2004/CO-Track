package com.cummins.cotrack.web;

import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import com.cummins.cotrack.service.MarksService;

@RestController
@RequestMapping("/api/account")
public class AccountController {
    private final Access a;
    private final MarksService marks;
    private final AcademicYears years;
    private final AuditLog audit;
    private final String dummy = Access.hash(UUID.randomUUID().toString());
    private final Map<String, Window> failures = new ConcurrentHashMap<>();

    record Window(long since, int count) {}

    public AccountController(Access a, MarksService marks, AcademicYears years, AuditLog audit) {
        this.a = a;
        this.marks = marks;
        this.years = years;
        this.audit = audit;
    }

    record Credentials(String email, String password) {}
    record Faculty(String email, String name, String role, List<String> roles, String department, String password) {}
    record Assignment(String division, String email, boolean chair, boolean coordinator, boolean canEdit, boolean canApprove, Boolean canUpload, LocalDate effectiveFrom, LocalDate effectiveUntil) {}
    record SubjectRole(String role, String email, boolean canApprove, Boolean canMap, LocalDate effectiveFrom, LocalDate effectiveUntil, List<String> divisions) {}
    record Transfer(String from, String to, String role, String reason) {}
    record Status(Boolean active, String role, List<String> roles) {}
    record Password(String current, String next) {}
    record Workspace(String role) {}

    @GetMapping("/csrf")
    public ResponseEntity<Map<String, String>> csrf(CsrfToken csrf) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of("token", csrf.getToken(), "headerName", csrf.getHeaderName()));
    }

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Credentials b) {
        String e;
        try {
            e = Access.normalizeEmail(b.email());
        } catch (ApiException ex) {
            throw ApiException.unauthorized("Invalid email or password");
        }
        long now = System.currentTimeMillis();
        String ip = Access.request().getRemoteAddr();
        String key = ip + "|" + e;
        if (failures.size() > 4096) {
            failures.entrySet().removeIf(entry -> now - entry.getValue().since() > 300_000);
        }
        if (failures.size() > 8192) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Try again in a few minutes");
        }
        if (limited(key, now, 8) || limited(ip, now, 40)) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Too many sign-in attempts. Try again in a few minutes.");
        }
        var rows = a.db.queryForList("select password_hash,session_version from faculty_account where email=? and active=true", e);
        var r = rows.isEmpty() ? Map.<String, Object>of() : rows.getFirst();
        String hash = (String) r.getOrDefault("password_hash", dummy);
        if (!Access.matches(b.password(), hash) || r.isEmpty()) {
            fail(key, now);
            fail(ip, now);
            throw ApiException.unauthorized("Invalid email or password");
        }
        failures.remove(key);
        if (!hash.startsWith("{bcrypt-sha256}") && b.password().length() >= 12) {
            a.db.update("update faculty_account set password_hash=? where email=? and password_hash=?", Access.hash(b.password()), e, hash);
        }
        var old = Access.request().getSession(false);
        if (old != null) {
            old.invalidate();
        }
        var session = Access.request().getSession();
        session.setAttribute("email", e);
        session.setAttribute("version", ((Number) r.get("session_version")).longValue());
        return me();
    }

    private boolean limited(String k, long now, int limit) {
        var w = failures.get(k);
        return w != null && now - w.since() < 300_000 && w.count() >= limit;
    }

    private void fail(String k, long now) {
        failures.compute(k, (ignoredKey, w) -> w == null || now - w.since() > 300_000 ? new Window(now, 1) : new Window(w.since(), w.count() + 1));
    }

    @GetMapping("/me")
    public Map<String, Object> me() {
        return a.identity().profile();
    }

    @PutMapping("/workspace")
    public Map<String, Object> workspace(@RequestBody Workspace b) {
        var user = a.identity();
        if (b.role() == null || !user.roles().contains(b.role())) {
            throw ApiException.forbidden("Workspace not assigned");
        }
        Access.request().getSession(false).setAttribute("workspace", b.role());
        return me();
    }

    @PostMapping("/logout")
    public void logout() {
        var s = Access.request().getSession(false);
        if (s != null) {
            s.invalidate();
        }
    }

    private Access.Identity admin() {
        a.require("SUPER_ADMIN", "DEPARTMENT_ADMIN");
        return a.identity();
    }

    private boolean superAdmin(Access.Identity u) {
        return "SUPER_ADMIN".equals(u.role());
    }

    private Map<String, Object> target(Access.Identity u, String e) {
        var row = a.db.queryForList("select email,name,department,active from faculty_account where email=?", e)
                .stream()
                .findFirst()
                .orElseThrow(() -> ApiException.notFound("Faculty account not found"));
        if (!superAdmin(u) && (!u.department().equals(row.get("department")) || a.roles(e).contains("SUPER_ADMIN"))) {
            throw ApiException.forbidden("Account is outside your administration scope");
        }
        return row;
    }

    private String other(Access.Identity u, String raw) {
        String e = Access.normalizeEmail(raw);
        if (e.equals(u.email())) {
            throw ApiException.badRequest("You cannot change your own access here");
        }
        return e;
    }

    private List<String> validateRoles(Access.Identity u, List<String> rawRoles, String singleRole) {
        var requested = rawRoles != null ? rawRoles : singleRole != null ? List.of(singleRole) : List.<String>of();
        if (requested.isEmpty() || new HashSet<>(requested).size() != requested.size() || requested.stream().anyMatch(r -> r == null || !Access.ROLES.contains(r))) {
            throw ApiException.badRequest("Select one or more valid roles");
        }
        if (!superAdmin(u) && requested.stream().anyMatch(r -> Set.of("SUPER_ADMIN", "DEPARTMENT_ADMIN").contains(r))) {
            throw ApiException.forbidden("Only a Super Admin may grant administrative roles");
        }
        return Access.ROLES.stream().filter(requested::contains).toList();
    }

    private List<String> validate(Access.Identity u, Faculty b) {
        if (b.name() == null || b.name().isBlank() || b.name().trim().length() > 160) {
            throw ApiException.badRequest("Enter a valid name");
        }
        return validateRoles(u, b.roles(), b.role());
    }

    private String department(Access.Identity u, String desired, String current) {
        if (desired == null || desired.isBlank()) {
            return current;
        }
        String d = Access.normalizeDepartment(desired);
        if (!superAdmin(u) && !d.equals(u.department())) {
            throw ApiException.forbidden("Department not authorized");
        }
        return d;
    }

    private void saveRoles(String e, List<String> roles) {
        a.db.update("delete from faculty_role where email=?", e);
        for (String r : roles) {
            a.db.update("insert into faculty_role (email,role) values(?,?)", e, r);
        }
    }

    private void checkLast(String email, boolean removesSuper) {
        if (removesSuper && a.roles(email).contains("SUPER_ADMIN")) {
            int others = a.db.queryForObject(
                    "select count(*) from faculty_account f join faculty_role r on f.email=r.email where f.active=true and r.role='SUPER_ADMIN' and f.email<>?",
                    Integer.class,
                    email
            );
            if (others < 1) {
                throw ApiException.conflict("Keep at least one active Super Admin");
            }
        }
    }

    private String safe(String text) {
        return text == null ? null : text.substring(0, Math.min(text.length(), 1800));
    }

    private void log(Access.Identity u, String department, String action, String ref, Object before, Object after, String reason) {
        audit.append(
                u.email(),
                department,
                action,
                ref,
                safe(before == null ? null : before.toString()),
                safe(after == null ? null : after.toString()),
                reason
        );
    }

    private List<Map<String, Object>> subjectsFor(Access.Identity u, String e) {
        Map<Long, Map<String, Object>> byCourse = new LinkedHashMap<>();
        Function<Long, Map<String, Object>> ensure = cid -> byCourse.computeIfAbsent(cid, id -> {
            var cRows = a.db.queryForList("select id,code,name,semester from course where id=?", id);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("courseId", id);
            if (!cRows.isEmpty()) {
                item.put("code", cRows.getFirst().get("code"));
                item.put("name", cRows.getFirst().get("name"));
                item.put("semester", cRows.getFirst().get("semester"));
            } else {
                item.put("code", "COURSE-" + id);
                item.put("name", "Course #" + id);
            }
            item.put("roles", new LinkedHashSet<String>());
            item.put("divisions", new LinkedHashSet<String>());
            return item;
        });
        for (var r : a.db.queryForList("select course_id,role from subject_role_assignment where email=?", e)) {
            long cid = ((Number) r.get("course_id")).longValue();
            if (!a.inDepartment(cid, u)) continue;
            var item = ensure.apply(cid);
            @SuppressWarnings("unchecked")
            Set<String> rSet = (Set<String>) item.get("roles");
            if (r.get("role") != null) rSet.add((String) r.get("role"));
        }
        for (var r : a.db.queryForList("select course_id from subject_coordinator_assignment where email=?", e)) {
            long cid = ((Number) r.get("course_id")).longValue();
            if (!a.inDepartment(cid, u)) continue;
            var item = ensure.apply(cid);
            @SuppressWarnings("unchecked")
            Set<String> rSet = (Set<String>) item.get("roles");
            rSet.add("SUBJECT_COORDINATOR");
        }
        for (var r : a.db.queryForList("select course_id,role,division from subject_oversight_division where email=?", e)) {
            long cid = ((Number) r.get("course_id")).longValue();
            if (!a.inDepartment(cid, u)) continue;
            var item = ensure.apply(cid);
            @SuppressWarnings("unchecked")
            Set<String> rSet = (Set<String>) item.get("roles");
            @SuppressWarnings("unchecked")
            Set<String> dSet = (Set<String>) item.get("divisions");
            if (r.get("role") != null) rSet.add((String) r.get("role"));
            if (r.get("division") != null) dSet.add((String) r.get("division"));
        }
        for (var r : a.db.queryForList("select course_id,division,chair,coordinator from teaching_assignment where email=?", e)) {
            long cid = ((Number) r.get("course_id")).longValue();
            if (!a.inDepartment(cid, u)) continue;
            var item = ensure.apply(cid);
            @SuppressWarnings("unchecked")
            Set<String> rSet = (Set<String>) item.get("roles");
            @SuppressWarnings("unchecked")
            Set<String> dSet = (Set<String>) item.get("divisions");
            if (Boolean.TRUE.equals(r.get("chair"))
                || "1".equals(String.valueOf(r.get("chair")))
                || "true".equalsIgnoreCase(String.valueOf(r.get("chair")))) {
                rSet.add("CHAIRPERSON");
                }

            if (Boolean.TRUE.equals(r.get("coordinator"))
                    || "1".equals(String.valueOf(r.get("coordinator")))
                    || "true".equalsIgnoreCase(String.valueOf(r.get("coordinator")))) {
                rSet.add("SUBJECT_COORDINATOR");
            }
            if (r.get("division") != null) dSet.add((String) r.get("division"));
        }
        for (var r : a.db.queryForList("select course_id from teaching_subject_access where email=?", e)) {
            long cid = ((Number) r.get("course_id")).longValue();
            if (!a.inDepartment(cid, u)) continue;
            ensure.apply(cid);
        }
        return byCourse.values().stream().map(item -> {
            var m = new LinkedHashMap<String, Object>(item);
            @SuppressWarnings("unchecked")
            Set<String> rSet = (Set<String>) item.get("roles");
            @SuppressWarnings("unchecked")
            Set<String> dSet = (Set<String>) item.get("divisions");
            m.put("roles", List.copyOf(rSet));
            m.put("divisions", List.copyOf(dSet));
            return (Map<String, Object>) m;
        }).toList();
    }

    @GetMapping("/faculty")
    public List<Map<String, Object>> faculty() {
        var u = admin();
        var result = superAdmin(u)
                ? a.db.queryForList("select email,name,department,active from faculty_account order by name,email")
                : a.db.queryForList("select email,name,department,active from faculty_account where department=? order by name,email", u.department());
        return result.stream()
                .filter(r -> superAdmin(u) || !a.roles((String) r.get("email")).contains("SUPER_ADMIN"))
                .map(r -> {
                    var m = new LinkedHashMap<String, Object>(r);
                    String email = (String) r.get("email");
                    var roles = a.roles(email);
                    m.put("roles", roles);
                    m.put("role", roles.isEmpty() ? "" : roles.getFirst());
                    m.put("subjects", subjectsFor(u, email));
                    return (Map<String, Object>) m;
                })
                .toList();
    }

    @PostMapping("/faculty")
    @Transactional
    public void create(@RequestBody Faculty b) {
        a.lockAccountChanges();
        var u = admin();
        String e = Access.normalizeEmail(b.email());
        String d = department(u, b.department(), u.department());
        var roles = validate(u, b);
        if (a.db.queryForObject("select count(*) from faculty_account where email=?", Integer.class, e) > 0) {
            throw ApiException.conflict("That email already has an account");
        }
        a.db.update(
                "insert into faculty_account (email,name,password_hash,role,active,department) values(?,?,?,?,?,?)",
                e,
                b.name().trim(),
                Access.hash(b.password()),
                roles.getFirst(),
                true,
                d
        );
        saveRoles(e, roles);
        log(u, d, "ACCOUNT_CREATED", e, null, roles, null);
    }

    @PutMapping("/faculty/{email}")
    @Transactional
    public void update(@PathVariable String email, @RequestBody Faculty b) {
        a.lockAccountChanges();
        var u = admin();
        String e = other(u, email);
        var old = target(u, e);
        var oldRoles = a.roles(e);
        var roles = validate(u, b);
        if (!superAdmin(u) && oldRoles.contains("DEPARTMENT_ADMIN")) {
            throw ApiException.forbidden("Only a Super Admin may alter administrative accounts");
        }
        checkLast(e, !roles.contains("SUPER_ADMIN"));
        String oldD = (String) old.get("department");
        String d = department(u, b.department(), oldD);
        if (!oldD.equals(d) && (
                a.db.queryForObject("select count(*) from teaching_assignment where email=?", Integer.class, e) > 0
                        || a.db.queryForObject("select count(*) from subject_role_assignment where email=?", Integer.class, e) > 0
                        || a.db.queryForObject("select count(*) from subject_coordinator_assignment where email=?", Integer.class, e) > 0
                        || a.db.queryForObject("select count(*) from teaching_subject_access where email=?", Integer.class, e) > 0
        )) {
            throw ApiException.conflict("Reassign or revoke this account's subject allocations before changing department");
        }
        a.db.update(
                "update faculty_account set name=?,role=?,department=?,session_version=session_version+1 where email=?",
                b.name().trim(),
                roles.getFirst(),
                d,
                e
        );
        saveRoles(e, roles);
        log(u, oldD, "ACCOUNT_ROLES_UPDATED", e, oldRoles + " / " + oldD, roles + " / " + d, null);
        if (!oldD.equals(d)) {
            log(u, d, "ACCOUNT_TRANSFERRED_IN", e, oldD, d, null);
        }
    }

    @PutMapping("/faculty/{email}/access")
    @Transactional
    public void access(@PathVariable String email, @RequestBody Status b) {
        a.lockAccountChanges();
        var u = admin();
        String e = other(u, email);
        var old = target(u, e);
        var oldRoles = a.roles(e);
        if (!superAdmin(u) && oldRoles.contains("DEPARTMENT_ADMIN")) {
            throw ApiException.forbidden("Only a Super Admin may alter administrative accounts");
        }
        if (b.active() == null) {
            throw ApiException.badRequest("Choose grant or revoke access");
        }
        if (Boolean.TRUE.equals(b.active())) {
            List<String> grantRoles = oldRoles;
            if ((b.roles() != null && !b.roles().isEmpty()) || (b.role() != null && !b.role().isBlank())) {
                grantRoles = validateRoles(u, b.roles(), b.role());
            } else if (grantRoles.isEmpty()) {
                grantRoles = List.of("SUBJECT_COORDINATOR");
            }
            saveRoles(e, grantRoles);
            a.db.update("update faculty_account set active=true,role=?,session_version=session_version+1 where email=?", grantRoles.getFirst(), e);
            log(u, (String) old.get("department"), "ACCESS_GRANTED", e, old.get("active"), grantRoles, null);
            return;
        }
        checkLast(e, true);
        a.db.update("update faculty_account set active=false,session_version=session_version+1 where email=?", e);
        log(u, (String) old.get("department"), "ACCESS_REVOKED", e, old.get("active"), false, null);
    }

    @DeleteMapping("/faculty/{email}")
    @Transactional
    public void deleteAccount(@PathVariable String email) {
        a.lockAccountChanges();
        var u = admin();
        String e = other(u, email);
        var old = target(u, e);
        var oldRoles = a.roles(e);
        if (!superAdmin(u) && oldRoles.contains("DEPARTMENT_ADMIN")) {
            throw ApiException.forbidden("Only a Super Admin may delete administrative accounts");
        }
        if (Boolean.TRUE.equals(old.get("active"))) {
            throw ApiException.badRequest("Revoke access before deleting an account");
        }
        checkLast(e, true);
        String d = (String) old.get("department");
        a.db.update("delete from subject_oversight_division where email=?", e);
        a.db.update("delete from subject_coordinator_assignment where email=?", e);
        a.db.update("delete from subject_role_assignment where email=?", e);
        a.db.update("delete from teaching_subject_access where email=?", e);
        a.db.update("delete from teaching_assignment where email=?", e);
        a.db.update("delete from faculty_role where email=?", e);
        a.db.update("delete from faculty_account where email=?", e);
        log(u, d, "ACCOUNT_DELETED", e, oldRoles, null, null);
    }

    @GetMapping("/faculty/{email}/subjects")
    public List<Map<String, Object>> facultySubjects(@PathVariable String email) {
        var u = admin();
        String e = Access.normalizeEmail(email);
        target(u, e);
        return subjectsFor(u, e);
    }

    @DeleteMapping("/faculty/{email}/subjects/{courseId}")
    @Transactional
    public void revokeSubjectAccess(
            @PathVariable String email,
            @PathVariable long courseId,
            @RequestParam(required = false) String role
    ) {
        a.lockAccountChanges();
        var u = admin();
        String e = Access.normalizeEmail(email);
        target(u, e);
        String d = manageCourse(u, courseId);
        List<String> removed = new ArrayList<>();
        if (role == null || role.isBlank() || "ALL".equalsIgnoreCase(role)) {
            archiveAssignments(courseId, u.email());
            if (a.db.update("delete from subject_oversight_division where course_id=? and email=?", courseId, e) > 0) removed.add("oversight_divisions");
            if (a.db.update("delete from subject_coordinator_assignment where course_id=? and email=?", courseId, e) > 0) removed.add("SUBJECT_COORDINATOR");
            if (a.db.update("delete from subject_role_assignment where course_id=? and email=?", courseId, e) > 0) removed.add("CHAIRPERSON");
            if (a.db.update("delete from teaching_subject_access where course_id=? and email=?", courseId, e) > 0) removed.add("subject_access");
            if (a.db.update("delete from teaching_assignment where course_id=? and email=?", courseId, e) > 0) removed.add("division_assignments");
        } else if ("CHAIRPERSON".equalsIgnoreCase(role)) {
            if (a.db.update("delete from subject_role_assignment where course_id=? and email=? and role='CHAIRPERSON'", courseId, e) > 0) removed.add("CHAIRPERSON");
            a.db.update("delete from subject_oversight_division where course_id=? and email=? and role='CHAIRPERSON'", courseId, e);
            if (a.db.update("update teaching_assignment set chair=false,can_approve=false where course_id=? and email=? and chair=true", courseId, e) > 0) removed.add("chair_assignment");
        } else if ("SUBJECT_COORDINATOR".equalsIgnoreCase(role)) {
            if (a.db.update("delete from subject_coordinator_assignment where course_id=? and email=?", courseId, e) > 0) removed.add("SUBJECT_COORDINATOR");
            a.db.update("delete from subject_oversight_division where course_id=? and email=? and role='SUBJECT_COORDINATOR'", courseId, e);
            if (a.db.update("update teaching_assignment set coordinator=false where course_id=? and email=? and coordinator=true", courseId, e) > 0) removed.add("coordinator_assignment");
        } else {
            throw ApiException.badRequest("Unsupported subject role filter");
        }
        if (removed.isEmpty()) {
            throw ApiException.notFound("No matching subject assignment found for this account");
        }
        log(u, d, "SUBJECT_ACCESS_REVOKED", e + "#" + courseId, role == null ? "ALL" : role, removed, null);
    }

    @PostMapping("/role-transfer")
    @Transactional
    public Map<String, Object> transfer(@RequestBody Transfer b) {
        a.lockAccountChanges();
        var u = admin();
        String from = Access.normalizeEmail(b.from());
        String to = Access.normalizeEmail(b.to());
        String role = b.role();
        if (from.equals(to) || role == null || !Set.of("HOD", "DEPARTMENT_ADMIN", "SUPER_ADMIN").contains(role)) {
            throw ApiException.badRequest("Choose two different accounts and a transferable role");
        }
        if (!superAdmin(u) && !role.equals("HOD")) {
            throw ApiException.forbidden("Only a Super Admin can transfer administrative roles");
        }
        var old = target(u, from);
        var next = target(u, to);
        String d = (String) old.get("department");
        String newDepartment = (String) next.get("department");
        if (!role.equals("SUPER_ADMIN") && !d.equals(newDepartment)) {
            throw ApiException.forbidden("Transfer department roles within one department");
        }
        if (!Boolean.TRUE.equals(next.get("active"))) {
            throw ApiException.badRequest("The new role holder must have an active account");
        }
        if (b.reason() != null && b.reason().length() > 1000) {
            throw ApiException.badRequest("Keep the reason below 1,000 characters");
        }
        var oldRoles = new ArrayList<>(a.roles(from));
        var newRoles = new ArrayList<>(a.roles(to));
        if (!oldRoles.remove(role)) {
            throw ApiException.badRequest("The previous holder does not have this role");
        }
        if (!newRoles.contains(role)) {
            newRoles.add(role);
        }
        saveRoles(to, newRoles);
        a.db.update("update faculty_account set role=?,session_version=session_version+1 where email=?", newRoles.getFirst(), to);
        saveRoles(from, oldRoles);
        if (oldRoles.isEmpty()) {
            a.db.update("update faculty_account set role='NONE',active=false,session_version=session_version+1 where email=?", from);
        } else {
            a.db.update("update faculty_account set role=?,session_version=session_version+1 where email=?", oldRoles.getFirst(), from);
        }
        log(u, d, "ROLE_TRANSFERRED", role, from, to, b.reason());
        if (!d.equals(newDepartment)) {
            log(u, newDepartment, "ROLE_TRANSFERRED_IN", role, from, to, b.reason());
        }
        return Map.of("role", role, "from", from, "to", to);
    }

    @PutMapping("/faculty/{email}/password")
    @Transactional
    public void reset(@PathVariable String email, @RequestBody Password b) {
        a.lockAccountChanges();
        var u = admin();
        String e = other(u, email);
        var old = target(u, e);
        if (!superAdmin(u) && a.roles(e).contains("DEPARTMENT_ADMIN")) {
            throw ApiException.forbidden("Only a Super Admin may alter administrative accounts");
        }
        a.db.update("update faculty_account set password_hash=?,session_version=session_version+1 where email=?", Access.hash(b.next()), e);
        log(u, (String) old.get("department"), "PASSWORD_RESET", e, null, null, null);
    }

    @PostMapping("/password")
    @Transactional
    public void password(@RequestBody Password b) {
        var u = a.identity();
        String e = u.email();
        String old = a.db.queryForObject("select password_hash from faculty_account where email=?", String.class, e);
        if (!Access.matches(b.current(), old)) {
            throw ApiException.forbidden("Incorrect password");
        }
        if (a.db.update("update faculty_account set password_hash=?,session_version=session_version+1 where email=? and password_hash=? and active=true", Access.hash(b.next()), e, old) != 1) {
            throw ApiException.unauthorized("Account changed. Sign in again.");
        }
        log(u, u.department(), "PASSWORD_CHANGED", e, null, null, null);
        Access.request().getSession().invalidate();
    }

    private List<Map<String, Object>> assignments(long id) {
        return a.db.queryForList("""
            select t.division,t.email,t.chair,t.coordinator,t.can_edit,t.can_approve,t.can_upload,t.effective_from,t.effective_until,
                f.name,f.active
            from teaching_assignment t join faculty_account f on f.email=t.email where t.course_id=? order by t.division
            """, id);
    }

    private String manageCourse(Access.Identity u, long id) {
        String d = years.department(id);
        if (!superAdmin(u) && !u.department().equals(d)) {
            throw ApiException.forbidden("Department not authorized");
        }
        years.lockEditable(id);
        a.lockCourse(id);
        return d;
    }

    @PostMapping("/assignments/{id}")
    @Transactional
    public void assign(@PathVariable long id, @RequestBody List<Assignment> rows) {
        var u = admin();
        String d = manageCourse(u, id);
        if (rows.isEmpty() || rows.size() > 40) {
            throw ApiException.badRequest("Assign between 1 and 40 divisions");
        }
        Set<String> codes = new HashSet<>();
        Set<String> chairs = new HashSet<>();
        var filtered = new ArrayList<Assignment>();
        for (var r : rows) {
            String e = Access.normalizeEmail(r.email());
            String code = Access.normalizeDivision(r.division());
            if (!codes.add(code)) {
                throw ApiException.badRequest("A division can have only one assigned lead");
            }
            if (r.effectiveFrom() != null && r.effectiveUntil() != null && r.effectiveFrom().isAfter(r.effectiveUntil())) {
                throw ApiException.badRequest("Assignment end date must follow its start");
            }
            var user = target(u, e);
            var w = a.roles(e);
            if (!Boolean.TRUE.equals(user.get("active")) || !d.equals(user.get("department")) || Collections.disjoint(w, Access.ACADEMIC)) {
                throw ApiException.badRequest("Choose an active teaching account in the subject's department");
            }
            if (r.canApprove() && !r.chair()) {
                throw ApiException.badRequest("Only an assigned chairperson can receive chair approval permission");
            }
            if (r.chair() && !w.contains("CHAIRPERSON")) {
                throw ApiException.badRequest("Grant the Chairperson role before assigning it");
            }
            if (r.coordinator() && !w.contains("SUBJECT_COORDINATOR")) {
                throw ApiException.badRequest("Grant the Subject Coordinator role before assigning it");
            }
            if (r.chair()) {
                chairs.add(e);
            }
            filtered.add(new Assignment(code, e, r.chair(), r.coordinator(), r.canEdit(), r.canApprove(), r.canUpload(), r.effectiveFrom(), r.effectiveUntil()));
        }
        if (chairs.size() > 1) {
            throw ApiException.badRequest("Choose at most one chairperson per subject");
        }
        var before = assignments(id);
        archiveAssignments(id, u.email());
        a.db.update("delete from teaching_assignment where course_id=?", id);
        for (var r : filtered) {
            a.db.update(
                    "insert into teaching_assignment (course_id,division,email,chair,coordinator,can_edit,can_approve,can_upload,effective_from,effective_until) values(?,?,?,?,?,?,?,?,?,?)",
                    id,
                    r.division(),
                    r.email(),
                    r.chair(),
                    r.coordinator(),
                    r.canEdit(),
                    r.canApprove(),
                    r.canUpload() == null ? !r.coordinator() : r.canUpload(),
                    r.effectiveFrom(),
                    r.effectiveUntil()
            );
        }
        log(u, d, "ASSIGNMENTS_UPDATED", Long.toString(id), summary(before), summary(assignments(id)), null);
    }

    private List<String> summary(List<Map<String, Object>> rows) {
        return rows.stream()
                .map(r -> r.get("division") + ":" + r.get("email")
                        + (Boolean.TRUE.equals(r.get("chair")) ? " chair" : "")
                        + (Boolean.TRUE.equals(r.get("coordinator")) ? " coordinator" : ""))
                .toList();
    }

    @DeleteMapping("/assignments/{id}")
    @Transactional
    public void clear(@PathVariable long id) {
        var u = admin();
        String d = manageCourse(u, id);
        var before = summary(assignments(id));
        archiveAssignments(id, u.email());
        a.db.update("delete from teaching_assignment where course_id=?", id);
        log(u, d, "ASSIGNMENTS_REVOKED", Long.toString(id), before, null, null);
    }

    private void archiveAssignments(long id, String actor) {
        a.db.update("""
            insert into assignment_history (course_id,division,email,chair,coordinator,can_edit,can_approve,can_upload,effective_from,effective_until,replaced_by)
            select course_id,division,email,chair,coordinator,can_edit,can_approve,can_upload,effective_from,effective_until,?
            from teaching_assignment where course_id=?
            """, actor, id);
    }

    @GetMapping("/assignment-history/{id}")
    public List<Map<String, Object>> assignmentHistory(@PathVariable long id) {
        admin();
        a.view(id);
        return a.db.queryForList("select division,email,chair,coordinator,can_edit,can_approve,can_upload,effective_from,effective_until,replaced_by,replaced_at from assignment_history where course_id=? order by id desc limit 100", id);
    }

    private List<SubjectRole> subjectRoles(long id) {
        var result = new ArrayList<>(a.db.query("""
            select role,email,can_approve,effective_from,effective_until
            from subject_role_assignment where course_id=? order by role,email
            """, (r, rowNum) -> new SubjectRole(
                r.getString(1),
                r.getString(2),
                r.getBoolean(3),
                "SUBJECT_COORDINATOR".equals(r.getString(1)),
                r.getObject(4, LocalDate.class),
                r.getObject(5, LocalDate.class),
                List.of()
        ), id));
        var coordinators = a.db.query("""
            select email,can_map,effective_from,effective_until from subject_coordinator_assignment
            where course_id=? order by email
            """, (r, rowNum) -> new SubjectRole(
                "SUBJECT_COORDINATOR",
                r.getString(1),
                false,
                r.getBoolean(2),
                r.getObject(3, LocalDate.class),
                r.getObject(4, LocalDate.class),
                List.of()
        ), id);
        if (!coordinators.isEmpty()) {
            result.removeIf(r -> r.role().equals("SUBJECT_COORDINATOR"));
            result.addAll(coordinators);
        }
        if (result.stream().noneMatch(r -> r.role().equals("SUBJECT_COORDINATOR"))) {
            result.addAll(a.db.query("""
                select email,case when count(effective_from)=count(*) then min(effective_from) else null end,
                    case when count(effective_until)=count(*) then max(effective_until) else null end
                from teaching_assignment where course_id=? and coordinator=true group by email order by email
                """, (r, rowNum) -> new SubjectRole(
                    "SUBJECT_COORDINATOR",
                    r.getString(1),
                    false,
                    true,
                    r.getObject(2, LocalDate.class),
                    r.getObject(3, LocalDate.class),
                    List.of()
            ), id));
        }
        if (result.stream().noneMatch(r -> r.role().equals("CHAIRPERSON"))) {
            a.db.query("""
                select email,can_approve,effective_from,effective_until from teaching_assignment
                where course_id=? and chair=true order by division
                """, (r, rowNum) -> new SubjectRole(
                    "CHAIRPERSON",
                    r.getString(1),
                    r.getBoolean(2),
                    false,
                    r.getObject(3, LocalDate.class),
                    r.getObject(4, LocalDate.class),
                    List.of()
            ), id).stream().findFirst().ifPresent(result::add);
        }
        return result.stream()
                .map(r -> new SubjectRole(r.role(), r.email(), r.canApprove(), r.canMap(), r.effectiveFrom(), r.effectiveUntil(), a.oversightDivisions(id, r.role(), r.email())))
                .toList();
    }

    @GetMapping("/subject-roles/{id}")
    public List<SubjectRole> getSubjectRoles(@PathVariable long id) {
        a.view(id);
        return subjectRoles(id);
    }

    @PutMapping("/subject-roles/{id}")
    @Transactional
    public List<SubjectRole> subjectRoles(@PathVariable long id, @RequestBody List<SubjectRole> rows) {
        var u = admin();
        String d = manageCourse(u, id);
        if (rows.size() > 41) {
            throw ApiException.badRequest("Choose at most 40 coordinators and one chairperson");
        }
        var coordinatorEmails = new HashSet<String>();
        boolean hasChair = false;
        var normalized = new ArrayList<SubjectRole>();
        var before = subjectRoles(id);
        for (var row : rows) {
            if (row == null || row.role() == null || !Set.of("CHAIRPERSON", "SUBJECT_COORDINATOR").contains(row.role())) {
                throw ApiException.badRequest("Choose a chairperson or subject coordinator");
            }
            if (row.effectiveFrom() != null && row.effectiveUntil() != null && row.effectiveFrom().isAfter(row.effectiveUntil())) {
                throw ApiException.badRequest("Assignment end date must follow its start");
            }
            String e = Access.normalizeEmail(row.email());
            var person = target(u, e);
            boolean chair = row.role().equals("CHAIRPERSON");
            if (chair && hasChair) {
                throw ApiException.badRequest("Choose at most one chairperson per subject");
            }
            if (chair) {
                hasChair = true;
            }
            if (!chair && (!coordinatorEmails.add(e) || coordinatorEmails.size() > 40)) {
                throw ApiException.badRequest("Choose up to 40 distinct coordinators");
            }
            if (!d.equals(person.get("department")) || !Boolean.TRUE.equals(person.get("active")) || !a.roles(e).contains(row.role())) {
                throw ApiException.badRequest("Choose an active account with the corresponding role in this department");
            }
            boolean canMap = !chair && (row.canMap() != null ? row.canMap()
                    : before.stream().anyMatch(old -> old.role().equals(row.role()) && old.email().equals(e) && Boolean.TRUE.equals(old.canMap())));
            var supplied = row.divisions() == null
                    ? before.stream().filter(old -> old.role().equals(row.role()) && old.email().equals(e)).findFirst().map(SubjectRole::divisions).orElse(List.of())
                    : row.divisions();
            if (supplied.size() > 40) {
                throw ApiException.badRequest("Choose at most 40 divisions for one appointment");
            }
            var divisions = supplied.stream().map(Access::normalizeDivision).distinct().sorted().toList();
            normalized.add(new SubjectRole(row.role(), e, chair && row.canApprove(), canMap, row.effectiveFrom(), row.effectiveUntil(), divisions));
        }
        if (!before.isEmpty()) {
            archiveAssignments(id, u.email());
        }
        a.db.update("update teaching_assignment set chair=false,coordinator=false,can_approve=false where course_id=?", id);
        a.db.update("delete from subject_role_assignment where course_id=?", id);
        a.db.update("delete from subject_coordinator_assignment where course_id=?", id);
        a.db.update("delete from subject_oversight_division where course_id=?", id);
        for (var r : normalized) {
            if (r.role().equals("CHAIRPERSON")) {
                a.db.update(
                        "insert into subject_role_assignment (course_id,role,email,can_approve,effective_from,effective_until) values(?,?,?,?,?,?)",
                        id, r.role(), r.email(), r.canApprove(), r.effectiveFrom(), r.effectiveUntil()
                );
            } else {
                a.db.update(
                        "insert into subject_coordinator_assignment (course_id,email,can_map,effective_from,effective_until) values(?,?,?,?,?)",
                        id, r.email(), r.canMap(), r.effectiveFrom(), r.effectiveUntil()
                );
            }
            for (String division : r.divisions()) {
                a.db.update(
                        "insert into subject_oversight_division (course_id,role,email,division) values(?,?,?,?)",
                        id, r.role(), r.email(), division
                );
            }
        }
        log(u, d, "SUBJECT_ROLES_UPDATED", Long.toString(id), before, normalized, null);
        return normalized;
    }

    @PutMapping("/requirements/{id}")
    @Transactional
    public void setRequirements(@PathVariable long id, @RequestBody List<String> exams) {
        var u = admin();
        String d = manageCourse(u, id);
        var available = marks.available(id);
        if (exams.isEmpty() || new HashSet<>(exams).size() != exams.size() || exams.stream().anyMatch(e -> e == null || !available.contains(e))) {
            throw ApiException.badRequest("Select valid required assessments");
        }
        var before = a.required(id);
        a.db.update("delete from assessment_requirement where course_id=?", id);
        for (var exam : exams) {
            a.db.update("insert into assessment_requirement (course_id,assessment) values(?,?)", id, exam);
        }
        log(u, d, "REQUIREMENTS_UPDATED", Long.toString(id), before, exams, null);
    }

    private Map<String, Object> progressData(long id) {
        var visible = !a.combinedVisible(id) ? a.readDivisions(id) : null;
        var uploads = a.db.queryForList("select division,assessment,uploaded_by,max(uploaded_at) as uploaded_at from mark_entry where course_id=? and division is not null group by division,assessment,uploaded_by order by max(uploaded_at) desc", id);
        return Map.of(
                "assignments", assignments(id).stream().filter(r -> visible == null || visible.contains(r.get("division"))).toList(),
                "required", a.required(id),
                "uploads", uploads.stream().filter(r -> visible == null || visible.contains(r.get("division"))).toList(),
                "subjectRoles", subjectRoles(id),
                "workflow", a.db.queryForList("select division,assessment,status,updated_at from submission_workflow where course_id=?", id).stream().filter(r -> visible == null || visible.contains(r.get("division"))).toList()
        );
    }

    @GetMapping("/progress/{id}")
    public Map<String, Object> progress(@PathVariable long id) {
        a.view(id);
        return progressData(id);
    }

    @GetMapping("/progress")
    public List<Map<String, Object>> all() {
        a.require("SUPER_ADMIN", "DEPARTMENT_ADMIN", "HOD");
        var u = a.identity();
        return a.db.queryForList("""
            select c.id,c.name,c.semester,
            (select count(*) from co_po_mapping m join course_outcome o on o.id=m.outcome_id where o.course_id=c.id and m.status='APPROVED') as approved_mappings
            from course c order by c.semester,c.code
            """).stream()
                .filter(row -> a.inDepartment(((Number) row.get("id")).longValue(), u))
                .map(row -> {
                    long id = ((Number) row.get("id")).longValue();
                    Map<String, Object> result = new LinkedHashMap<>(row);
                    var scope = years.scope(id);
                    result.put("year", scope.year());
                    result.put("department", scope.department());
                    result.put("code", scope.displayCode());
                    result.putAll(progressData(id));
                    return result;
                })
                .toList();
    }

    @GetMapping("/permissions/{id}")
    public Map<String, Object> permissions(@PathVariable long id) {
        a.view(id);
        var upload = a.uploadDivisions(id);
        return Map.of(
                "approve", a.canApprove(id),
                "edit", a.canEdit(id),
                "upload", !upload.isEmpty(),
                "divisions", a.readDivisions(id),
                "uploadDivisions", upload,
                "combined", a.combinedVisible(id),
                "archived", years.archived(id)
        );
    }
}