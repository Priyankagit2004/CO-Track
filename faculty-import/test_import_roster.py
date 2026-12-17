import unittest
from import_roster import plan

FACULTY = [{"faculty_key": "demo", "name": "Demo Teacher",
            "staff_email": "", "local_login": "demo@example.invalid"}]
ASSIGNMENTS = [{"faculty_key": "demo", "course_code": "EXAMPLE", "teach": "yes", "chair": "no"}]
SCOPES = {"1": {"department": "ENTC", "year": "LEGACY", "displayCode": "EXAMPLE"},
          "2": {"department": "ENTC", "year": "2026-2027", "displayCode": "EXAMPLE"},
          "3": {"department": "CSE", "year": "2025-2026", "displayCode": "EXAMPLE"}}
COURSES = [{"id": i, "semester": 3} for i in (1, 2, 3)]


class ImportPlanTest(unittest.TestCase):
    def test_demo_uses_correct_department_and_year(self):
        rows, missing, skipped = plan(FACULTY, ASSIGNMENTS, SCOPES, COURSES, True, None)
        self.assertFalse(missing or skipped)
        self.assertEqual(rows[0]["courseId"], 1)
        self.assertEqual(rows[0]["email"], "demo@example.invalid")

    def test_missing_staff_email_never_gets_a_real_login(self):
        rows, missing, skipped = plan(FACULTY, ASSIGNMENTS, SCOPES, COURSES, False, None)
        self.assertEqual(rows, [])
        self.assertEqual(missing, {"demo"})
        self.assertEqual(skipped, set())

    def test_duplicate_years_require_explicit_selection(self):
        scopes = {**SCOPES, "4": {"department": "ENTC", "year": "2025-2026", "displayCode": "EXAMPLE"}}
        courses = [*COURSES, {"id": 4, "semester": 3}]
        with self.assertRaisesRegex(RuntimeError, "more than one"):
            plan(FACULTY, ASSIGNMENTS, scopes, courses, True, None)
        rows, _, _ = plan(FACULTY, ASSIGNMENTS, scopes, courses, True, "2025-2026")
        self.assertEqual(rows[0]["courseId"], 4)


if __name__ == "__main__":
    unittest.main()
