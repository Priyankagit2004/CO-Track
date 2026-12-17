"""Read the reviewed Sem-1 roster, preview grants, then seed through CO-Track admin."""
import argparse
import csv
import getpass
import http.cookiejar
import json
import os
from pathlib import Path
import sys
import urllib.error
import urllib.request


FOLDER = Path(__file__).resolve().parent
BASE = "http://localhost:8080/api"
YEARS = {"LEGACY", "2025-26", "2025-2026"}


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, url):
        return None


class Client:
    def __init__(self):
        self.opener = urllib.request.build_opener(
            urllib.request.ProxyHandler({}), NoRedirect(),
            urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
        self.token = None

    def call(self, path, method="GET", body=None):
        headers = {"X-CO-Track-Request": "1"}
        if method != "GET":
            if not self.token:
                self.token = self.call("/account/csrf")
            headers[self.token["headerName"]] = self.token["token"]
        data = None
        if body is not None:
            data = json.dumps(body).encode("utf-8")
            headers["Content-Type"] = "application/json"
        request = urllib.request.Request(BASE + path, data=data, method=method, headers=headers)
        try:
            with self.opener.open(request, timeout=180) as response:
                return json.loads(response.read())
        except urllib.error.HTTPError as error:
            try:
                message = json.loads(error.read()).get("message", error.reason)
            except (ValueError, AttributeError):
                message = error.reason
            raise RuntimeError(f"CO-Track returned {error.code}: {message}") from None
        except urllib.error.URLError as error:
            raise RuntimeError("Could not reach CO-Track. Make sure the updated backend is running on port 8080.") from error


def read_csv(filename):
    with (FOLDER / filename).open(newline="", encoding="utf-8-sig") as file:
        return list(csv.DictReader(file))


def plan(faculty, assignments, scopes, courses, demo, stored_year):
    names = {}
    emails = set()
    for f in faculty:
        key = f["faculty_key"].strip()
        if not key or key in names:
            raise RuntimeError("faculty.csv has a blank or duplicate faculty key.")
        name = f["name"].strip()
        email = f["local_login" if demo else "staff_email"].strip().lower()
        if email and email in emails:
            raise RuntimeError("faculty.csv assigns one login to more than one person.")
        if demo and not email.endswith("@example.invalid"):
            raise RuntimeError("Local demo login IDs must use example.invalid.")
        if email:
            emails.add(email)
        names[key] = name, email

    options = {}
    for course in courses:
        details = scopes.get(str(course["id"]), {})
        if (details.get("department") == "ENTC" and details.get("year") in YEARS
                and (stored_year is None or details.get("year") == stored_year)
                and course.get("semester") in (1, 3, 5, 7)):
            options.setdefault(details["displayCode"].upper(), []).append(course["id"])

    rows, skipped, missing = [], set(), set()
    for assignment in assignments:
        key, code = assignment["faculty_key"].strip(), assignment["course_code"].strip().upper()
        if key not in names:
            raise RuntimeError(f"assignments.csv references a nonexistent faculty key: {key}")
        name, email = names[key]
        if not email:
            missing.add(key)
            continue
        ids = options.get(code, [])
        if len(ids) > 1:
            raise RuntimeError(f"{code} appears in more than one 2025–2026 record. Select one explicitly with --stored-year.")
        if not ids:
            skipped.add(code)
            continue
        teach = assignment["teach"].strip().lower() == "yes"
        chair = assignment["chair"].strip().lower() == "yes"
        if teach or chair:
            rows.append({"name": name, "email": email, "courseId": ids[0], "teach": teach, "chair": chair})
    return rows, missing, skipped


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--local-demo", action="store_true", help="Use the supplied non-deliverable login IDs for a private local demo.")
    parser.add_argument("--stored-year", choices=sorted(YEARS), help="Disambiguate if this database already has multiple records for 2025–2026.")
    options = parser.parse_args()
    faculty, assignments = read_csv("faculty.csv"), read_csv("assignments.csv")
    if not options.local_demo and not any(f["staff_email"].strip() for f in faculty):
        raise RuntimeError("No verified staff emails are filled in. Fill staff_email in faculty.csv, or run with --local-demo for local-only login IDs.")
    client = Client()
    email = input("Existing CO-Track administrator email [admin@example.invalid]: ").strip() or "admin@example.invalid"
    user = client.call("/account/login", "POST", {"email": email, "password": getpass.getpass("Admin password: ")})
    client.token = None  # Login rotates the session and therefore its CSRF token.
    if user.get("role") not in {"SUPER_ADMIN", "DEPARTMENT_ADMIN"}:
        raise RuntimeError("Sign in with an admin account.")
    rows, missing, skipped = plan(faculty, assignments, client.call("/course-scopes"),
                                  client.call("/courses"), options.local_demo, options.stored_year)
    if missing:
        print(f"Skipping {len(missing)} faculty without a verified staff email.")
    if skipped:
        print("Missing subjects, not imported:", ", ".join(sorted(skipped)))
    if not rows:
        raise RuntimeError("No eligible faculty-to-subject assignments to import.")
    result = client.call("/staff-roster", "POST", {"rows": rows, "apply": False})
    print(f"Preview: {result['accountsToCreate']} new login(s), {result['staff']} faculty, "
          f"{result['subjects']} subjects, {result['assignments']} faculty–subject pairs, "
          f"{result['chairs']} chair appointments (read-only).")
    print("No division upload rights, HOD powers, password resets for existing accounts, or emails will be sent.")
    if input("Type IMPORT to apply, or press Enter to cancel: ").strip() != "IMPORT":
        print("No changes made.")
        return
    output = None
    if result["accountsToCreate"]:
        output = Path.home() / "CO-Track-New-Logins.csv"
        try:
            fd = os.open(output, os.O_CREAT | os.O_EXCL | os.O_WRONLY, 0o600)
        except FileExistsError:
            raise RuntimeError(f"Move your previous private login export first: {output}") from None
        file = os.fdopen(fd, "w", encoding="utf-8-sig", newline="")
    else:
        file = None
    try:
        saved = client.call("/staff-roster", "POST", {"rows": rows, "apply": True})
        created = saved["credentials"]
        if created and not file:
            raise RuntimeError("Accounts changed after preview. Use Workspace to reset the newly created passwords.")
        if file:
            writer = csv.writer(file)
            writer.writerow(["login", "temporary_password"])
            writer.writerows(sorted(created.items()))
            file.close()
            if not created:
                output.unlink()
        print(f"Imported {saved['accountsCreated']} new login(s) and checked {saved['assignments']} faculty–subject pairs.")
        if created:
            print(f"Temporary credentials saved locally: {output}")
            print("Keep this file private. Share each password only with its intended account holder and have them change it.")
    except Exception:
        if file and not file.closed:
            file.close()
        if output and output.exists() and output.stat().st_size == 0:
            output.unlink()
        raise


if __name__ == "__main__":
    try:
        main()
    except (RuntimeError, OSError, ValueError, KeyError) as error:
        print(error, file=sys.stderr)
        sys.exit(1)
    except KeyboardInterrupt:
        print("\nCancelled.", file=sys.stderr)
        sys.exit(130)
