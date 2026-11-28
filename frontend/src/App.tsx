import { useCallback, useEffect, useMemo, useState } from "react";
import { api, errorMessage, setApiUser } from "./api";
import type { Course, Role, User } from "./types";
import CoursesView from "./views/CoursesView";
import MappingView from "./views/MappingView";
import MarksView from "./views/MarksView";
import AttainmentView from "./views/AttainmentView";

export type Notify = (message: string, kind?: "success" | "error" | "info") => void;

export interface ViewProps {
  course: Course | null;
  user: User;
  notify: Notify;
}

type ViewKey = "courses" | "mapping" | "marks" | "attainment";

const NAV: { key: ViewKey; label: string; hint: string }[] = [
  { key: "courses", label: "Courses & Official COs", hint: "Curriculum 2023 pattern" },
  { key: "mapping", label: "AI CO–PO Mapping & Approval", hint: "Suggest, edit, approve" },
  { key: "marks", label: "Excel Marks Upload", hint: "Template, upload, validate" },
  { key: "attainment", label: "CO & PO Attainment", hint: "Levels, PO1–PO11, reports" },
];

function loadUser(): User {
  try {
    const raw = localStorage.getItem("cotrack.user");
    if (raw) return JSON.parse(raw) as User;
  } catch { /* ignore */ }
  return { name: "", role: "FACULTY" };
}

export default function App() {
  const [view, setView] = useState<ViewKey>("courses");
  const [courses, setCourses] = useState<Course[]>([]);
  const [courseId, setCourseId] = useState<number | null>(() => {
    const v = localStorage.getItem("cotrack.course");
    return v ? Number(v) : null;
  });
  const [user, setUser] = useState<User>(loadUser);
  const [toast, setToast] = useState<{ msg: string; kind: string } | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);

  useEffect(() => {
    setApiUser(user);
    localStorage.setItem("cotrack.user", JSON.stringify(user));
  }, [user]);

  useEffect(() => {
    api.courses().then(setCourses).catch(async (e) => setLoadError(await errorMessage(e)));
  }, []);

  useEffect(() => {
    if (courseId != null) localStorage.setItem("cotrack.course", String(courseId));
  }, [courseId]);

  const notify: Notify = useCallback((msg, kind = "info") => {
    setToast({ msg, kind });
    window.setTimeout(() => setToast((t) => (t && t.msg === msg ? null : t)), 5000);
  }, []);

  const course = useMemo(() => courses.find((c) => c.id === courseId) ?? null, [courses, courseId]);

  const grouped = useMemo(() => {
    const m = new Map<string, Course[]>();
    courses.forEach((c) => {
      const k = `${c.year} – Semester ${c.semester}`;
      m.set(k, [...(m.get(k) ?? []), c]);
    });
    return [...m.entries()];
  }, [courses]);

  const props: ViewProps = { course, user, notify };

  return (
    <div className="flex min-h-screen">
      {/* Sidebar */}
      <aside className="flex w-64 shrink-0 flex-col bg-navy text-white">
        <div className="border-b border-white/10 px-5 py-5">
          <div className="text-xl font-semibold tracking-tight">CO-Track</div>
          <div className="mt-1 text-xs leading-snug text-white/70">
            Department of Electronics &amp; Telecommunication Engineering
          </div>
          <div className="text-xs leading-snug text-white/50">MKSSS's Cummins College of Engineering for Women, Pune</div>
        </div>
        <nav className="flex-1 py-3">
          {NAV.map((n) => (
            <button
              key={n.key}
              onClick={() => setView(n.key)}
              className={`block w-full border-l-4 px-5 py-3 text-left transition-colors ${
                view === n.key ? "border-warn bg-white/10" : "border-transparent hover:bg-white/5"
              }`}
            >
              <div className="text-sm font-medium">{n.label}</div>
              <div className="text-xs text-white/60">{n.hint}</div>
            </button>
          ))}
        </nav>
        <div className="border-t border-white/10 px-5 py-3 text-[11px] text-white/50">PO1–PO11 framework · 2023 pattern</div>
      </aside>

      {/* Main */}
      <div className="flex min-w-0 flex-1 flex-col">
        <header className="flex flex-wrap items-center gap-4 border-b border-line bg-white px-6 py-3">
          <div className="flex min-w-0 flex-1 items-center gap-2">
            <label className="text-xs font-semibold uppercase tracking-wide text-muted">Course</label>
            <select
              className="input max-w-xl min-w-0 flex-1"
              value={courseId ?? ""}
              onChange={(e) => setCourseId(e.target.value ? Number(e.target.value) : null)}
            >
              <option value="">Select a course…</option>
              {grouped.map(([label, list]) => (
                <optgroup key={label} label={label}>
                  {list.map((c) => (
                    <option key={c.id} value={c.id}>
                      {c.code} · {c.name}
                    </option>
                  ))}
                </optgroup>
              ))}
            </select>
          </div>
          <div className="flex items-center gap-2">
            <input
              className="input w-44"
              placeholder="Your name"
              value={user.name}
              onChange={(e) => setUser({ ...user, name: e.target.value })}
            />
            <select
              className="input"
              value={user.role}
              onChange={(e) => setUser({ ...user, role: e.target.value as Role })}
            >
              <option value="FACULTY">Faculty</option>
              <option value="COORDINATOR">Coordinator</option>
              <option value="HOD">HOD</option>
            </select>
          </div>
        </header>

        <main className="flex-1 overflow-x-auto p-6">
          {loadError && (
            <div className="mb-4 rounded border border-warn bg-white p-3 text-sm text-warn">{loadError}</div>
          )}
          {view === "courses" && (
            <CoursesView {...props} courses={courses} onSelect={(id) => setCourseId(id)} />
          )}
          {view === "mapping" && <MappingView {...props} />}
          {view === "marks" && <MarksView {...props} />}
          {view === "attainment" && <AttainmentView {...props} />}
        </main>
      </div>

      {toast && (
        <div
          role="status"
          className={`fixed bottom-5 right-5 z-50 max-w-md rounded border bg-white px-4 py-3 text-sm shadow-md ${
            toast.kind === "error" ? "border-warn text-warn" : toast.kind === "success" ? "border-success text-success" : "border-line text-ink"
          }`}
        >
          {toast.msg}
        </div>
      )}
    </div>
  );
}
