# CO-Track

AI-assisted CO → PO1–PO11 mapping, approval, Excel marks upload and attainment for the
Department of Electronics and Telecommunication Engineering, MKSSS's Cummins College of Engineering for Women, Pune.

```
co-track/
├── backend/    Spring Boot 3.4 · Java 21 · JPA · MySQL · Apache POI · OpenPDF   (port 8080)
└── frontend/   React 18 · TypeScript · Vite · Tailwind · Recharts · Axios       (port 5173)
```

## Prerequisites

| Tool | Version |
|------|---------|
| JDK | 21 |
| Maven | 3.9+ |
| Node.js | 18+ (22 tested) |
| MySQL | 8.x (optional, see "No MySQL?" below) |

## Run it

### 1. Database (MySQL)

The app creates the `cotrack` database and all tables itself (`createDatabaseIfNotExist=true`, `ddl-auto=update`).
It only needs a MySQL user that may create databases. Defaults are `root` / `root` on `localhost:3306`:

```bash
# override if yours differ
export DB_USER=root
export DB_PASSWORD=your_password
# optional: DB_HOST, DB_PORT
```

### 2. Backend

```bash
cd backend
mvn spring-boot:run
```

On first start it seeds PO1–PO11, 50 courses and their COs (log line: `Seeded 50 courses and 212 course outcomes`).
Check: http://localhost:8080/api/courses

### 3. Frontend

```bash
cd frontend
npm install
npm run dev
```

Open http://localhost:5173

If the backend is not on `localhost:8080`, copy `frontend/.env.example` to `frontend/.env` and edit `VITE_API_URL`.

### No MySQL? Use the built-in file database

```bash
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=h2
```

Data is kept in `backend/data/`. Everything else is identical.

### Production build

```bash
cd backend  && mvn clean package          # -> target/cotrack-1.0.0.jar  (java -jar ...)
cd frontend && npm run build              # -> dist/  (serve with any static server)
```

Set `CORS_ORIGINS=https://your-frontend-host` when the frontend is not on `http://localhost:5173`.

## How to use

1. Top bar: pick a course, type your **name** and choose **Faculty / Coordinator / HOD** (needed to edit or approve).
2. **AI CO–PO Mapping & Approval** → *Run AI suggestions* → adjust strength (0–3) / justification → *Approve* or *Approve all*.
3. **Excel Marks Upload** → pick `ISE` / `ESE` / `PR_OR` / `T1` / `T2` → download the template → fill → upload.
4. **CO & PO Attainment** → review `level` per CO, PO1–PO11 table and chart, change thresholds, export PDF / Excel.

## Rules implemented

- Only PO1–PO11. No PO12, no PSOs anywhere.
- Approval is stored in MySQL (`status = APPROVED`, `approved_by`, `approved_at`). Re-running AI never touches approved
  or user-edited rows. Editing an approved row asks for confirmation and makes it pending until re-approved.
- PO attainment uses **approved** mappings only.
- Excel template: row 1 `MAX_MARKS` per CO, row 2 `Roll No | Student Name | CO1 | CO2 …`. `AB`, `Absent` or a blank cell
  → `absent = true`, `marks_obtained = 0`, and the student stays in the denominator.
  A CO column with an empty MAX_MARKS cell is treated as "not assessed in this component".
  Uploading again for the same course + component replaces the earlier upload; any error rejects the whole file (nothing is saved).
- CO level per assessment: `P` = % of all students with marks ≥ pass% (default 50) of the CO max;
  `P ≤ 50` → 1, `50 < P ≤ 60` → 2, `P > 60` → 3 (all three thresholds editable per course).
  Final CO `level` = simple average over the assessments that assessed that CO. The column/JSON field is named `level` and is numeric.
- CO–PO contribution = `strength × level / 3`; PO attainment = simple average of the contributions mapped to that PO.

## Things you must know

1. **Semester 5 and 6 CO text is placeholder.** Your spec gave only the *number* of COs for those 32 courses, not the wording.
   They are auto-drafted generic sentences, flagged `placeholder` (amber badge). In *Courses & Official COs* use **Edit** on each
   to paste the official wording (placeholder text only is editable; official sem 3/4 text is locked).
   To load all of them at once, edit `backend/src/main/resources/curriculum.json` and start with an empty database.
2. **CO count:** your spec says 214 COs, but the CO lists in the spec add up to **212** (sem 3 = 36, sem 4 = 37, sem 5 = 70, sem 6 = 69).
   All 50 courses are present. If two COs are missing from some course, add them in `curriculum.json`.
3. **"AI" is a rule-based engine** (`SuggestionEngine.java`): it reads the CO's action verb and domain keywords and scores each PO.
   It needs no API key and works offline, but it is a first draft for faculty review, not a language model.
4. **No login.** Name + role are sent as headers (`X-User`, `X-User-Role`) and recorded as the approver. Add Spring Security / SSO
   before exposing this beyond a trusted network.
