package com.cummins.cotrack.service;

import com.cummins.cotrack.dto.Dtos.*;
import com.cummins.cotrack.model.*;
import com.cummins.cotrack.repo.Repositories.*;
import com.cummins.cotrack.web.ApiException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

@Service
public class CourseService {
    private final CourseRepository courses;
    private final CourseOutcomeRepository outcomes;
    private final ProgramOutcomeRepository pos;
    private final CourseSettingsRepository settings;
    private final MappingRepository mappingRepo;
    private final MarkEntryRepository markRepo;

    public CourseService(CourseRepository courses, CourseOutcomeRepository outcomes,
                         ProgramOutcomeRepository pos, CourseSettingsRepository settings,
                         MappingRepository mappingRepo, MarkEntryRepository markRepo) {
        this.courses = courses;
        this.outcomes = outcomes;
        this.pos = pos;
        this.settings = settings;
        this.mappingRepo = mappingRepo;
        this.markRepo = markRepo;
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

    /** Create a new subject/course along with its initial Course Outcomes. */
    @Transactional
    public CourseDetailDto createCourse(CreateCourseRequest req) {
        if (req.code() == null || req.code().isBlank()) {
            throw ApiException.badRequest("Course code is required.");
        }
        if (req.name() == null || req.name().isBlank()) {
            throw ApiException.badRequest("Course name is required.");
        }
        String normalizedCode = req.code().trim().toUpperCase();
        if (courses.findByCode(normalizedCode).isPresent()) {
            throw ApiException.badRequest("Course code '" + normalizedCode + "' already exists.");
        }

        Course c = new Course();
        c.setCode(normalizedCode);
        c.setName(req.name().trim());
        c.setCourseType(req.courseType() == null || req.courseType().isBlank() ? "Theory" : req.courseType().trim());
        c.setYear(req.year() == null || req.year().isBlank() ? deriveYear(req.semester()) : req.year().trim());
        c.setSemester(req.semester() > 0 ? req.semester() : 3);
        c.setCredits(Math.max(0, req.credits()));
        c.setIseMarks(Math.max(0, req.iseMarks()));
        c.setEseMarks(Math.max(0, req.eseMarks()));
        c.setPrOrMarks(Math.max(0, req.prOrMarks()));
        c.setTotalMarks(c.getIseMarks() + c.getEseMarks() + c.getPrOrMarks());
        c = courses.save(c);

        List<OutcomeDto> savedOutcomes = new ArrayList<>();
        if (req.outcomes() != null) {
            int coNum = 1;
            for (String desc : req.outcomes()) {
                if (desc != null && !desc.isBlank()) {
                    CourseOutcome o = new CourseOutcome();
                    o.setCourse(c);
                    o.setCoNumber(coNum++);
                    o.setDescription(desc.trim());
                    o.setPlaceholder(false);
                    o = outcomes.save(o);
                    savedOutcomes.add(new OutcomeDto(o.getId(), o.getCoNumber(), o.getDescription(), false));
                }
            }
        }
        return new CourseDetailDto(toDto(c), savedOutcomes);
    }

    /** Delete an entire subject/course along with its COs, mappings, marks, and settings. */
    @Transactional
    public void deleteCourse(Long courseId) {
        Course c = requireCourse(courseId);
        mappingRepo.deleteByCourseId(courseId);
        markRepo.deleteByCourseId(courseId);
        settings.deleteByCourseId(courseId);
        outcomes.deleteByCourseId(courseId);
        courses.delete(c);
    }

    /** Edit any CO text (both official and placeholder COs are editable). */
    @Transactional
    public OutcomeDto replacePlaceholderText(Long outcomeId, String text) {
        CourseOutcome o = outcomes.findById(outcomeId)
                .orElseThrow(() -> ApiException.notFound("CO " + outcomeId + " not found"));
        if (text == null || text.isBlank() || text.length() > 1000) {
            throw ApiException.badRequest("CO text must be 1-1000 characters.");
        }
        o.setDescription(text.trim());
        o.setPlaceholder(false);
        return new OutcomeDto(o.getId(), o.getCoNumber(), o.getDescription(), false);
    }

    /** Add a new CO to an existing subject. */
    @Transactional
    public OutcomeDto addOutcome(Long courseId, CreateOutcomeRequest req) {
        Course c = requireCourse(courseId);
        if (req == null || req.description() == null || req.description().isBlank() || req.description().length() > 1000) {
            throw ApiException.badRequest("CO text must be 1-1000 characters.");
        }
        List<CourseOutcome> existing = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        int nextNum = existing.stream().mapToInt(CourseOutcome::getCoNumber).max().orElse(0) + 1;

        CourseOutcome o = new CourseOutcome();
        o.setCourse(c);
        o.setCoNumber(req.coNumber() != null && req.coNumber() > 0 ? req.coNumber() : nextNum);
        o.setDescription(req.description().trim());
        o.setPlaceholder(false);
        o = outcomes.save(o);
        return new OutcomeDto(o.getId(), o.getCoNumber(), o.getDescription(), false);
    }

    /** Delete a CO along with its mappings, then renumber remaining COs sequentially. */
    @Transactional
    public void deleteOutcome(Long courseId, Long outcomeId) {
        CourseOutcome o = outcomes.findById(outcomeId)
                .orElseThrow(() -> ApiException.notFound("CO " + outcomeId + " not found"));
        if (!o.getCourse().getId().equals(courseId)) {
            throw ApiException.badRequest("CO " + outcomeId + " does not belong to course " + courseId);
        }
        mappingRepo.deleteByOutcomeId(outcomeId);
        outcomes.delete(o);

        // Renumber remaining COs sequentially (1, 2, 3...)
        List<CourseOutcome> remaining = outcomes.findByCourseIdOrderByCoNumberAsc(courseId);
        int num = 1;
        for (CourseOutcome rem : remaining) {
            if (rem.getCoNumber() != num) {
                rem.setCoNumber(num);
            }
            num++;
        }
    }

    private static String deriveYear(int semester) {
        if (semester <= 2) return "FY";
        if (semester <= 4) return "SY";
        if (semester <= 6) return "TY";
        return "BTech";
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
        if (req.level1Upper() <= 0 || req.level2Upper() > 100 || req.level1Upper() > req.level2Upper())
            throw ApiException.badRequest("Level thresholds must satisfy 0 < Level 1 threshold <= Level 2 upper <= 100.");
        CourseSettings s = settingsFor(courseId);
        s.setPassPercent(req.passPercent());
        s.setLevel1Upper(req.level1Upper());
        s.setLevel2Upper(req.level2Upper());
        return new SettingsDto(s.getPassPercent(), s.getLevel1Upper(), s.getLevel2Upper());
    }
}