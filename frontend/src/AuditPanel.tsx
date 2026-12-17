import { useEffect, useState } from "react";
import { accountHttp, errorMessage } from "./api";

interface AuditEntry {
  id: number;
  actor: string;
  department: string;
  action: string;
  recordRef: string;
  beforeValue?: string | null;
  afterValue?: string | null;
  reason?: string | null;
  occurredAt: string;
}
interface AuditPage {
  entries: AuditEntry[];
  nextBeforeId?: number | null;
}

function eventTime(timestamp: string) {
  const date = new Date(timestamp);
  return Number.isNaN(date.valueOf()) ? timestamp : date.toLocaleString();
}

function actionLabel(action: string) {
  const words = action.toLowerCase().replace(/_/g, " ");
  return words.charAt(0).toUpperCase() + words.slice(1);
}

export default function AuditPanel({ departmentFilter = false }: { departmentFilter?: boolean }) {
  const [input, setInput] = useState("");
  const [department, setDepartment] = useState("");
  const [cursor, setCursor] = useState<number>();
  const [page, setPage] = useState<AuditPage>();
  const [pending, setPending] = useState(true);
  const [error, setError] = useState("");
  const [refresh, setRefresh] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setPending(true);
    setError("");
    setPage(undefined);
    accountHttp.get<AuditPage>("/audit", {
      params: { department: departmentFilter && department ? department : undefined, beforeId: cursor, limit: 25 },
      signal: controller.signal,
    }).then(({ data }) => {
      if (!controller.signal.aborted) setPage(data);
    }).catch(async (err: unknown) => {
      if (controller.signal.aborted) return;
      const message = await errorMessage(err);
      if (!controller.signal.aborted) setError(message);
    }).finally(() => {
      if (!controller.signal.aborted) setPending(false);
    });
    return () => controller.abort();
  }, [departmentFilter, department, cursor, refresh]);

  return (
    <section className="space-y-4 rounded-xl border border-slate-200 bg-white p-4" aria-label="Audit log">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <div>
          <h2 className="text-lg font-semibold">Audit log</h2>
          <p className="text-sm text-slate-600">Account, assignment and academic workflow changes.</p>
        </div>
        <button
          className="rounded border border-slate-300 px-3 py-2 text-sm"
          type="button"
          disabled={pending}
          onClick={() => { setCursor(undefined); setRefresh(n => n + 1); }}
        >
          Refresh latest
        </button>
      </div>
      {departmentFilter && (
        <form className="flex flex-wrap items-end gap-2" onSubmit={e => {
          e.preventDefault();
          setCursor(undefined);
          setDepartment(input.trim());
          setRefresh(n => n + 1);
        }}>
          <label className="text-sm">
            Department code
            <input
              className="block rounded border border-slate-300 px-2 py-1"
              value={input}
              onChange={e => setInput(e.target.value)}
              maxLength={80}
              placeholder="All departments"
            />
          </label>
          <button className="rounded border border-slate-300 px-3 py-1 text-sm" type="submit" disabled={pending}>
            Apply filter
          </button>
        </form>
      )}
      {pending && <p role="status" className="text-sm text-slate-600">Loading audit entries…</p>}
      {error && <p role="alert" className="text-sm text-red-700">{error}</p>}
      {!pending && !error && page?.entries.length === 0 && <p className="text-sm text-slate-600">No audit events found.</p>}
      {!!page?.entries.length && (
        <ul className="divide-y divide-slate-200">
          {page.entries.map(entry => (
            <li key={entry.id} className="py-3">
              <div className="flex flex-wrap items-baseline justify-between gap-x-3">
                <p className="font-semibold">{actionLabel(entry.action)} <span className="text-sm font-normal text-slate-600">· {entry.department}</span></p>
                <time className="text-sm text-slate-500" dateTime={entry.occurredAt}>{eventTime(entry.occurredAt)}</time>
              </div>
              <p className="break-words text-sm text-slate-600"><span className="font-medium">{entry.recordRef}</span> · by {entry.actor}</p>
              {(entry.beforeValue || entry.afterValue || entry.reason) && (
                <details className="mt-1 text-sm">
                  <summary className="cursor-pointer text-slate-700">Change details</summary>
                  <dl className="mt-1 space-y-1 break-words text-slate-700">
                    {entry.beforeValue && <div><dt className="font-medium">Before</dt><dd className="whitespace-pre-wrap">{entry.beforeValue}</dd></div>}
                    {entry.afterValue && <div><dt className="font-medium">After</dt><dd className="whitespace-pre-wrap">{entry.afterValue}</dd></div>}
                    {entry.reason && <div><dt className="font-medium">Reason</dt><dd className="whitespace-pre-wrap">{entry.reason}</dd></div>}
                  </dl>
                </details>
              )}
            </li>
          ))}
        </ul>
      )}
      {page?.nextBeforeId != null && (
        <button
          className="rounded border border-slate-300 px-3 py-2 text-sm"
          type="button"
          onClick={() => setCursor(page.nextBeforeId ?? undefined)}
        >
          Older events
        </button>
      )}
    </section>
  );
}
