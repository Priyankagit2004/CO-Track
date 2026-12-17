# CO-Track
College course-outcome management, CO–PO and CO–PSO mapping, division-level marks, and attainment. This version builds on the previous CO-Track ZIP instead of replacing the academic modules or changing the CO/PO attainment calculations.

## Run on Windows without MySQL

You need **JDK 21**, **Maven 3.9+**, and **Node.js 22.12+** (or Node 24). Extract the ZIP. Open the project folder (the one with `backend` and `frontend`), click File Explorer's address bar, type `cmd`, and press Enter.

**Command Prompt 1: backend**

```cmd
cd backend
set "COTRACK_ADMIN_EMAIL=admin@example.invalid"
set "COTRACK_ADMIN_PASSWORD=ReplaceThisWithYourOwnStrongPassword"
mvn spring-boot:run -Dspring-boot.run.profiles=h2
```

Replace the example password with your own, 12–128 characters. Keep the window open once you see `Started CoTrackApplication`. The first Super Admin is created on an empty database only. Changing the environment variables later does not reset that account. H2 stores local records under `backend/data/`. Leave your existing database backed up and use fake student records for your demo.

**Command Prompt 2: frontend**

Open another Command Prompt from the **project folder**, then run:

```cmd
cd frontend
npm ci
npm run dev
```

Open <http://localhost:5173> (use `localhost`, not `127.0.0.1`) and sign in with the email and password you set. If you see “not recognized,” run `java -version`, `mvn -version`, and `node -v` to check that the tools are installed and available on PATH. Do not use node/npm from inside the backend folder.

### Optional demo logins

Use a **fresh, separate H2 database**. In the backend window, before starting:

```cmd
set "COTRACK_DEMO_PASSWORD=ReplaceThisWithADifferentDemoPassword"
mvn spring-boot:run -Dspring-boot.run.profiles=h2,demo "-Dspring-boot.run.arguments=--spring.datasource.url=jdbc:h2:file:./data/cotrack-demo;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE"
```

The Windows **PowerShell** equivalent of the Maven option must be quoted as one argument due to semicolons. Do not enable the `demo` profile on a college database. Use the chosen demo password for these fake accounts:

| Role | Email |
| --- | --- |
| Super Admin | The email/password you set with `COTRACK_ADMIN_EMAIL` and `COTRACK_ADMIN_PASSWORD` |
| Department Admin | `department.admin@example.invalid` |
| HOD | `hod@example.invalid` |
| Chairperson | `chair@example.invalid` |
| Subject Coordinator | `coordinator@example.invalid` |
| Teacher A | `teacher.a@example.invalid` |
| Teacher B | `teacher.b@example.invalid` |
| Teacher P | `teacher.p@example.invalid` |

The H2-only initializer assigns three demo teachers to one eligible ENTC subject in Divisions A, B and P. The coordinator and chairperson are assigned independently of division leads. Demo roles are not reapplied after later changes to their accounts.

## Load the 2025–2026 faculty assignments

See [Faculty import](faculty-import/README.md) for the reviewed semester 1 roster, preview and login setup. It does not assign unverified divisions or send email.

## Updating from the previous ZIP

Stop the old backend and frontend before updating. To keep a local H2 database, first back up the old `backend/data/` folder, then copy it into the updated `backend` folder. Do not run two backends against the same H2 file at the same time. If you use MySQL, back up the database and keep the same database settings.

The dropdown shows older existing ENTC courses as **2025–2026** without changing their stored record IDs. The **2026–2027** starter year is created only if it is missing; it reuses course names and outcomes but doesn't copy marks, mappings, or assignments. Any existing year keeps its own records.

## What each role can do

- **Super Admin:** grants and transfers administrative roles, creates department-scoped accounts, and views audit records across departments. The last active Super Admin cannot simply be disabled or stripped of the role.
- **Department Admin:** manages their department's faculty accounts, subject roles, division assignments, academic years, and assessment requirements. The admin workspace does not give permission to edit mappings or upload marks.
- **HOD:** views their department's assignments, CO–PO/CO–PSO maps, pending and completed uploads, division and combined attainment, and reports. The HOD workspace is read-only even if that same user has a separate teaching role.
- **Chairperson:** read-only oversight for assigned subjects. An administrator can explicitly grant subject-level approval.
- **Subject Coordinator:** manages common outcomes and mappings, approves links, reviews submissions, and finalizes or reopens them. A coordinator can upload marks only when explicitly granted access to a division.
- **Teacher:** sees assigned subjects and divisions, uploads/replaces marks for those divisions, and sees their division's attainment. Shared mapping edits require an explicit assignment permission.

If a user has several roles, sign in once and switch between authorized workspaces. Account revocation, role changes, and administrator password resets invalidate existing sessions when the next request is made. An active Department Admin can reset eligible users' passwords. No mail credentials or email/OTP recovery are needed.

## Daily workflow

1. Choose a numbered academic year in the toolbar. Admins can use **+ Add academic year** next to it to create another year with the desired semesters. To reuse curriculum, pick a source year. The new offerings have separate IDs; the course catalog and course outcomes are carried forward. Prior marks, mappings and assignments do not follow a new offering.
2. In **Workspace → Faculty**, create or update accounts, grant roles, and choose a subject. Create the needed divisions and select a lead for each. The same teacher can cover more than one division. In **Subject oversight roles**, use **Add coordinator** for each person and **Save oversight roles** once. Choose one chairperson and optionally limit each appointment to named divisions. Use **Can edit and approve mappings** to grant mapping changes to individual coordinators. The **Division upload owners** area is collapsed by default; use it when you need to assign upload rights. Use effective dates when an assignment should start or end later.
3. Set required assessments. Use **Marks Upload** to download the Excel template; upload `.xlsx` or export the Marks sheet to UTF-8 CSV with the same headings. The backend checks your selected division. Uploading again can only replace that division's marks for that assessment.
4. Teachers submit uploaded marks. Coordinators move them to review, then finalize. A submitted or finalized upload is locked from replacement until the coordinator reopens it with a reason. HOD sees status and uploader in the department tracker without edit controls.
5. The sidebar no longer shows CO–PO or CO–PSO. Authorized academic workspaces can still open these tools from **Courses & Official COs → Subject mapping tools** after selecting a subject. No official PSO definitions are included in the source archive. A coordinator can finalize approved mappings and reopen them with a reason. Stale mapping edits show a conflict instead of silently replacing a newer edit.
6. Open attainment for a specific division or, when authorized, combined attainment. Report downloads use the same division scope. Existing PO1–PO11 calculation rules remain in place; CO–PSO links are tracked separately and do not alter those formulas.
7. For personnel turnover, grant/revoke or transfer roles and update assignments in Workspace. Marks stay attached to the original division, not the account. Use the audit log and assignment history for previous changes. Archive finished academic years to retain read access but block edits.

## Docker / centralized database

See [Docker and MySQL setup](DEPLOYMENT.md) for Compose, the environment variables, Nginx, TLS, and a private database. The H2 demo is not a production deployment. Test migrations on a backup and check institution authorization and data handling requirements before putting any real records on a server.

## Checks

From `backend`: `mvn test` runs the H2/API, optimistic locking, audit, year and mapping tests. From `frontend`: `npm ci` then `npm run build` verifies the locked package set and production assets. See [changes and verification](UPDATE-NOTES.md).
