package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import com.cummins.cotrack.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class CourseService {
    private final CourseRepository courses;
    private final CourseOutcomeRepository outcomes;
    private final ProgramOutcomeRepository pos;
    private final CourseSettingsRepository settings;

    public CourseService(CourseRepository courses, CourseOutcomeRepository outcomes,
                         ProgramOutcomeRepository pos, CourseSettingsRepository settings) {
        this.courses = courses;
        this.outcomes = outcomes;
        this.pos = pos;
        this.settings = settings;
    }

    public static CourseDto toDto(Course c) {
        return new CourseDto(c.getId(), c.getCode(), c.getName(), c.getCourseType(), c.getYear(), c.getSemester(),
                c.getCredits(), c.getIseMarks(), c.getEseMarks(), c.getPrOrMarks(), c.getTotalMarks());
    }

    public static PoDto toDto(ProgramOutcome p) {
        return new PoDto(p.getCode(), p.getNumber(), p.getTitle(), p.getDescription());
    }

    public Course requireCourse(Long id) {
        return courses.findById(id).orElseThrow(() -> ApiException.notFound("Course " + id + " not found"));
    }

    @Transactional(readOnly = true)
    public List<CourseDto> listCourses() {
        return courses.findAllByOrderByIdAsc().stream().map(CourseService::toDto).toList();
    }

    @Transactional(readOnly = true)
    public CourseDetailDto detail(Long id) {
        Course c = requireCourse(id);
        List<OutcomeDto> cos = outcomes.findByCourseIdOrderByCoNumberAsc(id).stream()
                .map(o -> new OutcomeDto(o.getId(), o.getCoNumber(), o.getDescription(), o.isPlaceholder()))
                .toList();
        return new CourseDetailDto(toDto(c), cos);
    }

    @Transactional(readOnly = true)
    public List<PoDto> listPos() {
        return pos.findAllByOrderByNumberAsc().stream().map(CourseService::toDto).toList();
    }

    /** Only auto-drafted (placeholder) CO text may be replaced; official text is immutable. */
    @Transactional
    public OutcomeDto replacePlaceholderText(Long outcomeId, String text) {
        CourseOutcome o = outcomes.findById(outcomeId)
                .orElseThrow(() -> ApiException.notFound("CO " + outcomeId + " not found"));
        if (!o.isPlaceholder()) {
            throw ApiException.badRequest("Official CO text cannot be edited.");
        }
        if (text == null || text.isBlank() || text.length() > 1000) {
            throw ApiException.badRequest("CO text must be 1-1000 characters.");
        }
        o.setDescription(text.trim());
        o.setPlaceholder(false);
        return new OutcomeDto(o.getId(), o.getCoNumber(), o.getDescription(), false);
    }

    // ---- per-course attainment settings ----

    @Transactional
    public CourseSettings settingsFor(Long courseId) {
        return settings.findByCourseId(courseId).orElseGet(() -> {
            CourseSettings s = new CourseSettings();
            s.setCourse(requireCourse(courseId));
            return settings.save(s);
        });
    }

    @Transactional
    public SettingsDto getSettings(Long courseId) {
        CourseSettings s = settingsFor(courseId);
        return new SettingsDto(s.getPassPercent(), s.getLevel1Upper(), s.getLevel2Upper());
    }

    @Transactional
    public SettingsDto updateSettings(Long courseId, SettingsDto req) {
        if (req.passPercent() <= 0 || req.passPercent() > 100)
            throw ApiException.badRequest("Student pass percentage must be between 0 (exclusive) and 100.");
        if (req.level1Upper() <= 0 || req.level2Upper() > 100 || req.level1Upper() >= req.level2Upper())
            throw ApiException.badRequest("Level thresholds must satisfy 0 < Level 1 upper < Level 2 upper <= 100.");
        CourseSettings s = settingsFor(courseId);
        s.setPassPercent(req.passPercent());
        s.setLevel1Upper(req.level1Upper());
        s.setLevel2Upper(req.level2Upper());
        return new SettingsDto(s.getPassPercent(), s.getLevel1Upper(), s.getLevel2Upper());
    }
}
