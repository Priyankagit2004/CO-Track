export interface Course {
  id: number;
  code: string;
  name: string;
  courseType: string;
  year: string;
  semester: number;
  credits: number;
  iseMarks: number;
  eseMarks: number;
  prOrMarks: number;
  totalMarks: number;
}

export interface Outcome {
  id: number;
  coNumber: number;
  description: string;
  bloomLevels: number[];
  placeholder: boolean;
}

export interface CourseDetail {
  course: Course;
  outcomes: Outcome[];
}

export interface CreateCourseRequest {
  code: string;
  name: string;
  courseType: string;
  year: string;
  semester: number;
  credits: number;
  iseMarks: number;
  eseMarks: number;
  prOrMarks: number;
  outcomes: string[];
}

export interface CreateOutcomeRequest {
  coNumber?: number;
  description: string;
  bloomLevels?: number[];
}

export interface UpdateOutcomeRequest {
  description?: string;
  bloomLevels?: number[];
}

export interface Po {
  code: string;
  number: number;
  title: string;
  description: string;
}

export interface MappingCell {
  mappingId: number | null;
  po: string;
  strength: number;
  confidence: number | null;
  justification: string | null;
  status: "SUGGESTED" | "APPROVED" | null;
  approvedBy: string | null;
  approvedAt: string | null;
  userEdited: boolean;
}

export interface MappingRow {
  outcomeId: number;
  coNumber: number;
  description: string;
  bloomLevels: number[];
  placeholder: boolean;
  cells: MappingCell[];
}

export interface MappingMatrix {
  course: Course;
  pos: Po[];
  rows: MappingRow[];
  approvedCount: number;
  pendingCount: number;
}

export interface SuggestResult {
  created: number;
  updated: number;
  removed: number;
  skippedApproved: number;
  skippedEdited: number;
}

export interface MappingActionRequest {
  mappingId?: number | null;
  outcomeId?: number;
  po?: string;
  strength?: number;
  justification?: string;
}

export interface MappingUploadResult {
  success: boolean;
  importedCount: number;
  updatedCount: number;
  bloomUpdatedCount: number;
  errors: string[];
}

export interface Settings {
  passPercent: number;
  level1Upper: number;
  level2Upper: number;
}

export interface AssessmentSummary {
  assessment: string;
  students: number;
  cosAssessed: number;
  absentCells: number;
  uploadedAt: string | null;
}

export interface UploadResult {
  success: boolean;
  assessment: string;
  students: number;
  cosAssessed: number;
  absentCells: number;
  replacedExisting: boolean;
  errors: string[];
}

export interface PerAssessment {
  assessment: string;
  totalStudents: number;
  absent: number;
  passed: number;
  percentPassed: number;
  level: number;
  maxMarks: number;
}

export interface CoAttainment {
  coNumber: number;
  description: string;
  perAssessment: PerAssessment[];
  level: number | null;
}

export interface PoAttainment {
  po: string;
  title: string;
  attainment: number | null;
  contributingMappings: number;
}

export interface Attainment {
  course: Course;
  settings: Settings;
  assessments: string[];
  coAttainment: CoAttainment[];
  poAttainment: PoAttainment[];
  unapprovedMappings: number;
  approvedMappings: number;
}

export type Role = "FACULTY" | "COORDINATOR" | "HOD";

export interface User {
  name: string;
  role: Role;
}