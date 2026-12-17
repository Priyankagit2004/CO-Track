package com.cummins.cotrack.dto;

import java.time.LocalDateTime;
import java.util.List;

public final class Dtos {
    private Dtos() {}

    public record PoDto(String code, int number, String title, String description) {}

    public record CourseDto(Long id, String code, String name, String courseType, String year, int semester,
                            int credits, int iseMarks, int eseMarks, int prOrMarks, int totalMarks) {}

    public record OutcomeDto(Long id, int coNumber, String description, List<Integer> bloomLevels,
                             boolean placeholder) {}

    public record CourseDetailDto(CourseDto course, List<OutcomeDto> outcomes) {}

    public record CreateCourseRequest(String code, String name, String courseType, String year, int semester,
                                      int credits, int iseMarks, int eseMarks, int prOrMarks,
                                      List<String> outcomes) {}

    public record CreateOutcomeRequest(Integer coNumber, String description, List<Integer> bloomLevels) {}

    public record UpdateOutcomeRequest(String description, List<Integer> bloomLevels) {}

    public record MappingCellDto(Long mappingId, String po, int strength, Integer confidence, String justification,
                                 String status, String approvedBy, LocalDateTime approvedAt, boolean userEdited, Long version) {}

    public record MappingRowDto(Long outcomeId, int coNumber, String description, List<Integer> bloomLevels,
                                boolean placeholder, List<MappingCellDto> cells) {}

    public record MappingMatrixDto(CourseDto course, List<PoDto> pos, List<MappingRowDto> rows,
                                   int approvedCount, int pendingCount) {}

    public record SuggestResultDto(int created, int updated, int removed, int skippedApproved, int skippedEdited) {}

    public record MappingUpdateRequest(Long outcomeId, String po, Integer strength, String justification,
                                       Long mappingId, Long version) {}

    public record MappingActionRequest(Long mappingId, Long outcomeId, String po,
                                     Integer strength, String justification, Long version) {}

    public record MappingMoveRequest(Long mappingId, Long version, String targetPo) {}
    public record MappingRevision(Long mappingId, Long version) {}
    public record MappingBulkApprovalRequest(List<MappingRevision> mappings) {}

    public record MappingUploadResultDto(boolean success, int importedCount, int updatedCount,
                                         int bloomUpdatedCount, List<String> errors) {}

    public record SettingsDto(double passPercent, double level1Upper, double level2Upper) {}

    public record AssessmentSummaryDto(String assessment, int students, int cosAssessed, int absentCells,
                                       LocalDateTime uploadedAt) {}

    public record UploadResultDto(boolean success, String assessment, int students, int cosAssessed, int absentCells,
                                  boolean replacedExisting, List<String> errors) {}

    public record PerAssessmentDto(String assessment, int totalStudents, int absent, int passed,
                                   double percentPassed, int level, double maxMarks) {}

    public record CoAttainmentDto(int coNumber, String description, List<PerAssessmentDto> perAssessment,
                                  Double level) {}

    public record PoAttainmentDto(String po, String title, Double attainment, int contributingMappings) {}

    public record AttainmentDto(CourseDto course, SettingsDto settings, List<String> assessments,
                                List<CoAttainmentDto> coAttainment, List<PoAttainmentDto> poAttainment,
                                int unapprovedMappings, int approvedMappings) {}
}