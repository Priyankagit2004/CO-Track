# Changes in the expanded CO-Track build

## Subject oversight update

- Each subject still has at most one chairperson and now supports multiple coordinators, with individual effective dates and a mapping edit/approval switch. Existing single-coordinator appointments retain their rights until edited.
- Optional divisions on each oversight row scope mark review and attainment. The shared mapping remains at subject level. Oversight does not grant upload rights.
- The old standalone Teaching assignments section has been replaced by a collapsed **Division upload owners** control in the oversight area, preserving existing assignments and past marks.

## Academic-year picker and navigation

- The main picker shows numbered years with four-digit end years, including 2026–2027 and 2025–2026. Existing records keep their IDs; the older internal key is shown as 2025–2026.
- Admins can create the next academic year directly beside the picker. A newly created year becomes the active selection, even if it has no subjects yet.
- The mapping tabs are no longer in the sidebar. Existing mappings and authorized academic workflows are retained in subject tools.

## Authentication and scope

- Adds a common login, BCrypt-based password verification, Spring Security CSRF, HttpOnly session cookies and a 30-minute idle timeout.
- Uses the selected authorized workspace to separate administrator, HOD, chairperson, coordinator and teacher permissions.
- Existing password hashes are accepted only for legacy sign-in and upgraded on successful sign-in where eligible. New passwords use salted BCrypt over a domain-separated SHA-256 representation to avoid BCrypt's native input-length limit.
- All API requests except login and CSRF bootstrap require an active account. Access is checked against the current session version and the target department, offering or division; browser controls are not authorization.
- Includes opt-in synthetic accounts and secure bootstrap by environment variable, administrator-assisted password reset, rate limiting for failed sign-ins, audit history and atomic administrative/HOD role transfer.

## Academic records

- The current course identifier also serves as the offering ID. A new year's cloned catalog and course outcomes get new IDs; earlier years and their marks keep theirs. The first copy of the old curriculum appears as ENTC / LEGACY.
- Shared CO–PO mapping changes use a row version and return conflict status rather than silently replacing newer edits. The UI refreshes saved mappings. CO–PSO links use an independent, configurable department catalog and revision checks.
- Division-based mark uploads, submission, review, finalization, and reopening are recorded without sending marks or credentials to the audit log. Reassignment changes authorization, not the course/division on past uploads.
- Legacy uploads with **no recorded division** are retained. They are not attributed to a guessed division. Review and reconcile those rows on a database copy before using division reports on old data.

## Database schema additions

| Storage | Purpose |
| --- | --- |
| `faculty_account.department`, `faculty_role`, `access_write_lock` | Department scope, multiple roles, serialized grants and transfer; existing account records and version checks retained |
| Additional columns on `teaching_assignment`, `subject_role_assignment`, `assignment_history` | Effective dates, explicitly granted permissions, independent subject oversight, and preserved assignment snapshots |
| `academic_year`, `academic_year_semester`, `course_scope` | Year and semester configuration, archived state, canonical display codes, and per-year subject IDs |
| `co_po_mapping.row_version`, `department_pso`, `co_pso_mapping` | Shared mapping revision checks and department-specific PSOs |
| `submission_workflow`, `subject_finalization`, `audit_log` | Review and reopen state, and audit metadata |

The changes are additive to the delivered database schema. No live college database was opened or modified.

## Verification and deployment boundaries

- Java 21 and H2: backend suite covers authentication and CSRF, role and department isolation, assignments, archive protection, marks locking, division/combined reports, audit scope, and concurrent CO–PO edits. The suite also exercises PSO isolation and stale writes.
- Locked frontend install and Vite production build verified. Components use the existing CO-Track styling.
- Compose configuration and Nginx routing were validated. Full MySQL container startup and migration of the institution's database were **not** verified here. Run the Docker smoke on a non-production copy before rollout.
- No official PSO catalog, college identities, SMTP/OTP service, or external sign-in provider is bundled. Production approvals, HTTPS, backups and a staged MySQL migration remain deployment steps.

## New and updated files

### Added

- `.env.example`
- `DEPLOYMENT.md`
- `backend/.dockerignore`
- `backend/Dockerfile`
- `backend/src/main/java/com/cummins/cotrack/config/SecurityConfig.java`
- `backend/src/main/java/com/cummins/cotrack/web/AcademicYearController.java`
- `backend/src/main/java/com/cummins/cotrack/web/AcademicYears.java`
- `backend/src/main/java/com/cummins/cotrack/web/AuditController.java`
- `backend/src/main/java/com/cummins/cotrack/web/AuditLog.java`
- `backend/src/main/java/com/cummins/cotrack/web/DemoSeed.java`
- `backend/src/main/java/com/cummins/cotrack/web/PsoController.java`
- `backend/src/main/java/com/cummins/cotrack/web/PsoMappings.java`
- `backend/src/main/java/com/cummins/cotrack/web/SubmissionController.java`
- `backend/src/main/java/com/cummins/cotrack/web/SubmissionWorkflow.java`
- `backend/src/test/java/com/cummins/cotrack/service/MappingConcurrencyTest.java`
- `backend/src/test/java/com/cummins/cotrack/service/MappingVersionPersistenceTest.java`
- `backend/src/test/java/com/cummins/cotrack/web/AcademicYearsTest.java`
- `backend/src/test/java/com/cummins/cotrack/web/AuditLogTest.java`
- `backend/src/test/java/com/cummins/cotrack/web/PsoMappingsTest.java`
- `compose.yaml`
- `frontend/.dockerignore`
- `frontend/Dockerfile`
- `frontend/nginx.conf`
- `frontend/src/AcademicYearPanel.tsx`
- `frontend/src/AuditPanel.tsx`
- `frontend/src/PsoPanel.tsx`

### Updated

- `.gitignore`
- `README.md`
- `UPDATE-NOTES.md`
- `backend/pom.xml`
- `backend/src/main/java/com/cummins/cotrack/config/ApiWriteGuard.java`
- `backend/src/main/java/com/cummins/cotrack/config/DataSeeder.java`
- `backend/src/main/java/com/cummins/cotrack/dto/Dtos.java`
- `backend/src/main/java/com/cummins/cotrack/model/CoPoMapping.java`
- `backend/src/main/java/com/cummins/cotrack/service/AttainmentService.java`
- `backend/src/main/java/com/cummins/cotrack/service/CourseService.java`
- `backend/src/main/java/com/cummins/cotrack/service/MappingService.java`
- `backend/src/main/java/com/cummins/cotrack/service/ReportService.java`
- `backend/src/main/java/com/cummins/cotrack/web/Access.java`
- `backend/src/main/java/com/cummins/cotrack/web/AccountController.java`
- `backend/src/main/java/com/cummins/cotrack/web/ApiControllers.java`
- `backend/src/main/java/com/cummins/cotrack/web/ApiException.java`
- `backend/src/main/java/com/cummins/cotrack/web/ApiExceptionHandler.java`
- `backend/src/main/resources/application.yml`
- `backend/src/test/java/com/cummins/cotrack/WorkflowTest.java`
- `frontend/src/AccountPanel.tsx`
- `frontend/src/App.tsx`
- `frontend/src/api.ts`
- `frontend/src/types.ts`
- `frontend/src/views/AttainmentView.tsx`
- `frontend/src/views/CoursesView.tsx`
- `frontend/src/views/MappingView.tsx`
- `frontend/src/views/MarksView.tsx`

