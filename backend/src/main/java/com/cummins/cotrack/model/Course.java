package com.cummins.cotrack.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "course")
@Getter
@Setter
@NoArgsConstructor
public class Course {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 32)
    private String code;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(name = "course_type", nullable = false, length = 60)
    private String courseType;

    /** SY / TY / BTech */
    @Column(name = "study_year", nullable = false, length = 20)
    private String year;

    @Column(nullable = false)
    private int semester;

    @Column(nullable = false)
    private int credits;

    @Column(name = "ise_marks", nullable = false)
    private int iseMarks;

    @Column(name = "ese_marks", nullable = false)
    private int eseMarks;

    @Column(name = "pr_or_marks", nullable = false)
    private int prOrMarks;

    @Column(name = "total_marks", nullable = false)
    private int totalMarks;
}