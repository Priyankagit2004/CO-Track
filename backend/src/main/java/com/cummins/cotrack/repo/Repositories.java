package com.cummins.cotrack.repo;

import com.cummins.cotrack.model.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public final class Repositories {
    private Repositories() {}

    public interface CourseRepository extends JpaRepository<Course, Long> {
        List<Course> findAllByOrderByIdAsc();
        Optional<Course> findByCode(String code);
    }

    public interface CourseOutcomeRepository extends JpaRepository<CourseOutcome, Long> {
        List<CourseOutcome> findByCourseIdOrderByCoNumberAsc(Long courseId);
    }

    public interface ProgramOutcomeRepository extends JpaRepository<ProgramOutcome, Long> {
        List<ProgramOutcome> findAllByOrderByNumberAsc();
        Optional<ProgramOutcome> findByCode(String code);
    }

    public interface MappingRepository extends JpaRepository<CoPoMapping, Long> {
        @Query("select m from CoPoMapping m join fetch m.outcome o join fetch m.po p " +
               "where o.course.id = :courseId order by o.coNumber, p.number")
        List<CoPoMapping> findAllForCourse(@Param("courseId") Long courseId);

        Optional<CoPoMapping> findByOutcomeIdAndPoId(Long outcomeId, Long poId);
    }

    public interface MarkEntryRepository extends JpaRepository<MarkEntry, Long> {
        List<MarkEntry> findByCourseId(Long courseId);

        @Modifying
        @Query("delete from MarkEntry m where m.course.id = :courseId and m.assessment = :assessment")
        int deleteForAssessment(@Param("courseId") Long courseId, @Param("assessment") String assessment);
    }

    public interface CourseSettingsRepository extends JpaRepository<CourseSettings, Long> {
        Optional<CourseSettings> findByCourseId(Long courseId);
    }
}
