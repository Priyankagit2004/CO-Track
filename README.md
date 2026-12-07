CO-Track

AI-assisted CO → PO1–PO11 mapping, approval, Excel marks upload, and attainment calculation system for the Department of Electronics and Telecommunication Engineering, MKSSS's Cummins College of Engineering for Women, Pune.

co-track/
├── backend/    Spring Boot · Java 21 · JPA · MySQL / H2 · Apache POI · OpenPDF   (port 8080)
└── frontend/   React 18 · TypeScript · Vite · Tailwind · Recharts · Axios        (port 5173)


Prerequisites

Tool

Version

JDK

21

Maven

3.9+

Node.js

18+ (22 tested)

MySQL

8.x (optional — see "No MySQL?" below)

Run It Locally

1. Database (MySQL)

The application creates the cotrack database and tables automatically (createDatabaseIfNotExist=true, ddl-auto=update). It only requires a MySQL user with privileges to create databases. Defaults are root / root on localhost:3306:

# Override if your credentials differ
export DB_USER=root
export DB_PASSWORD=your_password
# Optional: DB_HOST, DB_PORT


2. Backend

cd backend
mvn spring-boot:run


On first startup, the backend seeds PO1–PO11, 50 courses, and their Course Outcomes (Seeded 50 courses and 212 course outcomes). Verify at http://localhost:8080/api/courses.

3. Frontend

cd frontend
npm install
npm run dev


Open http://localhost:5173 in your browser.

If the backend is not running on localhost:8080, copy frontend/.env.example to frontend/.env and update VITE_API_URL.

No MySQL? Use the Built-In H2 File Database

cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=h2


Data is persisted locally in backend/data/. All features behave identically.

Production Build & Deployment

cd backend  && mvn clean package          # -> target/cotrack-1.0.0.jar (java -jar ...)
cd frontend && npm run build              # -> dist/ (serve with any static host)


Set CORS_ORIGINS=https://your-frontend-host when hosting the frontend outside http://localhost:5173.

External LLM Note: No external LLM API key is required for deployment; SuggestionEngine.java runs self-contained offline.

Cloud Hosting Note (e.g., Render): If deploying on a platform with ephemeral container storage, use a managed external MySQL/PostgreSQL database rather than local file storage (backend/data/) so records persist across restarts.

How to Use

Top Bar: Select a course, enter your name, and choose your role (Faculty / Coordinator / HOD) to enable editing or approvals.

Courses & Official COs: Review, add, edit, or delete courses and Course Outcomes.

AI CO–PO Mapping & Approval: Click Run AI suggestions, adjust correlation strengths (0–3) or justifications, and click Approve or Approve all.

Excel Marks Upload: Select an assessment component (ISE, ESE, PR_OR, T1, or T2), download the generated Excel template, fill student marks, and upload.

CO & PO Attainment: Review per-assessment pass rates, final CO levels, the Achieved CO–PO Attainment Matrix, the PO1–PO11 chart with bar-by-bar calculation explanations, edit course thresholds, and export PDF or Excel reports.

Rules Implemented

Program Outcomes Scope: Only PO1–PO11 are modeled. No PO12 or PSOs are included.

Mapping Approval Workflow: Approvals are stored in the database (status = APPROVED, approved_by, approved_at). Re-running AI suggestions never overwrites approved or user-edited mappings. Editing an approved mapping resets it to pending until re-approved.

PO Attainment Eligibility: Only APPROVED mappings with strength > 0 contribute to PO attainment.

Excel Template & Upload Rules:

Row 1 holds MAX_MARKS per CO; Row 2 holds Roll No | Student Name | CO1 | CO2 ....

AB, Absent, or blank cells are recorded as absent = true with marks_obtained = 0, keeping the student in the total denominator.

A CO column with an empty MAX_MARKS cell is treated as not assessed in this component.

Re-uploading for the same course and assessment component replaces the previous upload; any validation error rejects the entire file atomically.

CO Attainment Level Rules (Editable per Course):

$P$ = percentage of all students (absentees included) scoring $\ge \text{passPercent}\%$ (default 50%) of the CO's maximum marks.

Level 3: $P > \text{level2Upper}$ (default > 60%).

Level 1: $P \ge \text{level1Upper}$ (editable threshold, e.g., 40% or 60%).

Level 2: $50\% \le P \le \text{level2Upper}$ (50–60% band).

Final CO Level: Simple average of the levels across all uploaded assessments that evaluated that CO.

CO–PO Contribution & PO Attainment Formula:


$$\text{CO–PO Contribution} = \frac{\text{Approved Mapping Strength} \times \text{Final CO Level}}{3}$$


PO Attainment = simple average of all approved CO contributions mapped to that PO.

Important Notes

Course Outcomes & Placeholders: Semester 5 and 6 placeholder COs are flagged with an amber placeholder badge on initial seed. Both placeholder and official CO descriptions can be edited or managed in Courses & Official COs, or customized in bulk via backend/src/main/resources/curriculum.json on a fresh database.

Seeded Curriculum Count: All 50 courses and 212 Course Outcomes (Sem 3: 36, Sem 4: 37, Sem 5: 70, Sem 6: 69) are loaded automatically on startup. Additional COs can be added through the UI or curriculum.json.

Rule-Based AI Engine (SuggestionEngine.java): Mapping suggestions are generated deterministically from CO action verbs, Bloom's taxonomy levels, and domain keywords—requiring no external API key and working completely offline as a draft for faculty review.

Authentication: The current build has no login screen; user identity and role are passed via headers (X-User, X-User-Role) for audit logging. Add Spring Security / SSO before deploying to an untrusted public network.
