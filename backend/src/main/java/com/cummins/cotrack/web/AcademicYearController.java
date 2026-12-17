package com.cummins.cotrack.web;

import java.util.List;
import java.util.Map;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/academic-years")
public class AcademicYearController {
    private final AcademicYears years;
    private final Access access;
    private final AuditLog audit;

    public AcademicYearController(AcademicYears years, Access access, AuditLog audit) {
        this.years = years;
        this.access = access;
        this.audit = audit;
    }

    record Create(String department, String year, String sourceYear, List<Integer> semesters) {}
    record Archive(String department, Boolean archived) {}

    @GetMapping
    public List<AcademicYears.Year> list(@RequestParam(required = false) String department) {
        access.require("SUPER_ADMIN", "DEPARTMENT_ADMIN", "HOD");
        return years.list(department == null || department.isBlank()
                ? ("SUPER_ADMIN".equals(access.role()) ? null : access.department())
                : authorizedDepartment(department));
    }

    @PostMapping
    @Transactional
    public AcademicYears.Year create(@RequestBody Create request) {
        access.require("SUPER_ADMIN", "DEPARTMENT_ADMIN");
        var result = years.create(authorizedDepartment(request.department()), request.year(), request.sourceYear(), request.semesters());
        audit.append(access.email(), result.department(), "ACADEMIC_YEAR_CREATED", result.year(), null,
                "semesters=" + result.semesters() + ", offerings=" + result.offerings(), null);
        return result;
    }

    @PutMapping("/{year}/archive")
    @Transactional
    public void archive(@PathVariable String year, @RequestBody Archive request) {
        access.require("SUPER_ADMIN", "DEPARTMENT_ADMIN");
        if (request.archived() == null) throw ApiException.badRequest("Specify whether to archive the year.");
        String d = authorizedDepartment(request.department()), y = AcademicYears.normalizeYear(year);
        years.archive(d, y, request.archived());
        audit.append(access.email(), d, request.archived() ? "ACADEMIC_YEAR_ARCHIVED" : "ACADEMIC_YEAR_REOPENED", y, null,
                request.archived() ? "ARCHIVED" : "ACTIVE", null);
    }

    @DeleteMapping("/{year}")
    @Transactional
    public Map<String, String> delete(@PathVariable String year,
                                      @RequestParam(required = false) String department) {
        access.require("SUPER_ADMIN", "DEPARTMENT_ADMIN");
        String d = authorizedDepartment(department);
        String deletedYear = years.deleteYear(d, year);
        audit.append(access.email(), d, "ACADEMIC_YEAR_DELETED", deletedYear, deletedYear, null, null);
        return Map.of("status", "deleted", "year", deletedYear);
    }

    private String authorizedDepartment(String requested) {
        String actorDepartment = AcademicYears.normalizeDepartment(access.department());
        String target = requested == null || requested.isBlank()
                ? actorDepartment : AcademicYears.normalizeDepartment(requested);
        if (!"SUPER_ADMIN".equals(access.role()) && !actorDepartment.equals(target))
            throw ApiException.forbidden("Academic years are restricted to your department.");
        return target;
    }
}