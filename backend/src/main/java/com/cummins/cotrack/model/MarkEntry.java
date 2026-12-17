package com.cummins.cotrack.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** One student's marks for one CO in one assessment component. */
@Entity
@Table(name = "mark_entry",
        indexes = @Index(name = "idx_mark_course_assess", columnList = "course_id, assessment"))
@Getter
@Setter
@NoArgsConstructor
public class MarkEntry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String division;
    private String uploadedBy;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id")
    private Course course;

    @Column(nullable = false, length = 8)
    private String assessment; // ISE, ESE, PR_OR, T1, T2

    @Column(name = "roll_no", nullable = false, length = 40)
    private String rollNo;

    @Column(name = "student_name", length = 160)
    private String studentName;

    @Column(name = "co_number", nullable = false)
    private int coNumber;

    @Column(name = "marks_obtained", nullable = false)
    private double marksObtained;

    @Column(name = "max_marks", nullable = false)
    private double maxMarks;

    @Column(nullable = false)
    private boolean absent;

    @Column(name = "uploaded_at")
    private LocalDateTime uploadedAt;
}
