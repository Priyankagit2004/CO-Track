package com.cummins.cotrack.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "co_po_mapping",
        uniqueConstraints = @UniqueConstraint(columnNames = {"outcome_id", "po_id"}))
@Getter
@Setter
@NoArgsConstructor
public class CoPoMapping {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Used both by JPA and by editors submitting a previously loaded cell. */
    @Version
    @Column(name = "row_version", nullable = false, columnDefinition = "bigint default 0")
    private Long version;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "outcome_id")
    private CourseOutcome outcome;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "po_id")
    private ProgramOutcome po;

    /** 0 (removed), 1 low, 2 medium, 3 high */
    @Column(nullable = false)
    private int strength;

    /** AI confidence 0-100; null for mappings created manually. */
    private Integer confidence;

    @Column(length = 1500)
    private String justification;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private MappingStatus status = MappingStatus.SUGGESTED;

    /** true once a person has changed strength/justification; AI re-runs then leave the row alone. */
    @Column(name = "user_edited", nullable = false)
    private boolean userEdited;

    @Column(name = "approved_by", length = 190)
    private String approvedBy;

    @Column(name = "approved_at")
    private LocalDateTime approvedAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;
}
