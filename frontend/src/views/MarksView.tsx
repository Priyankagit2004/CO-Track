import { useCallback, useEffect, useRef, useState } from "react";
import { api, errorMessage } from "../api";
import type { AssessmentSummary, UploadResult } from "../types";
import type { ViewProps } from "../App";

const ASSESSMENTS = [
  { key: "T1", label: "T1 (Test 1)" },
  { key: "T2", label: "T2 (Test 2)" },
  { key: "ESE", label: "ESE (End-Semester Evaluation)" },
  { key: "PR_OR", label: "Pr/Or (Practical / Oral)" },
];

export default function MarksView({ course, notify }: ViewProps) {
  const [assessment, setAssessment] = useState("T1");
  const [file, setFile] = useState<File | null>(null);
  const [result, setResult] = useState<UploadResult | null>(null);
  const [summary, setSummary] = useState<AssessmentSummary[]>([]);
  const [busy, setBusy] = useState(false);
  const fileRef = useRef<HTMLInputElement>(null);

  const load = useCallback(async () => {
    if (!course) return setSummary([]);
    try {
      setSummary(await api.marksSummary(course.id));
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  }, [course, notify]);

  useEffect(() => {
    setResult(null);
    setFile(null);
    if (fileRef.current) fileRef.current.value = "";
    load();
  }, [load]);

  if (!course) return <div className="card p-6 text-sm text-muted">Select a course in the top bar to upload marks.</div>;

  const template = async () => {
    try {
      await api.downloadTemplate(course.id, assessment);
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  };

  const upload = async () => {
    if (!file) return;
    setBusy(true);
    setResult(null);
    try {
      const r = await api.upload(course.id, assessment, file);
      setResult(r);
      if (r.success) {
        notify(`${assessment}: ${r.students} students uploaded.`, "success");
        setFile(null);
        if (fileRef.current) fileRef.current.value = "";
        load();
      }
    } catch (e) {
      notify(await errorMessage(e), "error");
    } finally {
      setBusy(false);
    }
  };

  const remove = async (a: string) => {
    if (!window.confirm(`Delete the uploaded ${a} marks for ${course.code}? Attainment will be recalculated without them.`)) return;
    try {
      await api.deleteMarks(course.id, a);
      notify(`${a} marks deleted.`, "success");
      load();
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  };

  const already = summary.some((s) => s.assessment === assessment);

  return (
    <div className="space-y-6">
      <div>
        <h1 className="text-xl font-semibold text-navy">Excel Marks Upload</h1>
        <p className="text-sm text-muted">
          {course.code} — {course.name} · ISE {course.iseMarks} · ESE {course.eseMarks} · Pr/Or {course.prOrMarks}
        </p>
      </div>

      <div className="grid gap-6 lg:grid-cols-2">
        <section className="card space-y-4 p-4">
          <div>
            <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-muted">1 · Assessment component</label>
            <select className="input w-full" value={assessment} onChange={(e) => { setAssessment(e.target.value); setResult(null); }}>
              {ASSESSMENTS.map((a) => (
                <option key={a.key} value={a.key}>{a.label}</option>
              ))}
            </select>
          </div>

          <div>
            <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-muted">2 · Template</label>
            <button className="btn-outline" onClick={template}>Download .xlsx template for {course.code}</button>
            <p className="mt-2 text-xs text-muted">
              Row 1 (<b>CO_MAP</b>) = CO assessed per question (e.g. CO1, CO2; add or rename question columns freely). Row 2 (<b>MAX_MARKS</b>) = max marks per question (yellow cells).
              Row 3 = Roll No, Student Name, Q1, Q2… Absent: type <b>AB</b> / <b>Absent</b> or leave blank — recorded as 0 and still counted in the student total.
            </p>
          </div>

          <div>
            <label className="mb-1 block text-xs font-semibold uppercase tracking-wide text-muted">3 · Upload filled template</label>
            <input
              ref={fileRef}
              type="file"
              accept=".xlsx"
              className="block w-full text-sm file:mr-3 file:rounded file:border file:border-line file:bg-white file:px-3 file:py-1.5 file:text-sm"
              onChange={(e) => { setFile(e.target.files?.[0] ?? null); setResult(null); }}
            />
            {already && (
              <p className="mt-2 text-xs text-warn">{assessment} marks already exist for this course; uploading will replace them.</p>
            )}
            <button className="btn-primary mt-3" disabled={!file || busy} onClick={upload}>
              {busy ? "Validating…" : "Validate & upload"}
            </button>
          </div>

          {result && !result.success && (
            <div className="rounded border border-warn p-3">
              <div className="mb-1 text-sm font-semibold text-warn">Nothing was saved — fix these and upload again:</div>
              <ul className="max-h-56 list-disc space-y-0.5 overflow-y-auto pl-5 text-sm">
                {result.errors.map((er, i) => <li key={i}>{er}</li>)}
              </ul>
            </div>
          )}
          {result && result.success && (
            <div className="rounded border border-success p-3 text-sm text-success">
              Uploaded {result.students} students across {result.cosAssessed} CO(s); {result.absentCells} absent entr{result.absentCells === 1 ? "y" : "ies"} recorded as 0.
              {result.replacedExisting && " Previous upload replaced."}
            </div>
          )}
        </section>

        <section className="card">
          <div className="border-b border-line px-4 py-3 text-sm font-semibold text-navy">Uploaded assessments</div>
          {summary.length === 0 ? (
            <div className="p-4 text-sm text-muted">No marks uploaded for this course yet.</div>
          ) : (
            <table className="w-full">
              <thead>
                <tr>
                  <th className="th">Assessment</th>
                  <th className="th">Students</th>
                  <th className="th">COs</th>
                  <th className="th">Absent</th>
                  <th className="th">Uploaded</th>
                  <th className="th" />
                </tr>
              </thead>
              <tbody>
                {summary.map((s) => (
                  <tr key={s.assessment}>
                    <td className="td font-medium text-navy">{s.assessment}</td>
                    <td className="td">{s.students}</td>
                    <td className="td">{s.cosAssessed}</td>
                    <td className="td">{s.absentCells}</td>
                    <td className="td text-xs text-muted">{s.uploadedAt?.replace("T", " ").slice(0, 16)}</td>
                    <td className="td text-right">
                      <button className="btn-outline" onClick={() => remove(s.assessment)}>Delete</button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
        </section>
      </div>
    </div>
  );
}