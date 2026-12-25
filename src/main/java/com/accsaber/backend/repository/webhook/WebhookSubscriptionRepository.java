package com.accsaber.backend.repository.webhook;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;

import jakarta.persistence.LockModeType;

public interface WebhookSubscriptionRepository extends JpaRepository<WebhookSubscription, UUID> {

    @EntityGraph(attributePaths = "targets")
    List<WebhookSubscription> findByActiveTrue();

    @EntityGraph(attributePaths = "targets")
    List<WebhookSubscription> findByApplicationIdOrderByCreatedAtDesc(UUID applicationId);

    @EntityGraph(attributePaths = "targets")
    Optional<WebhookSubscription> findByIdAndApplicationId(UUID id, UUID applicationId);

    long countByApplicationId(UUID applicationId);

    @Query("SELECT COUNT(s.id) FROM WebhookSubscription s LEFT JOIN s.targets WHERE s.applicationId = :applicationId")
    long countSlots(@Param("applicationId") UUID applicationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM WebhookSubscription s WHERE s.id = :id")
    Optional<WebhookSubscription> findByIdForUpdate(@Param("id") UUID id);

    @Modifying
    @Query("UPDATE WebhookSubscription s SET s.failureStreak = 0 WHERE s.id = :id AND s.failureStreak > 0")
    int resetFailureStreak(@Param("id") UUID id);

    @Modifying
    @Query("DELETE FROM WebhookSubscription s WHERE s.applicationId = :applicationId")
    int deleteByApplication(@Param("applicationId") UUID applicationId);

    default WebhookSubscription requireOf(UUID id, UUID applicationId) {
        return findByIdAndApplicationId(id, applicationId)
                .orElseThrow(() -> new ResourceNotFoundException("Webhook", id));
    }

    default WebhookSubscription requireForUpdate(UUID id, UUID applicationId) {
        return findByIdForUpdate(id)
                .filter(subscription -> subscription.getApplicationId().equals(applicationId))
                .orElseThrow(() -> new ResourceNotFoundException("Webhook", id));
    }
}
