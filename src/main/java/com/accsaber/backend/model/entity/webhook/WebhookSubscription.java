package com.accsaber.backend.model.entity.webhook;

import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;

import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "webhook_subscriptions")
@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WebhookSubscription {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "application_id", nullable = false, updatable = false)
    private UUID applicationId;

    @Column(name = "user_id")
    private Long userId;

    @Column(nullable = false, updatable = false)
    private String url;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 16)
    @Builder.Default
    private WebhookFormat format = WebhookFormat.json;

    @Column(nullable = false, columnDefinition = "jsonb")
    @JdbcTypeCode(SqlTypes.JSON)
    @Builder.Default
    private Set<WebhookEvent> events = EnumSet.noneOf(WebhookEvent.class);

    @Enumerated(EnumType.STRING)
    @Column(name = "target_type", length = 16)
    private WebhookTargetType targetType;

    @Column(name = "target_id", length = 64)
    private String targetId;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(name = "failure_streak", nullable = false)
    private int failureStreak;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
