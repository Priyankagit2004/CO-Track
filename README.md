# CO-Track – Course Outcome & Attainment Tracking System

CO-Track is a full-stack web application developed for the Electronics and Telecommunication Engineering (ENTC) Department of MKSSS's Cummins College of Engineering for Women, Pune.

The application simplifies Course Outcome (CO) and Program Outcome (PO) mapping, student marks management, attainment calculations, faculty coordination and academic monitoring through a centralized role-based platform.

## Key Features

- Role-based authentication and authorization.
- Academic year and semester management.
- Faculty and subject assignment management.
- Division-wise student marks upload.
- CO–PO mapping for PO1–PO11.
- AI-assisted CO–PO mapping suggestions.
- Chairperson-based mapping approval.
- Division-wise and combined subject attainment.
- Department-level marks upload monitoring.
- Assessment completion tracking.
- Excel and CSV marks upload.
- Attainment report generation and export.
- Faculty account and password management.
- Audit logs and academic record management.

## Technology Stack

| Component | Technology |
|---|---|
| Frontend | React, TypeScript, Vite |
| Backend | Java 21, Spring Boot |
| Database | MySQL, H2 |
| Build Tools | Maven, npm |
| Deployment | Docker, Docker Compose, Nginx |
| Version Control | Git and GitHub |

## System Architecture

The application follows a three-tier architecture:

- **Presentation Layer:** React and TypeScript provide interactive dashboards and role-specific workspaces.
- **Application Layer:** Spring Boot handles business logic, authentication, authorization, marks processing, mapping and attainment calculations.
- **Database Layer:** MySQL provides centralized data storage, while H2 supports local development and demonstrations.

## Role-Based Access Control

### 1. Super Admin

- Manage administrative accounts and permissions.
- Create and manage department-scoped accounts.
- Manage faculty and subject assignments.
- Monitor subject-level marks upload completion.
- View audit records across departments.
- Manage administrative role transfers.

### 2. Department Admin

- Manage department faculty accounts.
- Assign Chairpersons, Subject Coordinators and division-level teachers.
- Manage academic years and semesters.
- Configure required assessments.
- Update faculty assignments and permissions.
- Reset eligible faculty account passwords.

### 3. Head of Department (HOD)

- View all subjects within the department.
- Monitor division-wise marks upload progress.
- Identify pending assessments and responsible faculty members.
- View approved CO–PO mappings.
- View division-wise and combined attainment results.
- Monitor overall academic completion.
- Access reports through a read-only workspace.

### 4. Chairperson

- Monitor all assigned divisions of a subject.
- View assessment upload completion percentages.
- Identify pending marks uploads and responsible faculty.
- Create and modify CO–PO mappings when authorized.
- Generate and review AI-assisted mapping suggestions.
- Accept and approve CO–PO mapping suggestions when granted approval permissions.
- Upload student marks for an assigned division when granted upload access.
- View combined subject attainment after the required uploads are completed.

### 5. Subject Coordinator

- View assigned subjects and divisions.
- Upload student marks for authorized divisions.
- View Chairperson-approved CO–PO mappings.
- Access division-level attainment results.
- Monitor assigned assessment submissions.
- Access shared mapping tools according to granted permissions.

### 6. Teacher

- View assigned subjects and divisions.
- Upload and replace authorized student marks.
- View division-level attainment.
- Access academic records according to assigned permissions.

## Academic Management

CO-Track supports multiple academic years and semesters.

Examples:

- Academic Year 2025–2026
- Academic Year 2026–2027
- Semester-wise course offerings
- Multiple divisions for each subject

Administrators can create new academic years using an existing curriculum without copying previous student marks, mappings or faculty assignments.

Each academic year maintains independent academic records.

## CO–PO Mapping

The application supports Course Outcome mapping with Program Outcomes PO1–PO11.

The mapping workflow includes:

1. Select an academic year and subject.
2. View the official Course Outcomes.
3. Create or update CO–PO mapping.
4. Generate AI-assisted mapping suggestions.
5. Review suggested mapping strengths.
6. Accept or modify the suggestions.
7. Obtain approval from the authorized subject-level approver.
8. Make the approved mapping available to assigned faculty.

The application retains the existing CO and PO attainment calculation methodology.

## Marks Upload and Assessment Management

Faculty members can upload student marks using Excel or CSV templates.

The primary assessment types are:

- T1 – Test 1
- T2 – Test 2
- ESE – End Semester Examination

Marks are stored according to the selected academic year, subject, division and assessment.

Faculty members can only upload marks for divisions where they have authorized access.

The submission workflow supports review, finalization and reopening of submissions by authorized users.

## Combined Subject Attainment

The combined attainment workflow is designed to ensure that subject-level results represent all required divisions.

For example, if a subject has three divisions:

| Division | T1 | T2 | ESE |
|---|---|---|---|
| A | Uploaded | Uploaded | Uploaded |
| B | Uploaded | Uploaded | Pending |
| C | Uploaded | Uploaded | Uploaded |

The subject has completed 8 out of 9 required uploads, resulting in an upload completion percentage of 88.89%.

Combined subject attainment should be generated only after all required assessments across all assigned divisions have been uploaded.

The Chairperson and HOD can monitor:

- Total required uploads.
- Completed uploads.
- Pending assessments.
- Division-wise completion.
- Responsible faculty members.
- Overall subject completion percentage.

## Administrative Dashboard

The administrative dashboard provides a simplified overview of academic progress.

The dashboard includes:

- Total subjects.
- Subjects with all marks uploaded.
- Department-level subject tracker.
- Subject and department search.
- Academic year and semester filters.
- Assessment upload completion status.
- Faculty and subject oversight management.

## Project Structure

    CO-Track/
    ├── backend/
    │   ├── src/
    │   │   ├── main/
    │   │   │   ├── java/
    │   │   │   └── resources/
    │   │   └── test/
    │   ├── pom.xml
    │   └── Dockerfile
    ├── frontend/
    │   ├── src/
    │   ├── package.json
    │   ├── package-lock.json
    │   ├── Dockerfile
    │   └── nginx.conf
    ├── faculty-import/
    ├── compose.yaml
    ├── .env.example
    ├── .gitignore
    ├── DEPLOYMENT.md
    ├── UPDATE-NOTES.md
    └── README.md

## Installation and Setup

### Prerequisites

Install the following software:

- JDK 21
- Maven 3.9 or later
- Node.js 22.12 or later
- Git
- MySQL (optional for local H2 development)
- Docker Desktop (optional)

### Step 1: Clone the Repository

    git clone https://github.com/Priyankagit2004/CO-Track.git
    cd CO-Track

### Step 2: Start the Backend Without MySQL

Open Command Prompt in the project root folder.

    cd backend

Configure your Super Admin account using environment variables.

    set "COTRACK_ADMIN_EMAIL=admin@example.invalid"
    set "COTRACK_ADMIN_PASSWORD=ReplaceThisWithYourOwnStrongPassword"

Start the Spring Boot application using the H2 database profile.

    mvn spring-boot:run -Dspring-boot.run.profiles=h2

Replace the example email and password with your own values.

The password must contain 12–128 characters.

The first Super Admin account is created only when the database is empty. Changing these environment variables later does not reset an existing account.

The backend runs on:

    http://localhost:8080

H2 database records are stored locally under `backend/data/`.

### Step 3: Start the Frontend

Open another Command Prompt in the project root folder.

    cd frontend
    npm ci
    npm run dev

Open the application in your browser:

http://localhost:5173

Sign in using the Super Admin credentials configured during backend startup.

Use `localhost` instead of `127.0.0.1`.

## Optional Demo Accounts

Demo accounts can be created using a separate H2 database.

Set a custom demo password:

    set "COTRACK_DEMO_PASSWORD=ReplaceThisWithADifferentDemoPassword"

Start the backend with the demo profile:

    mvn spring-boot:run -Dspring-boot.run.profiles=h2,demo "-Dspring-boot.run.arguments=--spring.datasource.url=jdbc:h2:file:./data/cotrack-demo;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_ON_EXIT=FALSE"

The following fictional accounts are available when the demo initializer runs successfully:

| Role | Email |
|---|---|
| Super Admin | Email configured during setup |
| Department Admin | department.admin@example.invalid |
| HOD | hod@example.invalid |
| Chairperson | chair@example.invalid |
| Subject Coordinator | coordinator@example.invalid |
| Teacher A | teacher.a@example.invalid |
| Teacher B | teacher.b@example.invalid |
| Teacher P | teacher.p@example.invalid |

Use your configured demo password for the fictional demo accounts.

Do not enable the demo profile on a production or college database.

## Faculty Import

The faculty import module supports importing faculty accounts, subject assignments and academic responsibilities.

Refer to [Faculty Import Documentation](faculty-import/README.md) for instructions.

Only authorized faculty records should be imported. Public demonstrations should use fictional or anonymized faculty and student data.

## Docker Deployment

CO-Track supports containerized deployment using Docker Compose.

The deployment architecture includes:

- Spring Boot backend container.
- React frontend served through Nginx.
- MySQL database container.
- Environment-based configuration.
- Persistent database storage.

Configure the required environment variables using `.env.example` as a reference.

After configuring the environment, start the containers:

    docker compose up --build -d

Check container status:

    docker compose ps

View application logs:

    docker compose logs -f

Stop the containers:

    docker compose down

For detailed configuration, refer to [Deployment Documentation](DEPLOYMENT.md).

## Security and Data Privacy

- Role-based access control.
- Department and subject-level authorization.
- Division-specific marks upload permissions.
- Password management and account administration.
- Session invalidation following relevant account changes.
- Audit logging for administrative operations.
- Environment-based credential configuration.
- Academic record isolation across academic years.

Real passwords, API keys, authentication secrets, database files and confidential faculty or student records must not be committed to GitHub.

Use environment variables and fictional demonstration records for public deployments.

## Testing

### Backend Testing

    cd backend
    mvn test

Backend tests cover academic year management, submission workflows, audit logging, mapping persistence and concurrency handling.

### Frontend Build Verification

    cd frontend
    npm ci
    npm run build

This verifies frontend dependencies and production build compatibility.

## Updating an Existing Installation

Before updating:

1. Stop the existing frontend and backend.
2. Back up the existing database.
3. Back up `backend/data/` when using H2.
4. Pull the latest source code.
5. Install updated dependencies.
6. Restart the application.

To download the latest changes:

    git pull origin main

Do not run multiple backend instances against the same H2 database file.

## Benefits

- Reduces manual CO–PO mapping and attainment management.
- Centralizes academic records.
- Improves coordination between faculty members.
- Provides transparency in assessment completion.
- Helps HODs identify pending academic activities.
- Reduces duplicate data entry.
- Supports academic continuity during faculty and semester changes.
- Simplifies outcome-based education documentation.

## Future Enhancements

- Email notifications and password recovery.
- Automated reminders for pending marks uploads.
- Advanced department-level analytics.
- Additional report export formats.
- Integration with institutional ERP systems.
- Production deployment with institutional authentication.

## Institution

MKSSS's Cummins College of Engineering for Women, Pune

Department of Electronics and Telecommunication Engineering

## Repository

https://github.com/Priyankagit2004/CO-Track

---

CO-Track – Simplifying academic outcome management through automation, collaboration and centralized monitoring.
