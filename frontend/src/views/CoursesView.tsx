import { useEffect, useMemo, useState } from "react";
import { api, errorMessage } from "../api";
import type { Course, CourseDetail } from "../types";
import type { ViewProps } from "../App";

interface Props extends ViewProps {
  courses: Course[];
  onSelect: (id: number) => void;
  onCoursesChanged?: () => void;
  academicYear: string;
  department: string;
}

const BLOOM_LEVELS = [
  { level: 1, short: "L1", label: "Remember" },
  { level: 2, short: "L2", label: "Understand" },
  { level: 3, short: "L3", label: "Apply" },
  { level: 4, short: "L4", label: "Analyze" },
  { level: 5, short: "L5", label: "Evaluate" },
  { level: 6, short: "L6", label: "Create" },
];

export default function CoursesView({ courses, course, onSelect, onCoursesChanged, academicYear, department, user, notify }: Props) {
  const canManageCourses = user.role === "DEPARTMENT_ADMIN" || user.role === "SUPER_ADMIN";
  const canEditCos = user.canEdit && user.role !== "HOD";
  const [detail, setDetail] = useState<CourseDetail | null>(null);
  const [localCourses, setLocalCourses] = useState<Course[]>(courses);
  const [filter, setFilter] = useState("");
  const [editing, setEditing] = useState<{ id: number; text: string; bloomLevels: number[] } | null>(null);

  const [confirmDeleteCoId, setConfirmDeleteCoId] = useState<number | null>(null);
  const [confirmDeleteCourse, setConfirmDeleteCourse] = useState(false);

  const [addingCo, setAddingCo] = useState(false);
  const [newCoText, setNewCoText] = useState("");
  const [newCoBlooms, setNewCoBlooms] = useState<number[]>([]);

  const [showAddSubject, setShowAddSubject] = useState(false);
  const [subCode, setSubCode] = useState("");
  const [subName, setSubName] = useState("");
  const [subType, setSubType] = useState("Theory");
  const [subSemester, setSubSemester] = useState(3);
  const [subCredits, setSubCredits] = useState(3);
  const [subIse, setSubIse] = useState(50);
  const [subEse, setSubEse] = useState(50);
  const [subPrOr, setSubPrOr] = useState(0);
  const [subCos, setSubCos] = useState<string[]>(["", "", "", ""]);
  const [savingSubject, setSavingSubject] = useState(false);

  useEffect(() => {
    setLocalCourses(courses);
  }, [courses]);

  useEffect(() => {
    if (!canManageCourses) {
      setShowAddSubject(false);
      setConfirmDeleteCourse(false);
    }
  }, [canManageCourses]);

  useEffect(() => {
    if (!canEditCos) {
      setAddingCo(false);
      setEditing(null);
      setConfirmDeleteCoId(null);
    }
  }, [canEditCos]);

  const refreshCourseList = async () => {
    try {
      onCoursesChanged?.();
      return localCourses.filter(c=>c.id!==detail?.course.id);
    } catch {
      return localCourses;
    }
  };

  const load = (id: number) =>
    api.course(id).then(setDetail).catch(async (e) => notify(await errorMessage(e), "error"));

  useEffect(() => {
    if (course) {
      load(course.id);
      setEditing(null);
      setAddingCo(false);
      setNewCoText("");
      setNewCoBlooms([]);
      setConfirmDeleteCoId(null);
      setConfirmDeleteCourse(false);
    } else {
      setDetail(null);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [course?.id]);

  const groups = useMemo(() => {
    const f = filter.trim().toLowerCase();
    const m = new Map<string, Course[]>();
    localCourses
      .filter((c) => !f || c.code.toLowerCase().includes(f) || c.name.toLowerCase().includes(f))
      .forEach((c) => {
        const k = [c.year,`Semester ${c.semester}`].filter(Boolean).join(" · ");
        m.set(k, [...(m.get(k) ?? []), c]);
      });
    return [...m.entries()];
  }, [localCourses, filter]);

  const toggleLevel = (current: number[], lvl: number) =>
    current.includes(lvl)
      ? current.filter((x) => x !== lvl)
      : [...current, lvl].sort((a, b) => a - b);

  const saveOfficialText = async () => {
    if (!editing) return;
    if (editing.bloomLevels.length === 0) {
      notify("Select at least one Bloom's level.", "error");
      return;
    }
    try {
      await api.updateOutcome(editing.id, {
        description: editing.text,
        bloomLevels: editing.bloomLevels,
      });
      notify("CO text and Bloom's levels saved.", "success");
      setEditing(null);
      if (course) load(course.id);
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  };

  const handleAddCo = async () => {
    if (!course || !newCoText.trim()) return;
    try {
      await api.addOutcome(course.id, {
        description: newCoText.trim(),
        bloomLevels: newCoBlooms.length > 0 ? newCoBlooms : undefined,
      });
      notify("New CO added.", "success");
      setNewCoText("");
      setNewCoBlooms([]);
      setAddingCo(false);
      load(course.id);
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  };

  const handleDeleteCo = async (outcomeId: number, coNumber: number) => {
    if (!course) return;
    try {
      await api.deleteOutcome(course.id, outcomeId);
      notify(`CO${coNumber} deleted.`, "success");
      setConfirmDeleteCoId(null);
      if (editing?.id === outcomeId) setEditing(null);
      load(course.id);
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  };

  const handleDeleteSubject = async () => {
    if (!detail || !canManageCourses) return;
    const deletedCode = detail.course.code;
    try {
      await api.deleteCourse(detail.course.id);
      notify(`Subject ${deletedCode} deleted.`, "success");
      setConfirmDeleteCourse(false);
      const remaining = await refreshCourseList();
      if (remaining.length > 0) {
        onSelect(remaining[0].id);
      } else {
        setDetail(null);
      }
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  };

  const deriveYear = (sem: number) => {
    if (sem <= 2) return "FY";
    if (sem <= 4) return "SY";
    if (sem <= 6) return "TY";
    return "BTech";
  };

  const handleCreateSubject = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!canManageCourses) return;
    if (!subCode.trim() || !subName.trim()) {
      notify("Course code and name are required.", "error");
      return;
    }
    setSavingSubject(true);
    try {
      const created = await api.createCourse({
        code: subCode.trim().toUpperCase(),
        name: subName.trim(),
        courseType: subType,
        year: deriveYear(subSemester),
        semester: subSemester,
        credits: Number(subCredits) || 0,
        iseMarks: Number(subIse) || 0,
        eseMarks: Number(subEse) || 0,
        prOrMarks: Number(subPrOr) || 0,
        outcomes: subCos.map((c) => c.trim()).filter(Boolean),
      }, academicYear || undefined, department || undefined);
      notify(`Subject ${created.course.code} created.`, "success");
      setShowAddSubject(false);
      setSubCode("");
      setSubName("");
      setSubCos(["", "", "", ""]);
      await refreshCourseList();
      onSelect(created.course.id);
      setDetail(created);
    } catch (err) {
      notify(await errorMessage(err), "error");
    } finally {
      setSavingSubject(false);
    }
  };

  const anyPlaceholder = detail?.outcomes.some((o) => o.placeholder);

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-xl font-semibold text-navy">Courses &amp; Official COs</h1>
          <p className="text-sm text-muted">
            {localCourses.length} courses · 2023 curriculum pattern. Select a course to view, edit, or manage its Course Outcomes.
          </p>
        </div>
        {canManageCourses && (
          <button
            type="button"
            className="btn-primary"
            onClick={() => setShowAddSubject((v) => !v)}
            title="Add a new subject and its COs"
          >
            {showAddSubject ? "Close Form" : "+ Add Subject"}
          </button>
        )}
      </div>

      {canManageCourses && showAddSubject && (
        <form onSubmit={handleCreateSubject} className="card space-y-4 p-4">
          <div className="flex items-center justify-between border-b border-line pb-2">
            <h2 className="text-base font-semibold text-navy">Add New Subject</h2>
            <button type="button" className="text-xs text-muted hover:text-navy" onClick={() => setShowAddSubject(false)}>
              Cancel
            </button>
          </div>

          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <div>
              <label className="mb-1 block text-xs font-medium text-muted">Course Code *</label>
              <input
                className="input w-full"
                placeholder="e.g. 23PCEC605"
                value={subCode}
                onChange={(e) => setSubCode(e.target.value)}
                required
              />
            </div>
            <div className="sm:col-span-2">
              <label className="mb-1 block text-xs font-medium text-muted">Subject Name *</label>
              <input
                className="input w-full"
                placeholder="e.g. EMBEDDED SYSTEM DESIGN"
                value={subName}
                onChange={(e) => setSubName(e.target.value)}
                required
              />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-muted">Course Type</label>
              <select className="input w-full" value={subType} onChange={(e) => setSubType(e.target.value)}>
                <option value="Theory">Theory</option>
                <option value="Lab">Lab</option>
                <option value="Elective">Elective</option>
                <option value="Project">Project</option>
              </select>
            </div>
          </div>

          <div className="grid grid-cols-2 gap-3 sm:grid-cols-5">
            <div>
              <label className="mb-1 block text-xs font-medium text-muted">Semester</label>
              <select className="input w-full" value={subSemester} onChange={(e) => setSubSemester(Number(e.target.value))}>
                {[1, 2, 3, 4, 5, 6, 7, 8].map((s) => (
                  <option key={s} value={s}>Sem {s} ({deriveYear(s)})</option>
                ))}
              </select>
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-muted">Credits</label>
              <input type="number" min={0} max={10} className="input w-full" value={subCredits} onChange={(e) => setSubCredits(Number(e.target.value))} />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-muted">ISE Marks</label>
              <input type="number" min={0} max={200} className="input w-full" value={subIse} onChange={(e) => setSubIse(Number(e.target.value))} />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-muted">ESE Marks</label>
              <input type="number" min={0} max={200} className="input w-full" value={subEse} onChange={(e) => setSubEse(Number(e.target.value))} />
            </div>
            <div>
              <label className="mb-1 block text-xs font-medium text-muted">Pr/Or Marks</label>
              <input type="number" min={0} max={200} className="input w-full" value={subPrOr} onChange={(e) => setSubPrOr(Number(e.target.value))} />
            </div>
          </div>

          <div className="space-y-2">
            <div className="flex items-center justify-between">
              <label className="text-xs font-medium text-muted">Course Outcomes (COs)</label>
              <button
                type="button"
                className="btn-outline text-xs"
                onClick={() => setSubCos([...subCos, ""])}
              >
                + Add CO Row
              </button>
            </div>
            {subCos.map((coVal, idx) => (
              <div key={idx} className="flex items-center gap-2">
                <span className="w-12 text-xs font-semibold text-navy">CO{idx + 1}</span>
                <input
                  className="input flex-1"
                  placeholder={`Enter CO${idx + 1} statement...`}
                  value={coVal}
                  onChange={(e) => {
                    const next = [...subCos];
                    next[idx] = e.target.value;
                    setSubCos(next);
                  }}
                />
                {subCos.length > 1 && (
                  <button
                    type="button"
                    className="btn-outline text-xs"
                    onClick={() => setSubCos(subCos.filter((_, i) => i !== idx))}
                  >
                    Remove
                  </button>
                )}
              </div>
            ))}
          </div>

          <div className="flex justify-end gap-2 pt-2">
            <button type="button" className="btn-outline" onClick={() => setShowAddSubject(false)}>
              Cancel
            </button>
            <button type="submit" className="btn-primary" disabled={savingSubject}>
              {savingSubject ? "Creating..." : "Create Subject"}
            </button>
          </div>
        </form>
      )}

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
                <div className="flex flex-wrap items-start justify-between gap-2">
                  <div>
                    <div className="text-xs font-semibold uppercase tracking-wide text-muted">
                      {detail.course.year} · Semester {detail.course.semester} · {detail.course.courseType}
                    </div>
                    <h2 className="mt-1 text-lg font-semibold text-navy">
                      {detail.course.code} — {detail.course.name}
                    </h2>
                  </div>

                  {canManageCourses && (!confirmDeleteCourse ? (
                    <button
                      type="button"
                      className="btn-outline text-xs text-red-600 hover:bg-red-50"
                      onClick={() => setConfirmDeleteCourse(true)}
                      disabled={course?.archived}
                      title="Delete this subject"
                    >
                      Delete Subject
                    </button>
                  ) : (
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        className="rounded bg-red-600 px-2.5 py-1 text-xs font-medium text-white hover:bg-red-700"
                        onClick={handleDeleteSubject}
                      >
                        Confirm Delete
                      </button>
                      <button
                        type="button"
                        className="btn-outline text-xs"
                        onClick={() => setConfirmDeleteCourse(false)}
                      >
                        Cancel
                      </button>
                    </div>
                  ))}
                </div>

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
                  Some COs below are <b>auto-drafted placeholders</b>. Replace them with official wording before relying on mappings or attainment.
                </div>
              )}

              <div className="card overflow-hidden">
                <div className="flex items-center justify-between border-b border-line px-4 py-2.5">
                  <span className="text-xs font-semibold uppercase tracking-wide text-muted">
                    Course Outcomes ({detail.outcomes.length})
                  </span>
                  {canEditCos && (
                    <button
                      type="button"
                      className="btn-outline text-xs"
                      onClick={() => {
                        setAddingCo((v) => !v);
                        setNewCoText("");
                        setNewCoBlooms([]);
                      }}
                    >
                      {addingCo ? "Cancel" : "+ Add CO"}
                    </button>
                  )}
                </div>

                {canEditCos && addingCo && (
                  <div className="space-y-2 border-b border-line bg-page p-3">
                    <div className="text-xs font-semibold text-navy">
                      New CO{detail.outcomes.length + 1} Description
                    </div>
                    <textarea
                      className="input w-full"
                      rows={2}
                      placeholder="Enter Course Outcome statement..."
                      value={newCoText}
                      onChange={(e) => setNewCoText(e.target.value)}
                    />
                    <div className="flex flex-wrap items-center gap-1.5">
                      <span className="text-xs text-muted">Bloom&apos;s levels (leave blank to auto-detect):</span>
                      {BLOOM_LEVELS.map((b) => {
                        const checked = newCoBlooms.includes(b.level);
                        return (
                          <button
                            key={b.level}
                            type="button"
                            onClick={() => setNewCoBlooms((prev) => toggleLevel(prev, b.level))}
                            className={`rounded border px-2 py-0.5 text-xs ${
                              checked
                                ? "border-navy bg-navy text-white"
                                : "border-line bg-white text-muted hover:text-navy"
                            }`}
                          >
                            {b.short} · {b.label}
                          </button>
                        );
                      })}
                    </div>
                    <div className="flex gap-2">
                      <button
                        type="button"
                        className="btn-primary"
                        onClick={handleAddCo}
                        disabled={!newCoText.trim()}
                      >
                        Save CO
                      </button>
                      <button type="button" className="btn-outline" onClick={() => setAddingCo(false)}>
                        Cancel
                      </button>
                    </div>
                  </div>
                )}

                <table className="w-full">
                  <thead>
                    <tr>
                      <th className="th w-40">CO &amp; Bloom&apos;s</th>
                      <th className="th">Course Outcome</th>
                      {canEditCos && <th className="th w-44 text-right">Actions</th>}
                    </tr>
                  </thead>
                  <tbody>
                    {detail.outcomes.map((o) => {
                      const levels = o.bloomLevels?.length ? o.bloomLevels : [2];
                      return (
                        <tr key={o.id}>
                          <td className="td align-top font-medium text-navy">
                            <div>CO{o.coNumber}</div>
                            <div className="mt-1 flex flex-wrap gap-1">
                              {levels.map((lvl) => {
                                const meta = BLOOM_LEVELS.find((b) => b.level === lvl);
                                return (
                                  <span
                                    key={lvl}
                                    className="inline-block rounded border border-line bg-page px-1.5 py-0.5 text-[10px] font-medium text-muted"
                                  >
                                    L{lvl}{meta ? ` · ${meta.label}` : ""}
                                  </span>
                                );
                              })}
                            </div>
                          </td>
                          <td className="td">
                            {canEditCos && editing?.id === o.id ? (
                              <div className="space-y-2">
                                <textarea
                                  className="input w-full"
                                  rows={2}
                                  value={editing.text}
                                  onChange={(e) => setEditing({ ...editing, text: e.target.value })}
                                />
                                <div className="flex flex-wrap items-center gap-1.5">
                                  <span className="text-xs text-muted">Bloom&apos;s levels:</span>
                                  {BLOOM_LEVELS.map((b) => {
                                    const checked = editing.bloomLevels.includes(b.level);
                                    return (
                                      <button
                                        key={b.level}
                                        type="button"
                                        onClick={() =>
                                          setEditing({
                                            ...editing,
                                            bloomLevels: toggleLevel(editing.bloomLevels, b.level),
                                          })
                                        }
                                        className={`rounded border px-2 py-0.5 text-xs ${
                                          checked
                                            ? "border-navy bg-navy text-white"
                                            : "border-line bg-white text-muted hover:text-navy"
                                        }`}
                                      >
                                        {b.short} · {b.label}
                                      </button>
                                    );
                                  })}
                                </div>
                                <div className="flex gap-2">
                                  <button type="button" className="btn-primary" onClick={saveOfficialText}>
                                    Save
                                  </button>
                                  <button type="button" className="btn-outline" onClick={() => setEditing(null)}>Cancel</button>
                                </div>
                              </div>
                            ) : (
                              <span>
                                {o.description}
                                {o.placeholder && (
                                  <span className="ml-2 rounded border border-warn px-1.5 py-0.5 text-[10px] font-semibold uppercase text-warn">
                                    placeholder
                                  </span>
                                )}
                              </span>
                            )}
                          </td>
                          {canEditCos && (
                            <td className="td text-right align-top">
                              {editing?.id !== o.id && (
                                <div className="inline-flex gap-1.5">
                                  {confirmDeleteCoId === o.id ? (
                                    <>
                                      <button
                                        type="button"
                                        className="rounded bg-red-600 px-2 py-1 text-xs font-medium text-white hover:bg-red-700"
                                        onClick={() => handleDeleteCo(o.id, o.coNumber)}
                                      >
                                        Confirm
                                      </button>
                                      <button
                                        type="button"
                                        className="btn-outline text-xs"
                                        onClick={() => setConfirmDeleteCoId(null)}
                                      >
                                        Cancel
                                      </button>
                                    </>
                                  ) : (
                                    <>
                                      <button
                                        type="button"
                                        className="btn-outline"
                                        onClick={() =>
                                          setEditing({
                                            id: o.id,
                                            text: o.description,
                                            bloomLevels: [...levels],
                                          })
                                        }
                                        title="Edit CO wording & Bloom's levels"
                                      >
                                        Edit
                                      </button>
                                      <button
                                        type="button"
                                        className="btn-outline text-red-600 hover:bg-red-50"
                                        onClick={() => setConfirmDeleteCoId(o.id)}
                                        title="Delete this CO"
                                      >
                                        Delete
                                      </button>
                                    </>
                                  )}
                                </div>
                              )}
                            </td>
                          )}
                        </tr>
                      );
                    })}
                    {detail.outcomes.length === 0 && (
                      <tr>
                        <td colSpan={canEditCos ? 3 : 2} className="td text-center text-sm text-muted">
                          No Course Outcomes defined yet{canEditCos ? <>; click &ldquo;+ Add CO&rdquo; above to add one</> : ""}.
                        </td>
                      </tr>
                    )}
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
