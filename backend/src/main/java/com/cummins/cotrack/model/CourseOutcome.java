package com.cummins.cotrack.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "course_outcome",
        uniqueConstraints = @UniqueConstraint(columnNames = {"course_id", "co_number"}))
@Getter
@Setter
@NoArgsConstructor
public class CourseOutcome {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id")
    private Course course;

    @Column(name = "co_number", nullable = false)
    private int coNumber;

    @Column(nullable = false, length = 1000)
    private String description;

    /** Comma-separated Bloom's levels (1..6), e.g. "2,4". */
    @Column(name = "bloom_levels", length = 32)
    private String bloomLevels;

    /** true when the text was auto-drafted because the official CO text was not supplied. */
    @Column(nullable = false)
    private boolean placeholder;
}