package com.accsaber.backend.repository.webhook;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.model.entity.webhook.WebhookDelivery;

public interface WebhookDeliveryRepository extends JpaRepository<WebhookDelivery, UUID> {

    @Query(value = """
            UPDATE webhook_deliveries d
            SET attempts = d.attempts + 1, next_attempt_at = now() + make_interval(secs => :leaseSeconds)
            WHERE d.id IN (
                SELECT due.id FROM webhook_deliveries due
                WHERE due.next_attempt_at <= now()
                ORDER BY due.next_attempt_at
                LIMIT :batch
                FOR UPDATE SKIP LOCKED)
            RETURNING d.*
            """, nativeQuery = true)
    List<WebhookDelivery> claimDue(@Param("batch") int batch, @Param("leaseSeconds") int leaseSeconds);

    @Query(value = """
            SELECT s.id, recent.state
            FROM webhook_subscriptions s
            CROSS JOIN LATERAL (
                SELECT CASE WHEN d.delivered_at IS NOT NULL THEN 'delivered'
                            WHEN d.next_attempt_at IS NULL THEN 'failed'
                            ELSE 'pending' END AS state,
                       d.created_at
                FROM webhook_deliveries d
                WHERE d.subscription_id = s.id
                ORDER BY d.created_at DESC
                LIMIT :perSubscription) recent
            WHERE s.id IN (:subscriptionIds)
            ORDER BY s.id, recent.created_at DESC
            """, nativeQuery = true)
    List<Object[]> findRecentStates(@Param("subscriptionIds") Collection<UUID> subscriptionIds,
            @Param("perSubscription") int perSubscription);

    List<WebhookDelivery> findBySubscriptionIdOrderByCreatedAtDesc(UUID subscriptionId, Pageable pageable);

    @Modifying
    @Query("""
            UPDATE WebhookDelivery d SET d.nextAttemptAt = NULL
            WHERE d.subscriptionId = :subscriptionId AND d.nextAttemptAt IS NOT NULL
            """)
    int cancelPending(@Param("subscriptionId") UUID subscriptionId);

    @Modifying
    @Query("""
            DELETE FROM WebhookDelivery d
            WHERE d.deliveredAt < :deliveredBefore
               OR (d.deliveredAt IS NULL AND d.nextAttemptAt IS NULL AND d.createdAt < :failedBefore)
            """)
    int deleteFinished(@Param("deliveredBefore") Instant deliveredBefore, @Param("failedBefore") Instant failedBefore);
}
