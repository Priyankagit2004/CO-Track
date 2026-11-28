package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import com.cummins.cotrack.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.*;

@Service
public class MappingService {
    public static final Set<String> ROLES = Set.of("FACULTY", "COORDINATOR", "HOD");

    private final CourseService courseService;
    private final CourseOutcomeRepository outcomes;
    private final ProgramOutcomeRepository posRepo;
    private final MappingRepository mappings;
    private final SuggestionEngine engine;

    public MappingService(CourseService courseService, CourseOutcomeRepository outcomes,
                          ProgramOutcomeRepository posRepo, MappingRepository mappings, SuggestionEngine engine) {
        this.courseService = courseService;
        this.outcomes = outcomes;
        this.posRepo = posRepo;
        this.mappings = mappings;
        this.engine = engine;
    }

    /** "Name (ROLE)" from the X-User / X-User-Role headers. Only Faculty, Coordinator or HOD may change data. */
    public static String actor(String name, String role) {
        if (name == null || name.isBlank())
            throw ApiException.forbidden("Enter your name and role (top bar) before editing or approving.");
        String r = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
        if (!ROLES.contains(r))
            throw ApiException.forbidden("Only Faculty, Coordinator or HOD can edit or approve mappings.");
        return name.trim() + " (" + r + ")";
    }

    @Transactional(readOnly = true)
    public MappingMatrixDto matrix(Long courseId) {
        Course course = courseService.requireCourse(courseId);
        List<ProgramOutcome> pos = posRepo.findAllByOrderByNumberAsc();
        List<CourseOutcome> cos = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        Map<String, CoPoMapping> byKey = new HashMap<>();
        for (CoPoMapping m : mappings.findAllForCourse(courseId))
            byKey.put(m.getOutcome().getId() + ":" + m.getPo().getCode(), m);

        int approved = 0, pending = 0;
        List<MappingRowDto> rows = new ArrayList<>();
        for (CourseOutcome co : cos) {
            List<MappingCellDto> cells = new ArrayList<>();
            for (ProgramOutcome po : pos) {
                CoPoMapping m = byKey.get(co.getId() + ":" + po.getCode());
                if (m == null) {
                    cells.add(new MappingCellDto(null, po.getCode(), 0, null, null, null, null, null, false));
                } else {
                    if (m.getStatus() == MappingStatus.APPROVED) approved++;
                    else pending++;
                    cells.add(new MappingCellDto(m.getId(), po.getCode(), m.getStrength(), m.getConfidence(),
                            m.getJustification(), m.getStatus().name(), m.getApprovedBy(), m.getApprovedAt(),
                            m.isUserEdited()));
                }
            }
            rows.add(new MappingRowDto(co.getId(), co.getCoNumber(), co.getDescription(), co.isPlaceholder(), cells));
        }
        return new MappingMatrixDto(CourseService.toDto(course), pos.stream().map(CourseService::toDto).toList(),
                rows, approved, pending);
    }

    /**
     * Runs the suggestion engine. APPROVED rows and rows a person has edited are never touched.
     * Stale untouched suggestions that the engine no longer proposes are removed.
     */
    @Transactional
    public SuggestResultDto suggest(Long courseId) {
        Course course = courseService.requireCourse(courseId);
        Map<Integer, ProgramOutcome> poByNo = new HashMap<>();
        posRepo.findAll().forEach(p -> poByNo.put(p.getNumber(), p));

        int created = 0, updated = 0, removed = 0, skippedApproved = 0, skippedEdited = 0;
        List<CourseOutcome> cos = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        Map<Long, Map<Long, CoPoMapping>> byCo = new HashMap<>();
        for (CoPoMapping m : mappings.findAllForCourse(courseId))
            byCo.computeIfAbsent(m.getOutcome().getId(), k -> new HashMap<>()).put(m.getPo().getId(), m);

        for (CourseOutcome co : cos) {
            Map<Long, CoPoMapping> rowMap = byCo.getOrDefault(co.getId(), new HashMap<>());
            Set<Long> proposed = new HashSet<>();
            for (SuggestionEngine.Suggestion s : engine.suggest(co.getDescription(), course.getCourseType())) {
                ProgramOutcome po = poByNo.get(s.poNumber());
                if (po == null) continue; // never PO12+
                proposed.add(po.getId());
                CoPoMapping m = rowMap.get(po.getId());
                if (m == null) {
                    m = new CoPoMapping();
                    m.setOutcome(co);
                    m.setPo(po);
                    created++;
                } else if (m.getStatus() == MappingStatus.APPROVED) {
                    skippedApproved++;
                    continue;
                } else if (m.isUserEdited()) {
                    skippedEdited++;
                    continue;
                } else {
                    updated++;
                }
                m.setStrength(s.strength());
                m.setConfidence(s.confidence());
                m.setJustification(s.justification());
                m.setStatus(MappingStatus.SUGGESTED);
                m.setUpdatedAt(LocalDateTime.now());
                mappings.save(m);
            }
            for (CoPoMapping m : rowMap.values()) {
                if (!proposed.contains(m.getPo().getId())
                        && m.getStatus() != MappingStatus.APPROVED && !m.isUserEdited()) {
                    mappings.delete(m);
                    removed++;
                }
            }
        }
        return new SuggestResultDto(created, updated, removed, skippedApproved, skippedEdited);
    }

    /** Edit strength (0 removes the mapping from attainment) and/or justification. An edit makes the row pending again. */
    @Transactional
    public MappingCellDto update(MappingUpdateRequest req) {
        if (req.outcomeId() == null || req.po() == null)
            throw ApiException.badRequest("outcomeId and po are required.");
        CourseOutcome co = outcomes.findById(req.outcomeId())
                .orElseThrow(() -> ApiException.notFound("CO not found"));
        ProgramOutcome po = posRepo.findByCode(req.po())
                .orElseThrow(() -> ApiException.badRequest("Unknown program outcome " + req.po() + " (valid: PO1-PO11)."));

        CoPoMapping m = mappings.findByOutcomeIdAndPoId(co.getId(), po.getId()).orElse(null);
        int strength = req.strength() != null ? req.strength() : (m != null ? m.getStrength() : 0);
        if (strength < 0 || strength > 3) throw ApiException.badRequest("Strength must be 0, 1, 2 or 3.");
        String just = req.justification() != null ? req.justification().trim()
                : (m != null ? m.getJustification() : null);
        if (just != null && just.length() > 1500) throw ApiException.badRequest("Justification is too long (max 1500).");

        if (m == null) {
            if (strength == 0) // nothing to remove
                return new MappingCellDto(null, po.getCode(), 0, null, null, null, null, null, false);
            m = new CoPoMapping();
            m.setOutcome(co);
            m.setPo(po);
        } else if (m.getStrength() == strength && Objects.equals(emptyToNull(m.getJustification()), emptyToNull(just))) {
            return cell(m); // no change: leave approval intact
        }
        m.setStrength(strength);
        m.setJustification(just);
        m.setUserEdited(true);
        m.setStatus(MappingStatus.SUGGESTED);
        m.setApprovedBy(null);
        m.setApprovedAt(null);
        m.setUpdatedAt(LocalDateTime.now());
        return cell(mappings.save(m));
    }

    @Transactional
    public MappingCellDto approve(Long mappingId, String approver) {
        CoPoMapping m = mappings.findById(mappingId)
                .orElseThrow(() -> ApiException.notFound("Mapping not found"));
        approveOne(m, approver);
        return cell(m);
    }

    @Transactional
    public int approveAll(Long courseId, String approver) {
        courseService.requireCourse(courseId);
        int n = 0;
        for (CoPoMapping m : mappings.findAllForCourse(courseId)) {
            if (m.getStatus() != MappingStatus.APPROVED) {
                approveOne(m, approver);
                n++;
            }
        }
        return n;
    }

    private void approveOne(CoPoMapping m, String approver) {
        if (m.getStatus() == MappingStatus.APPROVED) return; // permanent memory: keep original approver
        m.setStatus(MappingStatus.APPROVED);
        m.setApprovedBy(approver);
        m.setApprovedAt(LocalDateTime.now());
        mappings.save(m);
    }

    private static String emptyToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static MappingCellDto cell(CoPoMapping m) {
        return new MappingCellDto(m.getId(), m.getPo().getCode(), m.getStrength(), m.getConfidence(),
                m.getJustification(), m.getStatus().name(), m.getApprovedBy(), m.getApprovedAt(), m.isUserEdited());
    }
}
