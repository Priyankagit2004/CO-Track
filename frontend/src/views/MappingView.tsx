import { useCallback, useEffect, useRef, useState } from "react";
import { api, errorMessage } from "../api";
import type { MappingCell, MappingMatrix, MappingRow, Po } from "../types";
import type { ViewProps } from "../App";

const API_BASE = import.meta.env.VITE_API_URL ?? "http://localhost:8080/api";
const STRENGTH_LABEL = ["-", "1 · Low", "2 · Medium", "3 · High"];
const STRENGTH_BG = ["bg-white", "bg-[#E8EEF4]", "bg-[#C9D8E6]", "bg-[#9FB9D0]"];

const BLOOM_OPTIONS = [
  { level: 1, short: "L1", label: "Remember" },
  { level: 2, short: "L2", label: "Understand" },
  { level: 3, short: "L3", label: "Apply" },
  { level: 4, short: "L4", label: "Analyze" },
  { level: 5, short: "L5", label: "Evaluate" },
  { level: 6, short: "L6", label: "Create" },
];

interface PoDropdownProps {
  value: string;
  pos: Po[];
  disabled?: boolean;
  onChange: (code: string) => void;
}

function PoDropdown({ value, pos, disabled, onChange }: PoDropdownProps) {
  const [open, setOpen] = useState(false);
  const boxRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    if (!open) return;
    const handleOutside = (e: MouseEvent) => {
      if (boxRef.current && !boxRef.current.contains(e.target as Node)) {
        setOpen(false);
      }
    };
    document.addEventListener("mousedown", handleOutside);
    return () => document.removeEventListener("mousedown", handleOutside);
  }, [open]);

  return (
    <div ref={boxRef} className="relative inline-block">
      <button
        type="button"
        disabled={disabled}
        onClick={() => setOpen((o) => !o)}
        className="input flex w-20 items-center justify-between px-2 py-1.5 text-left text-sm font-medium text-navy disabled:opacity-60"
      >
        <span>{value}</span>
        <span className="text-[10px] text-muted">▾</span>
      </button>

      {open && !disabled && (
        <div className="absolute left-0 z-30 mt-1 max-h-60 w-72 overflow-y-auto rounded border border-line bg-white py-1 shadow-lg">
          {pos.map((p) => {
            const active = p.code === value;
            return (
              <button
                key={p.code}
                type="button"
                onClick={() => {
                  setOpen(false);
                  onChange(p.code);
                }}
                className={`block w-full px-3 py-1.5 text-left text-xs hover:bg-page ${
                  active ? "bg-page font-semibold text-navy" : "text-ink"
                }`}
              >
                <span className="font-semibold">{p.code}</span> - {p.title}
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}

interface JustificationDraft {
  text: string;
  version: number | null;
  mappingId: number | null;
  label: string;
}

export default function MappingView({ course, user, notify }: ViewProps) {
  const [data, setData] = useState<MappingMatrix | null>(null);
  const [mode, setMode] = useState<"table" | "matrix">("table");
  const [busy, setBusy] = useState(false);
  const [drafts, setDrafts] = useState<Record<string, JustificationDraft>>({});
  const mutating = useRef(false);
  const requestGeneration = useRef(0);
  const courseId = course?.id;

  const [addingPoForCo, setAddingPoForCo] = useState<number | null>(null);
  const [newPoCode, setNewPoCode] = useState<string>("PO1");
  const [newPoStrength, setNewPoStrength] = useState<number>(2);
  const [newPoJust, setNewPoJust] = useState<string>("");

  const fileInputRef = useRef<HTMLInputElement | null>(null);

  const canAct = user.canEdit;
  const canApprove = user.canApprove;

  const load = useCallback(async (quiet = false) => {
    if (courseId == null) return;
    const generation = ++requestGeneration.current;
    try {
      const matrix = await api.matrix(courseId);
      if (requestGeneration.current === generation) setData(matrix);
    } catch (e) {
      if (!quiet && requestGeneration.current === generation) notify(await errorMessage(e), "error");
    }
  }, [courseId, notify]);

  useEffect(() => {
    setData(null);
    setDrafts({});
    setAddingPoForCo(null);
    void load();
    const refresh = () => {
      if (!document.hidden && !mutating.current) void load(true);
    };
    window.addEventListener("focus", refresh);
    document.addEventListener("visibilitychange", refresh);
    const timer = window.setInterval(refresh, 15000);
    return () => {
      window.removeEventListener("focus", refresh);
      document.removeEventListener("visibilitychange", refresh);
      window.clearInterval(timer);
      requestGeneration.current++;
    };
  }, [load]);

  const run = async (fn: () => Promise<void>) => {
    if (mutating.current) return;
    mutating.current = true;
    requestGeneration.current++;
    setBusy(true);
    try {
      await fn();
    } catch (e) {
      notify(await errorMessage(e), "error");
    } finally {
      await load(true);
      mutating.current = false;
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

  const handleFileUpload = (file?: File) => {
    if (!file || !course) return;
    run(async () => {
      const res = await api.uploadMappingFile(course.id, file);
      const summary =
        `Imported ${res.importedCount} new, updated ${res.updatedCount} mapping(s)` +
        (res.bloomUpdatedCount > 0 ? `, updated Bloom's levels on ${res.bloomUpdatedCount} CO(s)` : "") +
        ".";
      if (res.errors && res.errors.length > 0) {
        notify(`${summary} Warnings: ${res.errors.slice(0, 3).join(" | ")}`, "error");
      } else {
        notify(`${summary} Review suggestions below or click Run AI suggestions.`, "success");
      }
      if (fileInputRef.current) fileInputRef.current.value = "";
    });
  };

  const approveAll = () =>
    run(async () => {
      const pending = data?.rows.flatMap(row => row.cells)
        .filter(cell => cell.mappingId != null && cell.strength > 0 && cell.status !== "APPROVED") ?? [];
      const r = await api.approveAll(course!.id, pending.map(({ mappingId, version }) => ({ mappingId, version })));
      notify(`${r.approved} mapping(s) approved.`, "success");
    });

  const acceptOne = (cell: MappingCell) =>
    run(async () => {
      await api.acceptSuggestion({ mappingId: cell.mappingId, version: cell.version });
      notify(`${cell.po} suggestion accepted & approved.`, "success");
    });

  const declineOne = (cell: MappingCell) =>
    run(async () => {
      await api.declineSuggestion({ mappingId: cell.mappingId, version: cell.version });
      notify(`${cell.po} suggestion declined and removed.`, "success");
    });

  const confirmEdit = (cell: MappingCell) =>
    cell.status !== "APPROVED" ||
    window.confirm(`${cell.po} is already approved. Editing it will make it pending again until it is re-approved. Continue?`);

  const setStrength = (row: MappingRow, cell: MappingCell, strength: number) => {
    if (strength === cell.strength || !confirmEdit(cell)) return;
    run(async () => {
      await api.updateMapping(row.outcomeId, cell.po, strength, undefined, cell);
    });
  };

  const draftKey = (row: MappingRow, cell: MappingCell) => `${row.outcomeId}:${cell.po}`;

  const discardDraft = (key: string) => setDrafts(prev => {
    const next = { ...prev };
    delete next[key];
    return next;
  });

  const changeDraft = (row: MappingRow, cell: MappingCell, text: string) => {
    const key = draftKey(row, cell);
    setDrafts(prev => ({ ...prev, [key]: {
      ...prev[key], text,
      mappingId: prev[key] ? prev[key].mappingId : cell.mappingId,
      version: prev[key] ? prev[key].version : cell.version,
      label: `CO${row.coNumber} → ${cell.po}`,
    } }));
  };

  const saveJustification = (row: MappingRow, cell: MappingCell, key: string, draft: JustificationDraft) => {
    if ((cell.justification ?? "").trim() === draft.text.trim()) return discardDraft(key);
    if (!confirmEdit(cell)) return;
    void run(async () => {
      await api.updateMapping(row.outcomeId, cell.po, undefined, draft.text, draft);
      discardDraft(key);
    });
  };

  const changePoForMapping = (row: MappingRow, oldCell: MappingCell, targetPo: string) => {
    if (targetPo === oldCell.po) return;
    if (!confirmEdit(oldCell)) return;
    const existingTarget = row.cells.find((c) => c.po === targetPo && c.mappingId != null && c.strength > 0);
    if (existingTarget) {
      notify(`CO${row.coNumber} is already mapped to ${targetPo}.`, "error");
      return;
    }
    run(async () => {
      await api.moveMapping(oldCell, targetPo);
      notify(`Changed CO${row.coNumber} mapping from ${oldCell.po} to ${targetPo}.`, "success");
    });
  };

  const removeMapping = (row: MappingRow, cell: MappingCell) => {
    if (!confirmEdit(cell)) return;
    run(async () => {
      await api.declineSuggestion({ mappingId: cell.mappingId, version: cell.version });
      notify(`Removed ${cell.po} from CO${row.coNumber}.`, "success");
    });
  };

  const openAddPo = (row: MappingRow) => {
    const mappedCodes = new Set(row.cells.filter((c) => c.mappingId != null && c.strength > 0).map((c) => c.po));
    const firstUnmapped = data?.pos.find((p) => !mappedCodes.has(p.code))?.code ?? "PO1";
    setAddingPoForCo(row.outcomeId);
    setNewPoCode(firstUnmapped);
    setNewPoStrength(2);
    setNewPoJust("");
  };

  const handleAddPo = (row: MappingRow) => {
    run(async () => {
      await api.updateMapping(row.outcomeId, newPoCode, newPoStrength, newPoJust.trim() || undefined);
      setAddingPoForCo(null);
      setNewPoJust("");
      notify(`Added ${newPoCode} to CO${row.coNumber}.`, "success");
    });
  };

  const addBloomLevel = (row: MappingRow, level: number) => {
    if (!level) return;
    const current = row.bloomLevels?.length ? row.bloomLevels : [];
    if (current.includes(level)) return;
    const next = [...current, level].sort((a, b) => a - b);
    run(async () => {
      await api.updateOutcome(row.outcomeId, { bloomLevels: next });
      notify(`Added L${level} to CO${row.coNumber}.`, "success");
    });
  };

  const removeBloomLevel = (row: MappingRow, level: number) => {
    const current = row.bloomLevels?.length ? row.bloomLevels : [2];
    const next = current.filter((l) => l !== level);
    if (next.length === 0) {
      notify("At least one Bloom's level must remain selected.", "error");
      return;
    }
    run(async () => {
      await api.updateOutcome(row.outcomeId, { bloomLevels: next });
      notify(`Removed L${level} from CO${row.coNumber}.`, "success");
    });
  };

  if (!course) return <Empty />;

  const placeholder = data?.rows.some((r) => r.placeholder);
  const visibleDrafts = new Set(data?.rows.flatMap(row => row.cells
    .filter(cell => cell.mappingId != null && cell.strength > 0)
    .map(cell => draftKey(row, cell))) ?? []);
  const orphanedDrafts = Object.entries(drafts).filter(([key]) => !visibleDrafts.has(key));

  return (
    <div className="space-y-4">
      <div className="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 className="text-xl font-semibold text-navy">AI CO-PO Mapping &amp; Approval</h1>
          <p className="text-sm text-muted">
            {course.code} - {course.name}. Upload a Word/Excel mapping or run AI suggestions, then accept, decline, or edit.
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

          <a
            href={`${API_BASE}/courses/${course.id}/mapping/template.xlsx`}
            className="btn-outline"
            title="Download Excel template (Strength is optional)"
          >
            Excel template
          </a>
          <a
            href={`${API_BASE}/courses/${course.id}/mapping/template.docx`}
            className="btn-outline"
            title="Download Word template (Strength is optional)"
          >
            Word template
          </a>

          <input
            ref={fileInputRef}
            type="file"
            accept=".xlsx,.docx"
            className="hidden"
            onChange={(e) => handleFileUpload(e.target.files?.[0])}
          />
          <button
            type="button"
            className="btn-outline"
            disabled={busy || !canAct}
            onClick={() => fileInputRef.current?.click()}
            title="Upload CO-PO mapping table in .docx or .xlsx format"
          >
            Upload .docx / .xlsx
          </button>

          <button className="btn-outline" disabled={busy || !canAct} onClick={suggest}>
            Run AI suggestions
          </button>

          <button
            className="btn-success"
            disabled={busy || !canApprove || !data || data.pendingCount === 0}
            onClick={approveAll}
          >
            Accept all{data && data.pendingCount > 0 ? ` (${data.pendingCount})` : ""}
          </button>
        </div>
      </div>

      {!canAct && (
        <div className="rounded border border-warn bg-white p-3 text-sm text-warn">
          Your current workspace cannot edit or upload mappings for this subject. Approval is available only with permission for this subject.
        </div>
      )}
      {placeholder && (
        <div className="rounded border border-warn bg-white p-3 text-sm text-warn">
          This course has placeholder CO text. Suggestions are only meaningful once the official CO wording is entered (Courses view).
        </div>
      )}

      {data && (
        <div className="flex flex-wrap gap-4 text-sm text-muted">
          <span>Approved: <b className="text-success">{data.approvedCount}</b></span>
          <span>Pending Review: <b className="text-warn">{data.pendingCount}</b></span>
          <span>Strength: 1 Low · 2 Medium · 3 High (optional on upload)</span>
        </div>
      )}

      {orphanedDrafts.map(([key, draft]) => (
        <div className="rounded border border-warn bg-white p-3 text-sm" key={key}>
          <div>The server no longer has {draft.label}. Your draft is still here to copy.</div>
          <textarea className="input mt-2 w-full" readOnly aria-label={`Unapplied draft for ${draft.label}`} value={draft.text} />
          <button className="btn-outline mt-2" type="button" onClick={() => discardDraft(key)}>Discard draft</button>
        </div>
      ))}

      {data && mode === "table" && (
        <div className="card overflow-x-auto">
          <table className="w-full min-w-[1140px]">
            <thead>
              <tr>
                <th className="th w-64">CO &amp; Statement</th>
                <th className="th w-44">Bloom&apos;s Levels</th>
                <th className="th w-24">PO</th>
                <th className="th w-36">Strength</th>
                <th className="th">Justification</th>
                <th className="th w-40">Status</th>
                <th className="th w-44 text-right">Actions</th>
              </tr>
            </thead>
            <tbody>
              {data.rows.map((row) => {
                const cells = row.cells.filter((c) => c.mappingId != null && c.strength > 0);
                const bloomLevels = row.bloomLevels?.length ? row.bloomLevels : [2];
                const availableBlooms = BLOOM_OPTIONS.filter((opt) => !bloomLevels.includes(opt.level));

                const renderCoCell = (showFullText: boolean) => (
                  <div>
                    <span className="font-semibold text-navy">CO{row.coNumber}</span>
                    {showFullText ? (
                      <p className="mt-1 text-xs leading-relaxed text-ink">{row.description}</p>
                    ) : (
                      <span className="ml-2 text-xs text-muted">(continued)</span>
                    )}
                  </div>
                );

                const renderBloomDropdownAndTags = () => (
                  <div className="space-y-1.5">
                    <select
                      aria-label={`Add Bloom's level to CO${row.coNumber}`}
                      className="input w-full"
                      disabled={busy || !canAct || availableBlooms.length === 0}
                      value=""
                      onChange={(e) => {
                        const val = Number(e.target.value);
                        if (val) addBloomLevel(row, val);
                      }}
                    >
                      <option value="">
                        {availableBlooms.length === 0 ? "All selected" : "+ Select Bloom's"}
                      </option>
                      {availableBlooms.map((opt) => (
                        <option key={opt.level} value={opt.level}>
                          {opt.short} - {opt.label}
                        </option>
                      ))}
                    </select>
                    <div className="flex flex-wrap gap-1">
                      {bloomLevels.map((lvl) => (
                        <span
                          key={lvl}
                          className="inline-flex items-center gap-1 rounded border border-line bg-page px-1.5 py-0.5 text-xs font-medium text-navy"
                        >
                          L{lvl}
                          {bloomLevels.length > 1 && canAct && (
                            <button
                              type="button"
                              disabled={busy}
                              onClick={() => removeBloomLevel(row, lvl)}
                              className="text-muted hover:text-red-600"
                              title={`Remove L${lvl}`}
                            >
                              ×
                            </button>
                          )}
                        </span>
                      ))}
                    </div>
                  </div>
                );

                return (
                  <>
                    {cells.length === 0 ? (
                      <tr key={`empty-${row.outcomeId}`}>
                        <td className="td align-top">{renderCoCell(true)}</td>
                        <td className="td align-top">{renderBloomDropdownAndTags()}</td>
                        <td className="td align-top">
                          <div className="space-y-1.5">
                            <span className="block text-xs text-muted">None</span>
                            <button
                              type="button"
                              className="btn-outline text-xs"
                              disabled={busy || !canAct}
                              onClick={() => openAddPo(row)}
                            >
                              + Add PO
                            </button>
                          </div>
                        </td>
                        <td colSpan={3} className="td align-top text-xs text-muted">
                          Click <b>+ Add PO</b> or <b>Run AI suggestions</b>.
                        </td>
                        <td className="td align-top" />
                      </tr>
                    ) : (
                      cells.map((cell, i) => (
                        <tr key={cell.mappingId!}>
                          <td className="td align-top">{renderCoCell(i === 0)}</td>
                          <td className="td align-top">
                            {i === 0 ? (
                              renderBloomDropdownAndTags()
                            ) : (
                              <span className="text-xs text-muted">
                                {bloomLevels.map((l) => `L${l}`).join(", ")}
                              </span>
                            )}
                          </td>
                          <td className="td align-top">
                            <div className="space-y-1.5">
                              <PoDropdown
                                value={cell.po}
                                pos={data.pos}
                                disabled={busy || !canAct}
                                onChange={(targetPo) => changePoForMapping(row, cell, targetPo)}
                              />
                              {i === 0 && (
                                <button
                                  type="button"
                                  className="btn-outline text-xs"
                                  disabled={busy || !canAct}
                                  onClick={() => openAddPo(row)}
                                >
                                  + Add PO
                                </button>
                              )}
                            </div>
                          </td>
                          <td className="td align-top">
                            <select
                              className="input w-full"
                              disabled={busy || !canAct}
                              value={cell.strength}
                              onChange={(e) => setStrength(row, cell, Number(e.target.value))}
                            >
                              <option value={1}>{STRENGTH_LABEL[1]}</option>
                              <option value={2}>{STRENGTH_LABEL[2]}</option>
                              <option value={3}>{STRENGTH_LABEL[3]}</option>
                            </select>
                          </td>
                          <td className="td align-top">
                            {(() => {
                              const key = draftKey(row, cell);
                              const draft = drafts[key];
                              const changed = draft && (draft.version !== cell.version || draft.mappingId !== cell.mappingId);
                              return <>
                                <textarea className="input w-full" rows={2} maxLength={1500}
                                  aria-label={`Justification for CO${row.coNumber} ${cell.po}`}
                                  value={draft?.text ?? cell.justification ?? ""}
                                  disabled={busy || !canAct}
                                  onChange={e => changeDraft(row, cell, e.target.value)} />
                                {draft && <div className="mt-2 space-y-1">
                                  {changed ? <>
                                    <p className="text-xs text-warn">Another update changed this mapping. Current saved text: {cell.justification || "(empty)"}</p>
                                    <button type="button" className="btn-outline text-xs" disabled={busy || !canAct}
                                      onClick={() => setDrafts(prev => ({ ...prev, [key]: { ...draft, mappingId: cell.mappingId, version: cell.version } }))}>
                                      Keep draft and use latest version
                                    </button>
                                  </> : <button type="button" className="btn-primary text-xs" disabled={busy || !canAct}
                                      onClick={() => saveJustification(row, cell, key, draft)}>Save justification</button>}
                                  <button type="button" className="btn-outline ml-1 text-xs" disabled={busy}
                                    onClick={() => discardDraft(key)}>Discard draft</button>
                                </div>}
                              </>;
                            })()}
                          </td>
                          <td className="td align-top">
                            {cell.status === "APPROVED" ? (
                              <div className="text-xs">
                                <span className="font-semibold text-success">🔒 Approved</span>
                                <div className="text-muted">{cell.approvedBy}</div>
                                <div className="text-muted">{cell.approvedAt?.replace("T", " ").slice(0, 16)}</div>
                              </div>
                            ) : (
                              <span className="text-xs font-semibold text-warn">
                                Suggested{cell.userEdited ? " (edited)" : ""}
                                {cell.confidence != null ? ` · ${cell.confidence}%` : ""}
                              </span>
                            )}
                          </td>
                          <td className="td align-top text-right">
                            <div className="inline-flex flex-wrap justify-end gap-1.5">
                              {cell.status !== "APPROVED" && (
                                <>
                                  <button
                                    type="button"
                                    className="btn-primary text-xs"
                                    disabled={busy || !canApprove}
                                    onClick={() => acceptOne(cell)}
                                  >
                                    Accept
                                  </button>
                                  <button
                                    type="button"
                                    className="btn-outline text-xs text-red-600 hover:bg-red-50"
                                    disabled={busy || !canAct}
                                    onClick={() => declineOne(cell)}
                                  >
                                    Decline
                                  </button>
                                </>
                              )}
                              <button
                                type="button"
                                className="btn-outline text-xs text-red-600 hover:bg-red-50"
                                disabled={busy || !canAct}
                                onClick={() => removeMapping(row, cell)}
                                title="Remove this PO from CO"
                              >
                                Remove
                              </button>
                            </div>
                          </td>
                        </tr>
                      ))
                    )}

                    {addingPoForCo === row.outcomeId && (
                      <tr key={`add-po-${row.outcomeId}`} className="bg-page">
                        <td className="td text-xs font-semibold text-navy">CO{row.coNumber}</td>
                        <td className="td text-xs text-muted">Add new PO mapping</td>
                        <td className="td">
                          <PoDropdown
                            value={newPoCode}
                            pos={data.pos}
                            disabled={busy || !canAct}
                            onChange={setNewPoCode}
                          />
                        </td>
                        <td className="td">
                          <select
                            className="input w-full"
                            value={newPoStrength}
                            onChange={(e) => setNewPoStrength(Number(e.target.value))}
                          >
                            <option value={1}>{STRENGTH_LABEL[1]}</option>
                            <option value={2}>{STRENGTH_LABEL[2]}</option>
                            <option value={3}>{STRENGTH_LABEL[3]}</option>
                          </select>
                        </td>
                        <td className="td">
                          <input
                            className="input w-full"
                            placeholder="Justification (optional)..."
                            value={newPoJust}
                            onChange={(e) => setNewPoJust(e.target.value)}
                          />
                        </td>
                        <td className="td text-xs text-muted">Pending review</td>
                        <td className="td text-right">
                          <div className="inline-flex gap-1.5">
                            <button
                              type="button"
                              className="btn-primary text-xs"
                              disabled={busy || !canAct}
                              onClick={() => handleAddPo(row)}
                            >
                              Save PO
                            </button>
                            <button
                              type="button"
                              className="btn-outline text-xs"
                              onClick={() => setAddingPoForCo(null)}
                            >
                              Cancel
                            </button>
                          </div>
                        </td>
                      </tr>
                    )}
                  </>
                );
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
                <th className="th">Bloom&apos;s</th>
                {data.pos.map((p) => (
                  <th key={p.code} className="th text-center" title={`${p.code} - ${p.title}`}>{p.code}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {data.rows.map((row) => (
                <tr key={row.outcomeId}>
                  <td className="td font-medium text-navy" title={row.description}>
                    <div>CO{row.coNumber}</div>
                    <div className="max-w-[16rem] truncate text-xs font-normal text-muted">{row.description}</div>
                  </td>
                  <td className="td text-xs text-muted">
                    {(row.bloomLevels?.length ? row.bloomLevels : [2]).map((l) => `L${l}`).join(", ")}
                  </td>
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
            <span>Switch to Table view to accept/decline suggestions, add/change POs, or edit justifications.</span>
          </div>
        </div>
      )}
    </div>
  );
}

function Empty() {
  return <div className="card p-6 text-sm text-muted">Select a course in the top bar to map its COs to PO1-PO11.</div>;
}