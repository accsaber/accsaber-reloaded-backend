package com.accsaber.backend.model.entity.milestone;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import com.accsaber.backend.model.dto.MilestoneQuerySpec;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.Curve;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "milestones")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class Milestone {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "set_id", nullable = false)
    private MilestoneSet milestoneSet;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "category_id")
    private Category category;

    @Column(nullable = false)
    private String title;

    private String description;

    @Column(nullable = false)
    private String type;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private MilestoneTier tier = MilestoneTier.bronze;

    @Column(nullable = false)
    @Builder.Default
    private double xp = 0.0;

    @Column(name = "query_spec", nullable = false, columnDefinition = "jsonb")
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    private MilestoneQuerySpec querySpec;

    @Column(name = "target_value", nullable = false)
    private Double targetValue;

    @Column(nullable = false)
    @Builder.Default
    private String comparison = "GTE";

    @Column(name = "progress_model", nullable = false)
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private MilestoneProgressModel progressModel = MilestoneProgressModel.LINEAR;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "progress_curve_id")
    private Curve progressCurve;

    @Column(name = "progress_floor")
    private Double progressFloor;

    @Column(name = "icon_group", nullable = false)
    @Builder.Default
    private String iconGroup = "GENERAL";

    @Column(name = "position_x", nullable = false)
    private double positionX;

    @Column(name = "position_y", nullable = false)
    private double positionY;

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private MilestoneStatus status = MilestoneStatus.DRAFT;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public boolean needsEveryRowAtTarget() {
        return querySpec.having() != null && "MIN".equalsIgnoreCase(querySpec.select().function())
                && "GTE".equals(comparison);
    }

    public UUID categoryId() {
        return category != null ? category.getId() : null;
    }
}
