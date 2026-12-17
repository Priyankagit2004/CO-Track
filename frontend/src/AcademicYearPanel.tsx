import { useCallback, useEffect, useState } from "react";
import { accountHttp, errorMessage } from "./api";
import { academicYearToCreate, formatAcademicYear } from "./academicYear";

type Year = {
  department: string;
  year: string;
  archived: boolean;
  semesters: number[];
  offerings: number;
};

type Props = {
  department: string;
  superAdmin?: boolean;
  createOnly?: boolean;
  initialSourceYear?: string;
  onCreated?: (year: string) => void;
  onChanged?: () => void | Promise<void>;
};

const SEMESTERS = [1, 2, 3, 4, 5, 6, 7, 8];

export function AcademicYearPanel({
  department,
  superAdmin = false,
  createOnly = false,
  initialSourceYear = "",
  onCreated,
  onChanged,
}: Props) {
  const [years, setYears] = useState<Year[]>([]);
  const [filterDepartment, setFilterDepartment] = useState(department);
  const [year, setYear] = useState("");
  const [sourceYear, setSourceYear] = useState("");
  const [semesters, setSemesters] = useState(SEMESTERS);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [error, setError] = useState("");
  const normalizedDepartment = filterDepartment.trim().toUpperCase();

  const load = useCallback(async (signal?: AbortSignal) => {
    setLoading(true);
    try {
      const result = await accountHttp.get<Year[]>("/academic-years", { signal });
      if (!signal?.aborted) setYears(result.data);
    } catch (cause) {
      if (!signal?.aborted) setError(await errorMessage(cause));
    } finally {
      if (!signal?.aborted) setLoading(false);
    }
  }, []);

  useEffect(() => {
    const request = new AbortController();
    void load(request.signal);
    return () => request.abort();
  }, [load]);

  useEffect(() => {
    setFilterDepartment(department);
    setSourceYear(initialSourceYear);
  }, [department, initialSourceYear]);

  const matching = years.filter(item => item.department === normalizedDepartment);

  const update = async (action: () => Promise<string>) => {
    setBusy(true);
    setError("");
    setNotice("");
    try {
      setNotice(await action());
      await load();
      await onChanged?.();
    } catch (cause) {
      setError(await errorMessage(cause));
    } finally {
      setBusy(false);
    }
  };

  return (
    <section className="card space-y-4 p-4" aria-labelledby="academic-years-title">
      <div>
        <h2 id="academic-years-title" className="font-bold text-navy">
          {createOnly ? "Add academic year" : "Academic years"}
        </h2>
        <p className="text-sm text-muted">Reuse your curriculum without copying marks, mappings, or faculty assignments.</p>
      </div>
      {error && <p className="text-sm text-warn" role="alert">{error}</p>}
      {notice && <p className="text-sm text-success" role="status">{notice}</p>}
      <form
        className="space-y-3"
        onSubmit={event => {
          event.preventDefault();
          if (!semesters.length) {
            setError("Select at least one semester.");
            return;
          }
          const normalized = academicYearToCreate(year);
          if (!normalized) {
            setError("Enter two consecutive years, such as 2027–2028.");
            return;
          }
          void update(async () => {
            const { data } = await accountHttp.post<Year>("/academic-years", {
              department: normalizedDepartment,
              year: normalized,
              sourceYear: sourceYear || null,
              semesters,
            });
            setYear("");
            setSourceYear("");
            onCreated?.(data.year);
            return `${formatAcademicYear(data.year)} created with ${data.offerings} subject offering${data.offerings === 1 ? "" : "s"}.`;
          });
        }}
      >
        <div className="flex flex-wrap gap-3">
          {superAdmin && (
            <label className="flex flex-col gap-1 text-sm">
              Department
              <input
                className="input"
                required
                maxLength={80}
                value={filterDepartment}
                onChange={e => {
                  setFilterDepartment(e.target.value);
                  setSourceYear("");
                }}
              />
            </label>
          )}
          <label className="flex flex-col gap-1 text-sm">
            New academic year
            <input
              className="input"
              required
              maxLength={32}
              placeholder="2027-2028"
              value={year}
              onChange={e => setYear(e.target.value)}
            />
          </label>
          <label className="flex flex-col gap-1 text-sm">
            Reuse curriculum from
            <select
              aria-label="Reuse curriculum from"
              className="input"
              value={sourceYear}
              onChange={e => setSourceYear(e.target.value)}
            >
              <option value="">No source year</option>
              {matching.map(y => (
                <option key={y.year} value={y.year}>
                  {formatAcademicYear(y.year)} ({y.offerings} subjects)
                </option>
              ))}
            </select>
          </label>
        </div>
        <fieldset>
          <legend className="text-sm font-semibold">Enabled semesters</legend>
          <div className="flex flex-wrap gap-3">
            {SEMESTERS.map(s => (
              <label key={s} className="flex items-center gap-1 text-sm">
                <input
                  type="checkbox"
                  checked={semesters.includes(s)}
                  onChange={e =>
                    setSemesters(previous =>
                      e.target.checked ? [...previous, s] : previous.filter(n => n !== s)
                    )
                  }
                />
                {s}
              </label>
            ))}
          </div>
        </fieldset>
        <button type="submit" className="btn-primary" disabled={busy || !normalizedDepartment}>
          Create academic year
        </button>
      </form>
      {!createOnly &&
        (loading ? (
          <p className="text-sm text-muted" role="status">
            Loading academic years…
          </p>
        ) : matching.length === 0 ? (
          <p className="text-sm text-muted">No academic years for this department yet.</p>
        ) : (
          <ul className="divide-y divide-line">
            {matching.map(y => (
              <li key={y.year} className="flex flex-wrap items-center justify-between gap-2 py-2 text-sm">
                <div>
                  <strong>{formatAcademicYear(y.year)}</strong> · {y.offerings} subjects ·{" "}
                  {y.archived ? "Archived" : "Editable"}
                  <br />
                  <span className="text-muted">Semesters: {y.semesters.join(", ")}</span>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <button
                    type="button"
                    className="btn-outline"
                    disabled={busy}
                    onClick={() => {
                      if (
                        !window.confirm(
                          y.archived
                            ? `Reopen ${formatAcademicYear(y.year)} for academic editing?`
                            : `Archive ${formatAcademicYear(y.year)}? Existing records will remain readable but cannot be edited.`
                        )
                      ) {
                        return;
                      }
                      void update(async () => {
                        await accountHttp.put(`/academic-years/${encodeURIComponent(y.year)}/archive`, {
                          department: y.department,
                          archived: !y.archived,
                        });
                        return `${formatAcademicYear(y.year)} ${y.archived ? "reopened" : "archived"}.`;
                      });
                    }}
                  >
                    {y.archived ? "Reopen year" : "Archive year"}
                  </button>
                  {y.year.toUpperCase() !== "LEGACY" && (
                    <button
                      type="button"
                      className="btn-outline border-warn text-warn"
                      disabled={busy}
                      onClick={() => {
                        if (
                          !window.confirm(
                            `Delete ${formatAcademicYear(y.year)} (${y.department}) and its ${y.offerings} subject offering(s), marks, and mappings? This cannot be undone.`
                          )
                        ) {
                          return;
                        }
                        void update(async () => {
                          await accountHttp.delete(`/academic-years/${encodeURIComponent(y.year)}`, {
                            params: { department: y.department },
                          });
                          if (sourceYear === y.year) setSourceYear("");
                          return `${formatAcademicYear(y.year)} deleted.`;
                        });
                      }}
                    >
                      Delete year
                    </button>
                  )}
                </div>
              </li>
            ))}
          </ul>
        ))}
    </section>
  );
}