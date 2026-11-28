package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * CO level per assessment:  P = % of ALL students (absentees included) with marks >= passPercent% of the CO max.
 *   P <= level1Upper -> 1 ; level1Upper < P <= level2Upper -> 2 ; P > level2Upper -> 3.
 * Final CO level = simple average of the per-assessment levels (assessments that assessed that CO).
 * CO-PO contribution = approved strength * final CO level / 3.
 * PO attainment = simple average of the contributions mapped to that PO (PO1..PO11 only).
 */
@Service
public class AttainmentService {
    private final CourseService courseService;
    private final CourseOutcomeRepository outcomes;
    private final ProgramOutcomeRepository posRepo;
    private final MappingRepository mappings;
    private final MarkEntryRepository marks;

    public AttainmentService(CourseService courseService, CourseOutcomeRepository outcomes,
                             ProgramOutcomeRepository posRepo, MappingRepository mappings, MarkEntryRepository marks) {
        this.courseService = courseService;
        this.outcomes = outcomes;
        this.posRepo = posRepo;
        this.mappings = mappings;
        this.marks = marks;
    }

    @Transactional
    public AttainmentDto compute(Long courseId) {
        Course course = courseService.requireCourse(courseId);
        CourseSettings st = courseService.settingsFor(courseId);
        List<CourseOutcome> cos = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        List<MarkEntry> all = marks.findByCourseId(courseId);

        // assessment -> co -> entries
        Map<String, Map<Integer, List<MarkEntry>>> grouped = new HashMap<>();
        for (MarkEntry m : all)
            grouped.computeIfAbsent(m.getAssessment(), k -> new HashMap<>())
                    .computeIfAbsent(m.getCoNumber(), k -> new ArrayList<>()).add(m);
        List<String> assessments = MarksService.ASSESSMENTS.stream().filter(grouped::containsKey).toList();

        BigDecimal pass = BigDecimal.valueOf(st.getPassPercent());
        List<CoAttainmentDto> coRows = new ArrayList<>();
        Map<Integer, Double> finalLevel = new HashMap<>();

        for (CourseOutcome co : cos) {
            List<PerAssessmentDto> per = new ArrayList<>();
            double sum = 0;
            for (String a : assessments) {
                List<MarkEntry> list = grouped.get(a).get(co.getCoNumber());
                if (list == null || list.isEmpty()) continue; // CO not assessed here
                int total = list.size();
                int absent = 0, passed = 0;
                for (MarkEntry m : list) {
                    if (m.isAbsent()) { absent++; continue; }
                    // marks >= pass% of max  <=>  marks*100 >= pass*max   (BigDecimal avoids float edge cases)
                    BigDecimal lhs = BigDecimal.valueOf(m.getMarksObtained()).multiply(BigDecimal.valueOf(100));
                    BigDecimal rhs = pass.multiply(BigDecimal.valueOf(m.getMaxMarks()));
                    if (lhs.compareTo(rhs) >= 0) passed++;
                }
                double p = passed * 100.0 / total;
                int level = level(p, st);
                sum += level;
                per.add(new PerAssessmentDto(a, total, absent, passed, round2(p), level, list.get(0).getMaxMarks()));
            }
            Double lvl = per.isEmpty() ? null : round2(sum / per.size());
            if (lvl != null) finalLevel.put(co.getCoNumber(), lvl);
            coRows.add(new CoAttainmentDto(co.getCoNumber(), co.getDescription(), per, lvl));
        }

        // PO attainment from APPROVED mappings only
        Map<String, List<Double>> contributions = new HashMap<>();
        int approved = 0, unapproved = 0;
        for (CoPoMapping m : mappings.findAllForCourse(courseId)) {
            if (m.getStatus() != MappingStatus.APPROVED) { unapproved++; continue; }
            if (m.getStrength() <= 0) continue;
            approved++;
            Double lvl = finalLevel.get(m.getOutcome().getCoNumber());
            if (lvl == null) continue; // no marks for this CO yet
            contributions.computeIfAbsent(m.getPo().getCode(), k -> new ArrayList<>())
                    .add(m.getStrength() * lvl / 3.0);
        }
        List<PoAttainmentDto> poRows = new ArrayList<>();
        for (ProgramOutcome po : posRepo.findAllByOrderByNumberAsc()) {
            List<Double> list = contributions.get(po.getCode());
            Double att = list == null || list.isEmpty() ? null
                    : round2(list.stream().mapToDouble(Double::doubleValue).average().orElse(0));
            poRows.add(new PoAttainmentDto(po.getCode(), po.getTitle(), att, list == null ? 0 : list.size()));
        }

        return new AttainmentDto(CourseService.toDto(course),
                new SettingsDto(st.getPassPercent(), st.getLevel1Upper(), st.getLevel2Upper()),
                assessments, coRows, poRows, unapproved, approved);
    }

    static int level(double p, CourseSettings st) {
        if (p <= st.getLevel1Upper() + 1e-9) return 1;
        if (p <= st.getLevel2Upper() + 1e-9) return 2;
        return 3;
    }

    static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
