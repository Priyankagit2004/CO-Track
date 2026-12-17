# ENTC faculty logins: academic year 2025–2026, semester 1

The roster uses the signed final teaching-load table dated 21 August 2025 and the separate Course Chairman workbook. It matches against the subjects in this CO-Track build. It does not assume these assignments are current in 2026–2027.

- `faculty.csv`: faculty whose entries matched a subject. `staff_email` is blank in the source and must be filled with verified institutional login IDs for real usage.
- `assignments.csv`: supported faculty–subject pairs, with separate teaching and chair flags.
- `needs-review.csv`: unmatched first-year, electives, honors, M.Tech or other records; multiple chairs; draft/ad-hoc workload entries; and historical HOD status. Nothing in this file is granted automatically.

### Import, Windows Command Prompt

1. Run the updated backend normally with the H2 profile. From the extracted project folder, open another Command Prompt and type `cd faculty-import`.
2. **Private local demo:** run `python import_roster.py --local-demo`. The demo uses separate `@example.invalid` sign-in IDs, not the staff members' actual email addresses. No messages are sent.
   **Real staff accounts:** fill `staff_email` in `faculty.csv` using the college-approved roster, then run `python import_roster.py`. Only rows with a supplied address are included. Use a tested, appropriately authorized deployment rather than the demo database for live records.
3. Sign in with your existing CO-Track admin login. The command previews the counts. Type `IMPORT` to apply or press Enter to cancel. It adds only these year-scoped permissions. It does not overwrite accounts, passwords or existing chair appointments.
4. If new accounts were created, the script prints where it saved the one-time credential export, outside the project in your Windows user folder. It contains random temporary passwords. Keep it private, never commit or upload it, and have each person change their password after signing in. Re-running the import does not generate replacements for existing accounts.

### What the role can see

Teaching entries get read-only access to the listed subject's course details and shared mapping, not division-specific marks or combined attainment. Confirm division and upload rights separately in **Workspace → Teaching assignments**. Confirmed chair roles are read-only and scoped to the listed subjects; the importer does not grant approval. In the workspace selector, people who hold both roles can switch between Teacher and Chairperson.

The source has no division labels, so none are inferred. No HOD or administrator powers are granted by this import. Administrators can revoke access to the account in **Faculty access** or remove a particular imported teaching grant under the subject's **Imported subject access**. Existing division assignments are independent of the import.
