import { useCallback, useEffect, useState } from "react";
import { api, errorMessage } from "../api";
import type { MappingCell, MappingMatrix, MappingRow } from "../types";
import type { ViewProps } from "../App";
import { detectBloom } from "../utils/bloom";

const STRENGTH_LABEL = ["—", "1 · Low", "2 · Medium", "3 · High"];
const STRENGTH_BG = ["bg-white", "bg-[#E8EEF4]", "bg-[#C9D8E6]", "bg-[#9FB9D0]"];

const BLOOM_OPTIONS = [
  { level: "1", label: "1 · Remember" },
  { level: "2", label: "2 · Understand" },
  { level: "3", label: "3 · Apply" },
  { level: "4", label: "4 · Analyze" },
  { level: "5", label: "5 · Evaluate" },
  { level: "6", label: "6 · Create" },
];

function getInitialBloomLevel(description: string): string {
  const detected = detectBloom(description);
  const numeric = detected.level.replace(/^L/i, "");
  return ["1", "2", "3", "4", "5", "6"].includes(numeric) ? numeric : "2";
}

export default function MappingView({ course, user, notify }: ViewProps) {
  const [data, setData] = useState<MappingMatrix | null>(null);
  const [mode, setMode] = useState<"table" | "matrix">("table");
  const [busy, setBusy] = useState(false);
  const [bloomByOutcome, setBloomByOutcome] = useState<Record<number, string>>({});

  const canAct = user.name.trim().length > 0;

  const load = useCallback(async () => {
    if (!course) {
      setData(null);
      setBloomByOutcome({});
      return;
    }
    try {
      const matrix = await api.matrix(course.id);
      setData(matrix);
      setBloomByOutcome((prev) => {
        const next: Record<number, string> = {};
        for (const row of matrix.rows) {
          next[row.outcomeId] = prev[row.outcomeId] ?? getInitialBloomLevel(row.description);
        }
        return next;
      });
    } catch (e) {
      notify(await errorMessage(e), "error");
    }
  }, [course, notify]);

  useEffect(() => {
    setData(null);
    load();
  }, [load]);

  const run = async (fn: () => Promise<void>) => {
    setBusy(true);
    try {
      await fn();
      await load();
    } catch (e) {
      notify(await errorMessage(e), "error");
    } finally {
      setBusy(false);
    }
  };

  const suggest = () =>
    run(async () => {
      const r = await api.suggest(course!.id);
      notify(
        `AI suggestions: ${r.created} new, ${r.updated} refreshed, ${r.removed} stale removed. ` +
          `${r.skippedApproved} approved and ${r.skippedEdited} edited mapping(s) left untouched.`,
        "success",
      );
    });

  const approveAll = () =>
    run(async () => {
      const r = await api.approveAll(course!.id);
      notify(`${r.approved} mapping(s) approved.`, "success");
    });

  const approveOne = (cell: MappingCell) =>
    run(async () => {
      await api.approve(cell.mappingId!);
      notify(`${cell.po} approved.`, "success");
    });

  const confirmEdit = (cell: MappingCell) =>
    cell.status !== "APPROVED" ||
    window.confirm(`${cell.po} is already approved. Editing it will make it pending again until it is re-approved. Continue?`);

  const setStrength = (row: MappingRow, cell: MappingCell, strength: number) => {
    if (strength === cell.strength || !confirmEdit(cell)) return;
    run(async () => {
      await api.updateMapping(row.outcomeId, cell.po, strength);
    });
  };

  const setJustification = (row: MappingRow, cell: MappingCell, text: string) => {
    if ((cell.justification ?? "").trim() === text.trim()) return;
    if (!confirmEdit(cell)) return load();
    run(async () => {
      await api.updateMapping(row.outcomeId, cell.po, undefined, text);
    });
  };

  const handleBloomChange = (row: MappingRow, nextLevel: string) => {
    setBloomByOutcome((prev) => ({ ...prev, [row.outcomeId]: nextLevel }));
    notify(`CO${row.coNumber} Bloom's level set to ${nextLevel}.`, "success");
  };

  if (!course) return <Empty />;

  const placeholder = data?.rows.some((r) => r.placeholder);
  const flat = (data?.rows ?? []).flatMap((r) => r.cells.filter((c) => c.mappingId != null).map((c) => ({ row: r, cell: c })));

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-navy">AI CO–PO Mapping &amp; Approval</h1>
          <p className="text-sm text-muted">
            {course.code} — {course.name}. Only <b>approved</b> mappings count towards PO attainment.
          </p>
        </div>
        <div className="flex flex-wrap items-center gap-2">
          <div className="flex overflow-hidden rounded border border-line">
            {(["table", "matrix"] as const).map((m) => (
              <button
                key={m}
                onClick={() => setMode(m)}
                className={`px-3 py-1.5 text-sm ${mode === m ? "bg-navy text-white" : "bg-white hover:bg-page"}`}
              >
                {m === "table" ? "Table view" : "Matrix view"}
              </button>
            ))}
          </div>
          <button className="btn-outline" disabled={busy || !canAct} onClick={suggest}>Run AI suggestions</button>
          <button className="btn-success" disabled={busy || !canAct || !data || data.pendingCount === 0} onClick={approveAll}>
            Approve all{data && data.pendingCount > 0 ? ` (${data.pendingCount})` : ""}
          </button>
        </div>
      </div>

      {!canAct && (
        <div className="rounded border border-warn bg-white p-3 text-sm text-warn">
          Enter your name and choose your role (Faculty / Coordinator / HOD) in the top bar to edit or approve mappings.
        </div>
      )}
      {placeholder && (
        <div className="rounded border border-warn bg-white p-3 text-sm text-warn">
          This course has placeholder CO text. Suggestions are only meaningful once the official CO wording is entered (Courses view).
        </div>
      )}

      {data && (
        <div className="flex gap-4 text-sm text-muted">
          <span>Approved: <b className="text-success">{data.approvedCount}</b></span>
          <span>Pending: <b className="text-warn">{data.pendingCount}</b></span>
          <span>Strength: 1 Low · 2 Medium · 3 High · 0 removes</span>
        </div>
      )}

      {data && flat.length === 0 && (
        <div className="card p-6 text-sm text-muted">No mappings yet. Click <b>Run AI suggestions</b> to generate them for every CO.</div>
      )}

      {data && mode === "table" && flat.length > 0 && (
        <div className="card overflow-x-auto">
          <table className="w-full min-w-[1020px]">
            <thead>
              <tr>
                <th className="th w-14">CO</th>
                <th className="th w-40">Bloom&apos;s level</th>
                <th className="th w-28">PO</th>
                <th className="th w-36">Strength</th>
                <th className="th">Justification</th>
                <th className="th w-44">Status</th>
                <th className="th w-24" />
              </tr>
            </thead>
            <tbody>
              {data.rows.map((row) => {
                const cells = row.cells.filter((c) => c.mappingId != null);
                const bloomValue = bloomByOutcome[row.outcomeId] ?? getInitialBloomLevel(row.description);
                return cells.map((cell, i) => (
                  <tr key={cell.mappingId!} className={cell.strength === 0 ? "opacity-60" : ""}>
                    <td className="td font-medium text-navy" title={row.description}>
                      {i === 0 ? `CO${row.coNumber}` : ""}
                    </td>
                    <td className="td">
                      {i === 0 ? (
                        <select
                          aria-label={`Bloom's level for CO${row.coNumber}`}
                          className="input w-full min-w-[8.5rem]"
                          disabled={busy || !canAct}
                          value={bloomValue}
                          onChange={(e) => handleBloomChange(row, e.target.value)}
                        >
                          {BLOOM_OPTIONS.map((opt) => (
                            <option key={opt.level} value={opt.level}>
                              {opt.label}
                            </option>
                          ))}
                        </select>
                      ) : (
                        <span className="text-xs text-muted">{bloomValue}</span>
                      )}
                    </td>
                    <td className="td">
                      <span className="font-medium">{cell.po}</span>
                      <div className="max-w-[10rem] text-[11px] leading-tight text-muted">
                        {data.pos.find((p) => p.code === cell.po)?.title}
                      </div>
                    </td>
                    <td className="td">
                      <select
                        className="input w-full"
                        disabled={busy || !canAct}
                        value={cell.strength}
                        onChange={(e) => setStrength(row, cell, Number(e.target.value))}
                      >
                        <option value={0}>0 · Remove</option>
                        <option value={1}>{STRENGTH_LABEL[1]}</option>
                        <option value={2}>{STRENGTH_LABEL[2]}</option>
                        <option value={3}>{STRENGTH_LABEL[3]}</option>
                      </select>
                    </td>
                    <td className="td">
                      <textarea
                        key={`${cell.mappingId}-${cell.justification}`}
                        className="input w-full"
                        rows={2}
                        defaultValue={cell.justification ?? ""}
                        disabled={busy || !canAct}
                        onBlur={(e) => setJustification(row, cell, e.target.value)}
                      />
                    </td>
                    <td className="td">
                      {cell.status === "APPROVED" ? (
                        <div className="text-xs">
                          <span className="font-semibold text-success">🔒 Approved</span>
                          <div className="text-muted">{cell.approvedBy}</div>
                          <div className="text-muted">{cell.approvedAt?.replace("T", " ").slice(0, 16)}</div>
                        </div>
                      ) : (
                        <span className="text-xs font-semibold text-warn">
                          Pending{cell.userEdited ? " (edited)" : ""}
                        </span>
                      )}
                    </td>
                    <td className="td">
                      {cell.status !== "APPROVED" && (
                        <button className="btn-primary" disabled={busy || !canAct} onClick={() => approveOne(cell)}>
                          Approve
                        </button>
                      )}
                    </td>
                  </tr>
                ));
              })}
            </tbody>
          </table>
        </div>
      )}

      {data && mode === "matrix" && (
        <div className="card overflow-x-auto">
          <table className="w-full min-w-[900px]">
            <thead>
              <tr>
                <th className="th">CO</th>
                {data.pos.map((p) => (
                  <th key={p.code} className="th text-center" title={`${p.code} – ${p.title}`}>{p.code}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {data.rows.map((row) => (
                <tr key={row.outcomeId}>
                  <td className="td font-medium text-navy" title={row.description}>CO{row.coNumber}</td>
                  {row.cells.map((cell) => (
                    <td key={cell.po} className={`border-b border-line p-1 text-center ${STRENGTH_BG[cell.strength]}`}>
                      <select
                        className={`w-full cursor-pointer bg-transparent py-1 text-center text-sm font-medium focus:outline-none ${
                          cell.status === "SUGGESTED" ? "text-warn" : cell.status === "APPROVED" ? "text-success" : "text-muted"
                        }`}
                        disabled={busy || !canAct}
                        value={cell.strength}
                        title={cell.status === "APPROVED" ? `Approved by ${cell.approvedBy}` : cell.status === "SUGGESTED" ? "Pending approval" : "Not mapped"}
                        onChange={(e) => setStrength(row, cell, Number(e.target.value))}
                      >
                        <option value={0}>·</option>
                        <option value={1}>1</option>
                        <option value={2}>2</option>
                        <option value={3}>3</option>
                      </select>
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
          <div className="flex gap-4 border-t border-line px-3 py-2 text-xs text-muted">
            <span><b className="text-success">Green</b> = approved</span>
            <span><b className="text-warn">Amber</b> = pending approval</span>
            <span>Switch to Table view to edit justifications and approve one by one.</span>
          </div>
        </div>
      )}
    </div>
  );
}

function Empty() {
  return <div className="card p-6 text-sm text-muted">Select a course in the top bar to map its COs to PO1–PO11.</div>;
}