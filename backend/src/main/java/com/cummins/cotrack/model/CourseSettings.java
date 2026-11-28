package com.cummins.cotrack.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "course_settings", uniqueConstraints = @UniqueConstraint(columnNames = "course_id"))
@Getter
@Setter
@NoArgsConstructor
public class CourseSettings {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "course_id")
    private Course course;

    /** A student passes a CO when marks >= passPercent % of that CO's maximum. */
    @Column(name = "pass_percent", nullable = false)
    private double passPercent = 50.0;

    /** P <= level1Upper -> level 1 */
    @Column(name = "level1_upper", nullable = false)
    private double level1Upper = 50.0;

    /** level1Upper < P <= level2Upper -> level 2; P > level2Upper -> level 3 */
    @Column(name = "level2_upper", nullable = false)
    private double level2Upper = 60.0;
}
