import axios from "axios";
import type {
  AssessmentSummary, Attainment, Course, CourseDetail, CreateCourseRequest, CreateOutcomeRequest,
  MappingActionRequest, MappingCell, MappingMatrix, MappingUploadResult, Outcome, Settings,
  SuggestResult, UpdateOutcomeRequest, UploadResult, User,
} from "./types";

const http = axios.create({ withCredentials: true, headers: { "X-CO-Track-Request": "1" }, baseURL: import.meta.env.VITE_API_URL ?? "http://localhost:8080/api" });

export const setApiUser = (_u: User | null) => {};
export const accountHttp = http;
type CsrfToken = { token: string; headerName: string };
let csrf: Promise<CsrfToken> | null = null;
const resetCsrf = () => { csrf = null; };
http.interceptors.request.use(async (config) => {
  if (["post", "put", "patch", "delete"].includes(config.method ?? "")) {
    const token = await (csrf ??= http.get<CsrfToken>("/account/csrf").then(r => r.data).catch(e => {
      resetCsrf();
      return Promise.reject(e);
    }));
    config.headers.set(token.headerName, token.token);
  }
  return config;
});
http.interceptors.response.use(r => {
  if (["/account/login", "/account/logout", "/account/workspace"].includes(r.config.url ?? "")) resetCsrf();
  return r;
}, error => {
  if ([401,403].includes(error.response?.status)) resetCsrf();
  if (error.response?.status === 401 && !["/account/login", "/account/me", "/account/csrf"].includes(error.config?.url))
    window.dispatchEvent(new Event("cotrack-session-ended"));
  return Promise.reject(error);
});
/** Turns any axios/blob error into a readable message. */
export async function errorMessage(e: unknown): Promise<string> {
  if (axios.isAxiosError(e)) {
    if (!e.response) return "Cannot reach the CO-Track server. Is the backend running on port 8080?";
    const data = e.response.data;
    if (data instanceof Blob) {
      try {
        const j = JSON.parse(await data.text());
        if (j.message) return j.message;
      } catch { /* ignore */ }
    } else if (data && typeof data === "object" && "message" in data) {
      return String((data as { message: string }).message);
    }
    return `Request failed (${e.response.status}).`;
  }
  return e instanceof Error ? e.message : "Something went wrong.";
}

function saveBlob(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
}

async function download(path: string, fallbackName: string, params?: Record<string, string>) {
  const res = await http.get(path, { responseType: "blob", params });
  const cd = res.headers["content-disposition"] as string | undefined;
  let filename = fallbackName;
  if (cd) {
    const rfc5987 = /filename\*=UTF-8''([^;\s]+)/i.exec(cd);
    const plain = /filename="?([^";]+)"?/i.exec(cd);
    if (rfc5987) {
      filename = decodeURIComponent(rfc5987[1]);
    } else if (plain) {
      filename = plain[1]
        .replace(/^=\?UTF-8\?Q\?/i, "")
        .replace(/\?=$/, "")
        .replace(/=5F/gi, "_");
    }
  }
  saveBlob(res.data, filename);
}

export const api = {
  deleteYear: (year: string, department?: string) =>
    http.delete<{ status: string; year: string }>(`/years/${encodeURIComponent(year)}`, {
      params: department ? { department } : undefined,
    }).then((r) => r.data),
  courses: () => http.get<Course[]>("/courses").then((r) => r.data),
  course: (id: number) => http.get<CourseDetail>(`/courses/${id}`).then((r) => r.data),
  createCourse: (req: CreateCourseRequest, academicYear?: string, department?: string) =>
    http.post<CourseDetail>("/courses", req, { params: { academicYear, department } }).then((r) => r.data),
  deleteCourse: (id: number) =>
    http.delete<{ status: string }>(`/courses/${id}`).then((r) => r.data),
  addOutcome: (courseId: number, req: CreateOutcomeRequest) =>
    http.post<Outcome>(`/courses/${courseId}/outcomes`, req).then((r) => r.data),
  updateOutcome: (outcomeId: number, req: UpdateOutcomeRequest) =>
    http.put<Outcome>(`/outcomes/${outcomeId}`, req).then((r) => r.data),
  editPlaceholder: (outcomeId: number, description: string) =>
    http.put<Outcome>(`/outcomes/${outcomeId}`, { description }).then((r) => r.data),
  deleteOutcome: (courseId: number, outcomeId: number) =>
    http.delete<{ status: string }>(`/courses/${courseId}/outcomes/${outcomeId}`).then((r) => r.data),

  matrix: (id: number) => http.get<MappingMatrix>(`/courses/${id}/mappings`).then((r) => r.data),
  suggest: (id: number) => http.post<SuggestResult>(`/courses/${id}/mappings/suggest`).then((r) => r.data),
  uploadMappingFile: (id: number, file: File) => {
    const fd = new FormData();
    fd.append("file", file);
    return http.post<MappingUploadResult>(`/courses/${id}/mappings/upload`, fd).then((r) => r.data);
  },
  updateMapping: (outcomeId: number, po: string, strength?: number, justification?: string,
    revision?: Pick<MappingCell, "mappingId" | "version">) =>
    http.put<MappingCell>("/mappings", { outcomeId, po, strength, justification,
      mappingId: revision?.mappingId, version: revision?.version }).then((r) => r.data),
  moveMapping: (cell: MappingCell, targetPo: string) =>
    http.post<MappingCell>("/mappings/move", { mappingId: cell.mappingId, version: cell.version, targetPo }).then((r) => r.data),
  acceptSuggestion: (req: MappingActionRequest) =>
    http.post<MappingCell>("/mappings/accept", req).then((r) => r.data),
  declineSuggestion: (req: MappingActionRequest) =>
    http.post<MappingCell>("/mappings/decline", req).then((r) => r.data),
  approve: (mappingId: number, version: number) => http.post<MappingCell>(`/mappings/${mappingId}/approve`, null,
    { params: { version } }).then((r) => r.data),
  approveAll: (id: number, mappings: Pick<MappingCell, "mappingId" | "version">[]) =>
    http.post<{ approved: number }>(`/courses/${id}/mappings/approve-all`, { mappings }).then((r) => r.data),

  marksSummary: (id: number, division: string) => http.get<AssessmentSummary[]>(`/courses/${id}/marks`, { params: { division } }).then((r) => r.data),
  upload: (id: number, assessment: string, file: File, division: string) => {
    const fd = new FormData();
    fd.append("file", file);
    return http.post<UploadResult>(`/courses/${id}/marks`, fd, { params: { assessment, division } }).then((r) => r.data);
  },
  deleteMarks: (id: number, assessment: string, division: string) => http.delete(`/courses/${id}/marks/${assessment}`, { params: { division } }),
  downloadTemplate: (id: number, assessment: string) =>
    download(`/courses/${id}/marks/template`, "marks_template.xlsx", { assessment }),

  settings: (id: number) => http.get<Settings>(`/courses/${id}/settings`).then((r) => r.data),
  saveSettings: (id: number, s: Settings) => http.put<Settings>(`/courses/${id}/settings`, s).then((r) => r.data),
  attainment: (id: number, division?: string) => http.get<Attainment>(`/courses/${id}/attainment`, { params: { division } }).then((r) => r.data),
  downloadPdf: (id: number, division?: string) => download(`/courses/${id}/report.pdf`, "attainment_report.pdf", division ? { division } : undefined),
  downloadXlsx: (id: number, division?: string) => download(`/courses/${id}/report.xlsx`, "attainment_report.xlsx", division ? { division } : undefined),
};