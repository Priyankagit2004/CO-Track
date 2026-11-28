import { useEffect, useMemo, useState } from "react";
import { api, errorMessage } from "../api";
import type { Course, CourseDetail } from "../types";
import type { ViewProps } from "../App";

interface Props extends ViewProps {
  courses: Course[];
  onSelect: (id: number) => void;
}

export default function CoursesView({ courses, course, onSelect, user, notify }: Props) {
  const [detail, setDetail] = useState<CourseDetail | null>(null);
  const [filter, setFilter] = useState("");
  const [editing, setEditing] = useState<{ id: number; text: string } | null>(null);

  const load = (id: number) => api.course(id).then(setDetail).catch(async (e) => notify(await errorMessage(e), "error"));

  useEffect(() => {
    if (course) load(course.id);
    else setDetail(null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [course?.id]);

  const groups = useMemo(() => {
    const f = filter.trim().toLowerCase();
    const m = new Map<string, Course[]>();
    courses
      .filter((c) => !f || c.code.toLowerCase().includes(f) || c.name.toLowerCase().includes(f))
      .forEach((c) => {
        const k = `${c.year} — Semester ${c.semester}`;
        m.set(k, [...(m.get(k) ?? []), c]);
      });
    return [...m.entries()];
  }, [courses, filter]);

  const saveOfficialText = async () => {
    if (!editing) return;
    try {
      await api.editPlaceholder(editing.id, editing.text);
      notify("Official CO text saved.", "success");
      setEditing(null);
      if (course) load(course.id);
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  };

  const anyPlaceholder = detail?.outcomes.some((o) => o.placeholder);

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-semibold text-navy">Courses &amp; Official COs</h1>
        <p className="text-sm text-muted">
          {courses.length} courses · 2023 pattern (2024–25). Select a course to see its marks scheme and Course Outcomes.
        </p>
      </div>

      <div className="grid gap-6 xl:grid-cols-5">
        <section className="card xl:col-span-2">
          <div className="border-b border-line p-3">
            <input className="input w-full" placeholder="Search by code or name…" value={filter} onChange={(e) => setFilter(e.target.value)} />
          </div>
          <div className="max-h-[70vh] overflow-y-auto">
            {groups.map(([label, list]) => (
              <div key={label}>
                <div className="sticky top-0 bg-page px-3 py-1.5 text-xs font-semibold uppercase tracking-wide text-muted">{label}</div>
                {list.map((c) => (
                  <button
                    key={c.id}
                    onClick={() => onSelect(c.id)}
                    className={`block w-full border-b border-line px-3 py-2 text-left hover:bg-page ${course?.id === c.id ? "bg-page" : ""}`}
                  >
                    <div className="flex items-baseline justify-between gap-2">
                      <span className="text-sm font-medium text-navy">{c.code}</span>
                      <span className="text-xs text-muted">Cr {c.credits}</span>
                    </div>
                    <div className="text-sm">{c.name}</div>
                    <div className="text-xs text-muted">{c.courseType}</div>
                  </button>
                ))}
              </div>
            ))}
            {groups.length === 0 && <div className="p-4 text-sm text-muted">No courses match.</div>}
          </div>
        </section>

        <section className="space-y-4 xl:col-span-3">
          {!detail && <div className="card p-6 text-sm text-muted">Select a course from the list to view its details.</div>}
          {detail && (
            <>
              <div className="card p-4">
                <div className="text-xs font-semibold uppercase tracking-wide text-muted">
                  {detail.course.year} · Semester {detail.course.semester} · {detail.course.courseType}
                </div>
                <h2 className="mt-1 text-lg font-semibold text-navy">
                  {detail.course.code} — {detail.course.name}
                </h2>
                <div className="mt-3 grid grid-cols-5 gap-3 text-center">
                  {[
                    ["Credits", detail.course.credits],
                    ["ISE", detail.course.iseMarks],
                    ["ESE", detail.course.eseMarks],
                    ["Pr/Or", detail.course.prOrMarks],
                    ["Total", detail.course.totalMarks],
                  ].map(([k, v]) => (
                    <div key={k as string} className="rounded border border-line bg-page py-2">
                      <div className="text-xs text-muted">{k}</div>
                      <div className="text-lg font-semibold text-navy">{v}</div>
                    </div>
                  ))}
                </div>
              </div>

              {anyPlaceholder && (
                <div className="rounded border border-warn bg-white p-3 text-sm text-warn">
                  Official CO text for this course was not supplied, so the COs below are <b>auto-drafted placeholders</b>. Replace
                  each with the official wording (Edit) before relying on mappings or attainment.
                </div>
              )}

              <div className="card overflow-hidden">
                <table className="w-full">
                  <thead>
                    <tr>
                      <th className="th w-16">CO</th>
                      <th className="th">Course Outcome</th>
                    </tr>
                  </thead>
                  <tbody>
                    {detail.outcomes.map((o) => (
                      <tr key={o.id}>
                        <td className="td font-medium text-navy">CO{o.coNumber}</td>
                        <td className="td">
                          {editing?.id === o.id ? (
                            <div className="space-y-2">
                              <textarea
                                className="input w-full"
                                rows={2}
                                value={editing.text}
                                onChange={(e) => setEditing({ id: o.id, text: e.target.value })}
                              />
                              <div className="flex gap-2">
                                <button className="btn-primary" onClick={saveOfficialText} disabled={!user.name.trim()}>
                                  Save
                                </button>
                                <button className="btn-outline" onClick={() => setEditing(null)}>Cancel</button>
                              </div>
                            </div>
                          ) : (
                            <div className="flex items-start justify-between gap-3">
                              <span>
                                {o.description}
                                {o.placeholder && (
                                  <span className="ml-2 rounded border border-warn px-1.5 py-0.5 text-[10px] font-semibold uppercase text-warn">
                                    placeholder
                                  </span>
                                )}
                              </span>
                              {o.placeholder && (
                                <button
                                  className="btn-outline shrink-0"
                                  onClick={() => setEditing({ id: o.id, text: o.description })}
                                  title={user.name.trim() ? "" : "Enter your name in the top bar first"}
                                >
                                  Edit
                                </button>
                              )}
                            </div>
                          )}
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
            </>
          )}
        </section>
      </div>
    </div>
  );
}
