package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;

/**
 * Per-assessment percentage P is computed from student marks (absentees treated as 0).
 * Level rules:
 *   - Level 3: P > level2Upper (default > 60%)
 *   - Level 1: P >= level1Upper (editable threshold, e.g. 40 or 60%)
 *   - Level 2: 50 <= P <= level2Upper (50 to 60 band)
 * Final CO level = simple average of per-assessment levels across assessments that assessed that CO.
 * CO-PO contribution = (approved strength * final CO level) / 3.
 * PO attainment = simple average of contributions mapped to each PO (PO1..PO11).
 */
@Service
public class AttainmentService {
    private final CourseService courseService;
    private final com.cummins.cotrack.web.AcademicYears years;
    private final CourseOutcomeRepository outcomes;
    private final ProgramOutcomeRepository posRepo;
    private final MappingRepository mappings;
    private final MarkEntryRepository marks;

    public AttainmentService(CourseService courseService, CourseOutcomeRepository outcomes,
                             ProgramOutcomeRepository posRepo, MappingRepository mappings, MarkEntryRepository marks, com.cummins.cotrack.web.AcademicYears years) {
        this.courseService = courseService;
        this.years=years;
        this.outcomes = outcomes;
        this.posRepo = posRepo;
        this.mappings = mappings;
        this.marks = marks;
    }

    @Transactional
    public AttainmentDto compute(Long courseId,String division) {
        Course course = courseService.requireCourse(courseId);
        CourseSettings st = courseService.settingsFor(courseId);
        List<CourseOutcome> cos = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        List<MarkEntry> all = marks.findByCourseId(courseId);

        // assessment -> co -> entries
        Map<String, Map<Integer, List<MarkEntry>>> grouped = new HashMap<>();
        for (MarkEntry m : all) {
            if(division!=null&&!division.equals(m.getDivision()))continue;
            grouped.computeIfAbsent(m.getAssessment(), k -> new HashMap<>())
                    .computeIfAbsent(m.getCoNumber(), k -> new ArrayList<>()).add(m);
        }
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
                    if (m.isAbsent()) {
                        absent++;
                        continue;
                    }
                    // marks >= pass% of max <=> marks * 100 >= pass * max
                    BigDecimal lhs = BigDecimal.valueOf(m.getMarksObtained()).multiply(BigDecimal.valueOf(100));
                    BigDecimal rhs = pass.multiply(BigDecimal.valueOf(m.getMaxMarks()));
                    if (lhs.compareTo(rhs) >= 0) passed++;
                }
                double p = passed * 100.0 / total;
                int lvl = level(p, st);
                sum += lvl;
                per.add(new PerAssessmentDto(a, total, absent, passed, round2(p), lvl, list.get(0).getMaxMarks()));
            }
            Double avgLvl = per.isEmpty() ? null : round2(sum / per.size());
            if (avgLvl != null) finalLevel.put(co.getCoNumber(), avgLvl);
            coRows.add(new CoAttainmentDto(co.getCoNumber(), co.getDescription(), per, avgLvl));
        }

        // PO attainment from APPROVED mappings only: (strength * coLevel) / 3
        Map<String, List<Double>> contributions = new HashMap<>();
        int approved = 0, unapproved = 0;
        for (CoPoMapping m : mappings.findAllForCourse(courseId)) {
            if (m.getStatus() != MappingStatus.APPROVED) {
                unapproved++;
                continue;
            }
            if (m.getStrength() <= 0) continue;
            approved++;
            Double lvl = finalLevel.get(m.getOutcome().getCoNumber());
            if (lvl == null) continue;
            contributions.computeIfAbsent(m.getPo().getCode(), k -> new ArrayList<>())
                    .add((m.getStrength() * lvl) / 3.0);
        }

        List<PoAttainmentDto> poRows = new ArrayList<>();
        for (ProgramOutcome po : posRepo.findAllByOrderByNumberAsc()) {
            List<Double> list = contributions.get(po.getCode());
            Double att = (list == null || list.isEmpty())
                    ? null
                    : round2(list.stream().mapToDouble(Double::doubleValue).average().orElse(0));
            poRows.add(new PoAttainmentDto(po.getCode(), po.getTitle(), att, list == null ? 0 : list.size()));
        }

        return new AttainmentDto(
                CourseService.withDisplayCode(CourseService.toDto(course),years.displayCode(courseId)),
                new SettingsDto(st.getPassPercent(), st.getLevel1Upper(), st.getLevel2Upper()),
                assessments, coRows, poRows, unapproved, approved
        );
    }

    static int level(double p, CourseSettings st) {
        double l1Upper = st.getLevel1Upper();
        double l2Upper = st.getLevel2Upper() > 0 ? st.getLevel2Upper() : 60.0;
        double eps = 1e-9;

        // 3. Greater than 60 (or configured level2Upper)
        if (p > l2Upper + eps) return 3;

        // 1. >= editable level1Upper (e.g., 40 or 60)
        if (p + eps >= l1Upper) return 1;

        // 2. 50 to 60 band
        if (p + eps >= 50.0 && p <= l2Upper + eps) return 2;

        return 1;
    }

    static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}