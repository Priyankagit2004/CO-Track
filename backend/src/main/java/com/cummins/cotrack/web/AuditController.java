package com.cummins.cotrack.web;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Restricts access to the current admin workspace and never trusts a department filter from a department admin. */
@RestController
@RequestMapping("/api/audit")
public class AuditController {
    private final Access access;
    private final AuditLog audit;

    public AuditController(Access access, AuditLog audit) {
        this.access = access;
        this.audit = audit;
    }

    @GetMapping
    public ResponseEntity<AuditLog.Page> list(
            @RequestParam(name = "department", required = false) String requestedDepartment,
            @RequestParam(name = "beforeId", required = false) String rawBeforeId,
            @RequestParam(name = "limit", defaultValue = "50") String rawLimit) {
        access.require("SUPER_ADMIN", "DEPARTMENT_ADMIN");
        String department = requestedDepartment == null || requestedDepartment.isBlank()
            ? null : requestedDepartment.strip();
        if (department != null && department.length() > 80) {
            throw ApiException.badRequest("The department filter is too long.");
        }
        if ("DEPARTMENT_ADMIN".equals(access.role())) {
            String ownDepartment = access.department();
            if (ownDepartment == null || ownDepartment.isBlank()) {
                throw ApiException.forbidden("No department assigned.");
            }
            if (department != null && !ownDepartment.equals(department)) {
                throw ApiException.forbidden("You may only view your own department's audit entries.");
            }
            department = ownDepartment;
        }
        Long beforeId;
        int limit;
        try {
            beforeId = rawBeforeId == null ? null : Long.valueOf(rawBeforeId);
            limit = Integer.parseInt(rawLimit);
        } catch (NumberFormatException e) {
            throw ApiException.badRequest("Use a numeric audit cursor and page size.");
        }
        if (limit <= 0) throw ApiException.badRequest("The audit page size must be positive.");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(audit.page(department, beforeId, limit));
    }
}
