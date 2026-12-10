import axios from "axios";
import type {
  AssessmentSummary, Attainment, Course, CourseDetail, CreateCourseRequest, CreateOutcomeRequest,
  MappingActionRequest, MappingCell, MappingMatrix, MappingUploadResult, Outcome, Settings,
  SuggestResult, UpdateOutcomeRequest, UploadResult, User,
} from "./types";

const http = axios.create({ baseURL: import.meta.env.VITE_API_URL ?? "http://localhost:8080/api" });

let currentUser: User | null = null;
export const setApiUser = (u: User | null) => {
  currentUser = u;
};

http.interceptors.request.use((cfg) => {
  if (currentUser && currentUser.name.trim()) {
    cfg.headers.set("X-User", currentUser.name.trim());
    cfg.headers.set("X-User-Role", currentUser.role);
  }
  return cfg;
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
  courses: () => http.get<Course[]>("/courses").then((r) => r.data),
  course: (id: number) => http.get<CourseDetail>(`/courses/${id}`).then((r) => r.data),
  createCourse: (req: CreateCourseRequest) =>
    http.post<CourseDetail>("/courses", req).then((r) => r.data),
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
  updateMapping: (outcomeId: number, po: string, strength?: number, justification?: string) =>
    http.put<MappingCell>("/mappings", { outcomeId, po, strength, justification }).then((r) => r.data),
  acceptSuggestion: (req: MappingActionRequest) =>
    http.post<MappingCell>("/mappings/accept", req).then((r) => r.data),
  declineSuggestion: (req: MappingActionRequest) =>
    http.post<MappingCell>("/mappings/decline", req).then((r) => r.data),
  approve: (mappingId: number) => http.post<MappingCell>(`/mappings/${mappingId}/approve`).then((r) => r.data),
  approveAll: (id: number) => http.post<{ approved: number }>(`/courses/${id}/mappings/approve-all`).then((r) => r.data),

  marksSummary: (id: number) => http.get<AssessmentSummary[]>(`/courses/${id}/marks`).then((r) => r.data),
  upload: (id: number, assessment: string, file: File) => {
    const fd = new FormData();
    fd.append("file", file);
    return http.post<UploadResult>(`/courses/${id}/marks`, fd, { params: { assessment } }).then((r) => r.data);
  },
  deleteMarks: (id: number, assessment: string) => http.delete(`/courses/${id}/marks/${assessment}`),
  downloadTemplate: (id: number, assessment: string) =>
    download(`/courses/${id}/marks/template`, "marks_template.xlsx", { assessment }),

  settings: (id: number) => http.get<Settings>(`/courses/${id}/settings`).then((r) => r.data),
  saveSettings: (id: number, s: Settings) => http.put<Settings>(`/courses/${id}/settings`, s).then((r) => r.data),
  attainment: (id: number) => http.get<Attainment>(`/courses/${id}/attainment`).then((r) => r.data),
  downloadPdf: (id: number) => download(`/courses/${id}/report.pdf`, "attainment_report.pdf"),
  downloadXlsx: (id: number) => download(`/courses/${id}/report.xlsx`, "attainment_report.xlsx"),
};