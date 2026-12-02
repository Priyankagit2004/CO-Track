import { useCallback, useEffect, useState } from "react";
import { Bar, BarChart, CartesianGrid, LabelList, ResponsiveContainer, Tooltip, XAxis, YAxis } from "recharts";
import { api, errorMessage } from "../api";
import type { Attainment, MappingMatrix, Settings } from "../types";
import type { ViewProps } from "../App";
import { detectBloom } from "../utils/bloom";

const f2 = (v: number | null | undefined) => (v == null ? "–" : v.toFixed(2));

export default function AttainmentView({ course, notify }: ViewProps) {
  const [data, setData] = useState<Attainment | null>(null);
  const [matrix, setMatrix] = useState<MappingMatrix | null>(null);
  const [form, setForm] = useState<{ pass: string; l1: string; l2: string } | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    if (!course) {
      setData(null);
      setMatrix(null);
      return;
    }
    try {
      const [d, m] = await Promise.all([api.attainment(course.id), api.matrix(course.id)]);
      setData(d);
      setMatrix(m);
      setForm({ pass: String(d.settings.passPercent), l1: String(d.settings.level1Upper), l2: String(d.settings.level2Upper) });
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  }, [course, notify]);

  useEffect(() => {
    setData(null);
    setMatrix(null);
    setForm(null);
    load();
  }, [load]);

  if (!course) return <div className="card p-6 text-sm text-muted">Select a course in the top bar to see its attainment.</div>;

  const save = async () => {
    if (!form) return;
    const s: Settings = { passPercent: Number(form.pass), level1Upper: Number(form.l1), level2Upper: Number(form.l2) };
    if ([s.passPercent, s.level1Upper, s.level2Upper].some((n) => Number.isNaN(n))) {
      return notify("Enter numbers in all three threshold fields.", "error");
    }
    setBusy(true);
    try {
      await api.saveSettings(course.id, s);
      await load();
      notify("Thresholds saved and attainment recalculated.", "success");
    } catch (e) {
      notify(await errorMessage(e), "error");
    } finally {
      setBusy(false);
    }
  };

  const exportFile = async (kind: "pdf" | "xlsx") => {
    try {
      await (kind === "pdf" ? api.downloadPdf(course.id) : api.downloadXlsx(course.id));
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  };

  const chart = (data?.poAttainment ?? []).map((p) => ({ po: p.po, attainment: p.attainment ?? 0, mapped: p.attainment != null }));
  const noMarks = data != null && data.assessments.length === 0;

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-navy">CO &amp; PO Attainment</h1>
          <p className="text-sm text-muted">{course.code} — {course.name}</p>
        </div>
        <div className="flex gap-2">
          <button className="btn-outline" onClick={() => exportFile("pdf")}>Download PDF report</button>
          <button className="btn-outline" onClick={() => exportFile("xlsx")}>Download Excel report</button>
        </div>
      </div>

      {/* thresholds */}
      {form && (
        <section className="card p-4">
          <div className="mb-3 text-sm font-semibold text-navy">Attainment thresholds (this course)</div>
          <div className="flex flex-wrap items-end gap-4">
            {[
              ["pass", "Student pass % of CO max", "≥ this % of the CO's maximum marks = passed"],
              ["l1", "Level 1 upper boundary %", "P ≤ this → level 1"],
              ["l2", "Level 2 upper boundary %", "P ≤ this → level 2, above → level 3"],
            ].map(([k, label, hint]) => (
              <label key={k} className="block">
                <span className="mb-1 block text-xs font-semibold uppercase tracking-wide text-muted">{label}</span>
                <input
                  type="number"
                  min={0}
                  max={100}
                  step="0.5"
                  className="input w-36"
                  value={form[k as "pass" | "l1" | "l2"]}
                  onChange={(e) => setForm({ ...form, [k]: e.target.value })}
                />
                <span className="mt-1 block text-[11px] text-muted">{hint}</span>
              </label>
            ))}
            <button className="btn-primary" disabled={busy} onClick={save}>Save &amp; recalculate</button>
          </div>
          <p className="mt-3 text-xs text-muted">
            P = % of <b>all</b> students (absentees included) who reached the pass %. Final CO level = simple average of the CO&apos;s level over all uploaded assessments.
          </p>
        </section>
      )}

      {noMarks && (
        <div className="rounded border border-warn bg-white p-3 text-sm text-warn">
          No marks uploaded for this course yet. Use <b>Excel Marks Upload</b> first; CO levels appear after that.
        </div>
      )}

      {/* CO table */}
      {data && (
        <section className="card overflow-x-auto">
          <div className="border-b border-line px-4 py-3 text-sm font-semibold text-navy">CO Attainment</div>
          <table className="w-full min-w-[720px]">
            <thead>
              <tr>
                <th className="th w-14">CO</th>
                <th className="th w-28">Bloom&apos;s</th>
                <th className="th">Description</th>
                {data.assessments.map((a) => (
                  <th key={a} className="th text-center">{a} <span className="normal-case">(% passed · lvl)</span></th>
                ))}
                <th className="th w-20 text-center normal-case">level</th>
              </tr>
            </thead>
            <tbody>
              {data.coAttainment.map((co) => {
                const bloom = detectBloom(co.description);
                return (
                  <tr key={co.coNumber}>
                    <td className="td font-medium text-navy">CO{co.coNumber}</td>
                    <td className="td">
                      <span className="rounded border border-line bg-page px-1.5 py-0.5 text-[11px] font-medium text-navy">
                        {bloom.level} · {bloom.label}
                      </span>
                    </td>
                    <td className="td">{co.description}</td>
                    {data.assessments.map((a) => {
                      const p = co.perAssessment.find((x) => x.assessment === a);
                      return (
                        <td key={a} className="td text-center text-xs" title={p ? `${p.passed} of ${p.totalStudents} passed (${p.absent} absent), max ${p.maxMarks}` : "CO not assessed here"}>
                          {p ? `${p.percentPassed.toFixed(1)}% · ${p.level}` : "–"}
                        </td>
                      );
                    })}
                    <td className="td text-center text-base font-semibold text-navy">{f2(co.level)}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </section>
      )}

      {/* Achieved CO x PO Attainment Matrix ((CO Level x Weight) / 3) */}
      {data && matrix && (
        <section className="card overflow-x-auto">
          <div className="flex flex-wrap items-center justify-between gap-2 border-b border-line px-4 py-3">
            <span className="text-sm font-semibold text-navy">Achieved CO–PO Attainment Matrix</span>
            <span className="text-xs text-muted">Cell formula: (CO Level × Approved Mapping Weight) ÷ 3</span>
          </div>
          <table className="w-full min-w-[760px]">
            <thead>
              <tr>
                <th className="th w-16">CO</th>
                <th className="th w-20 text-center">CO Lvl</th>
                {data.poAttainment.map((p) => (
                  <th key={p.po} className="th text-center" title={p.title}>{p.po}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {data.coAttainment.map((co) => {
                const mRow = matrix.rows.find((r) => r.coNumber === co.coNumber);
                return (
                  <tr key={co.coNumber}>
                    <td className="td font-medium text-navy">CO{co.coNumber}</td>
                    <td className="td text-center font-semibold text-navy">{f2(co.level)}</td>
                    {data.poAttainment.map((p) => {
                      const cell = mRow?.cells.find((c) => c.po === p.po);
                      const isApproved = cell?.status === "APPROVED" && (cell?.strength ?? 0) > 0;
                      const achieved = isApproved && co.level != null ? (co.level * cell!.strength) / 3 : null;
                      return (
                        <td
                          key={p.po}
                          className="td text-center text-xs"
                          title={
                            isApproved && co.level != null
                              ? `(${co.level.toFixed(2)} × ${cell!.strength}) / 3 = ${achieved!.toFixed(2)}`
                              : isApproved
                              ? `Approved weight: ${cell!.strength} (awaiting marks)`
                              : "Not mapped / pending approval"
                          }
                        >
                          {achieved != null ? (
                            <span className="font-medium text-navy">{achieved.toFixed(2)}</span>
                          ) : (
                            <span className="text-muted">–</span>
                          )}
                        </td>
                      );
                    })}
                  </tr>
                );
              })}
              <tr className="bg-page font-semibold">
                <td className="td text-navy" colSpan={2}>PO Average</td>
                {data.poAttainment.map((p) => (
                  <td key={p.po} className="td text-center text-navy">
                    {f2(p.attainment)}
                  </td>
                ))}
              </tr>
            </tbody>
          </table>
        </section>
      )}

      {/* PO Summary & Chart */}
      {data && (
        <div className="grid gap-6 xl:grid-cols-2">
          <section className="card overflow-hidden">
            <div className="border-b border-line px-4 py-3 text-sm font-semibold text-navy">PO Attainment (PO1–PO11)</div>
            {data.unapprovedMappings > 0 && (
              <div className="border-b border-line px-4 py-2 text-xs text-warn">
                {data.unapprovedMappings} mapping(s) are pending approval and are excluded from these figures.
              </div>
            )}
            {data.approvedMappings === 0 && (
              <div className="border-b border-line px-4 py-2 text-xs text-warn">No approved CO–PO mappings yet — approve mappings to compute PO attainment.</div>
            )}
            <table className="w-full">
              <thead>
                <tr>
                  <th className="th w-16">PO</th>
                  <th className="th">Title</th>
                  <th className="th w-24 text-center">Attainment</th>
                  <th className="th w-20 text-center">Mapped COs</th>
                </tr>
              </thead>
              <tbody>
                {data.poAttainment.map((p) => (
                  <tr key={p.po}>
                    <td className="td font-medium text-navy">{p.po}</td>
                    <td className="td">{p.title}</td>
                    <td className="td text-center font-semibold">{f2(p.attainment)}</td>
                    <td className="td text-center text-muted">{p.contributingMappings}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </section>

          <section className="card p-4">
            <div className="mb-2 text-sm font-semibold text-navy">PO attainment chart (scale 0–3)</div>
            <div style={{ width: "100%", height: 360 }}>
              <ResponsiveContainer>
                <BarChart data={chart} margin={{ top: 20, right: 10, left: -10, bottom: 0 }}>
                  <CartesianGrid stroke="#DCE3EA" vertical={false} />
                  <XAxis dataKey="po" tick={{ fill: "#687789", fontSize: 12 }} />
                  <YAxis domain={[0, 3]} ticks={[0, 1, 2, 3]} tick={{ fill: "#687789", fontSize: 12 }} />
                  <Tooltip formatter={(v: number, _n, item) => [item.payload.mapped ? v.toFixed(2) : "not mapped / no data", "Attainment"]} />
                  <Bar dataKey="attainment" fill="#315A7D" radius={[3, 3, 0, 0]}>
                    <LabelList dataKey="attainment" position="top" formatter={(v: number) => (v > 0 ? v.toFixed(2) : "")} style={{ fill: "#263445", fontSize: 11 }} />
                  </Bar>
                </BarChart>
              </ResponsiveContainer>
            </div>
          </section>
        </div>
      )}
    </div>
  );
}