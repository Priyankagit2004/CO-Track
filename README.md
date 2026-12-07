# CO-Track

AI-assisted **CO → PO1–PO11** mapping, approval, Excel marks upload, and attainment calculation system for the **Department of Electronics and Telecommunication Engineering, MKSSS's Cummins College of Engineering for Women, Pune**.

    co-track/
    ├── backend/    Spring Boot · Java 21 · JPA · MySQL / H2 · Apache POI · OpenPDF   (port 8080)
    └── frontend/   React 18 · TypeScript · Vite · Tailwind · Recharts · Axios            (port 5173)

## Prerequisites

| Tool | Version |
| :--- | :--- |
| **JDK** | 21 |
| **Maven** | 3.9+ |
| **Node.js** | 18+ (22 tested) |
| **MySQL** | 8.x (optional — see "No MySQL?" below) |

## Run It Locally

### 1. Database (MySQL)
The application creates the `cotrack` database and tables automatically (`createDatabaseIfNotExist=true`, `ddl-auto=update`). It only requires a MySQL user with privileges to create databases. Defaults are `root` / `root` on `localhost:3306`:

    # Override if yours differ
    export DB_USER=root
    export DB_PASSWORD=your_password
    # Optional: DB_HOST, DB_PORT

### 2. Backend

    cd backend
    mvn spring-boot:run

On first start, it seeds `PO1`–`PO11`, 50 courses, and their Course Outcomes (log line: `Seeded 50 courses and 212 course outcomes`). Verify at: `http://localhost:8080/api/courses`

### 3. Frontend

    cd frontend
    npm install
    npm run dev

Open `http://localhost:5173`. If the backend is not running on `localhost:8080`, copy `frontend/.env.example` to `frontend/.env` and set `VITE_API_URL`.

### No MySQL? Use the Built-in File Database

    cd backend
    mvn spring-boot:run -Dspring-boot.run.profiles=h2

Data is stored in `backend/data/`. All features work identically.

## Production Build

    cd backend  && mvn clean package          # -> target/cotrack-1.0.0.jar  (java -jar ...)
    cd frontend && npm run build              # -> dist/  (serve with any static server)

Set `CORS_ORIGINS=https://your-frontend-host` when the frontend is not served from `http://localhost:5173`.

## How to Use

1. **Top bar:** Select a course, enter your name, and choose your role (`Faculty` / `Coordinator` / `HOD` — required to edit or approve).
2. **AI CO–PO Mapping & Approval:** Click **Run AI suggestions** → adjust correlation strength (`0–3`) or justification → click **Approve** or **Approve all**.
3. **Excel Marks Upload:** Choose `ISE` / `ESE` / `PR_OR` / `T1` / `T2` → download the template → fill marks → upload.
4. **CO & PO Attainment:** Review per-CO attainment levels, the achieved CO–PO matrix, the `PO1`–`PO11` table and chart, customize thresholds per course, and export PDF or Excel reports.

## Rules Implemented

- **Program Outcomes:** Strictly `PO1`–`PO11` (no `PO12` and no PSOs).
- **Approval Workflow:** Stored in the database (`status = APPROVED`, `approved_by`, `approved_at`). Re-running AI suggestions never overwrites approved or user-edited rows. Editing an already-approved row prompts for confirmation and resets its status to pending until re-approved.
- **PO Attainment:** Computed exclusively from `APPROVED` mappings with strength `> 0`.
- **Excel Marks Upload:** Row 1 holds `MAX_MARKS` per CO; Row 2 holds `Roll No | Student Name | CO1 | CO2 …`. Entering `AB`, `Absent`, or leaving a cell blank records `absent = true` with `marks_obtained = 0` while keeping the student in the total denominator. Leaving `MAX_MARKS` blank marks that CO as not assessed in that component. Re-uploading for the same course and component replaces the previous upload; any validation error rejects the entire file atomically.
- **CO Attainment Level per Assessment:**
  - $P$ = percentage of **all** students (absentees included) scoring $\ge \text{passPercent}\%$ (default `50%`) of the CO's maximum marks.
  - **Level 3:** $P > \text{level2Upper}$ (default `> 60%`)
  - **Level 1:** $P \ge \text{level1Upper}$ (editable per course, e.g., `40%` or `60%`)
  - **Level 2:** $50\% \le P \le \text{level2Upper}$ (`50–60%` band)
  - All three thresholds (`passPercent`, `level1Upper`, `level2Upper`) are editable per course in the UI.
  - **Final CO Level:** Simple average across the assessments that evaluated that CO (stored and returned under the numeric field `level`).
- **CO–PO Contribution & PO Attainment:**
  - $\text{CO–PO Contribution} = (\text{Approved Strength} \times \text{Final CO Level}) \div 3$
  - $\text{PO Attainment} = \text{simple average of all approved CO–PO contributions mapped to that PO}$.

## Important Notes

1. **CO Text Editing:** Semester 5 and 6 Course Outcomes were initialized with auto-drafted placeholder descriptions (marked with an amber `placeholder` badge) because only CO counts were provided in the curriculum specification. Both official (Semester 3/4) and placeholder (Semester 5/6) CO descriptions can be edited directly in **Courses & Official COs**, or bulk-loaded from `backend/src/main/resources/curriculum.json` on a fresh database.
2. **CO Count:** The curriculum specification lists 212 total Course Outcomes across the 50 courses (`Sem 3 = 36`, `Sem 4 = 37`, `Sem 5 = 70`, `Sem 6 = 69`). Additional COs can be added via the UI or `curriculum.json`.
3. **Rule-Based Suggestion Engine:** `SuggestionEngine.java` uses deterministic keyword and Bloom's taxonomy action-verb matching to score each PO. It requires no external API key and works completely offline as a faculty review draft.
4. **Authentication:** There is no login system; name and role are passed via request headers (`X-User`, `X-User-Role`) and recorded as the approver. Add Spring Security or institutional SSO before deploying outside a trusted network.
