package com.accsaber.backend.service.webhook;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.client.WebhookClient;
import com.accsaber.backend.model.entity.notification.NotificationType;
import com.accsaber.backend.model.entity.webhook.WebhookDelivery;
import com.accsaber.backend.model.entity.webhook.WebhookFormat;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.webhook.WebhookDeliveryRepository;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;
import com.accsaber.backend.service.notification.NotificationService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class WebhookDeliveryService {

    static final List<Duration> RETRY_DELAYS = List.of(Duration.ofMinutes(1), Duration.ofMinutes(5),
            Duration.ofMinutes(30), Duration.ofHours(2), Duration.ofHours(6));
    static final int MAX_FAILURE_STREAK = 20;

    private static final int LEASE_SECONDS = 120;
    private static final Duration KEEP_DELIVERED = Duration.ofDays(3);
    private static final Duration KEEP_FAILED = Duration.ofDays(14);

    private final WebhookDeliveryRepository deliveryRepository;
    private final WebhookSubscriptionRepository subscriptionRepository;
    private final ApplicationRepository applicationRepository;
    private final WebhookSubscriptions subscriptions;
    private final NotificationService notificationService;

    public record Claimed(WebhookDelivery delivery, String url, WebhookFormat format) {
    }

    @Transactional
    public List<Claimed> claimDue(int batch) {
        List<WebhookDelivery> due = deliveryRepository.claimDue(batch, LEASE_SECONDS);
        if (due.isEmpty()) {
            return List.of();
        }
        Map<UUID, WebhookSubscription> byId = subscriptionRepository
                .findAllById(due.stream().map(WebhookDelivery::getSubscriptionId).collect(Collectors.toSet()))
                .stream()
                .filter(WebhookSubscription::isActive)
                .collect(Collectors.toMap(WebhookSubscription::getId, Function.identity()));
        return due.stream()
                .map(delivery -> claim(delivery, byId.get(delivery.getSubscriptionId())))
                .filter(Objects::nonNull)
                .toList();
    }

    @Transactional
    public void complete(UUID deliveryId, WebhookClient.Result result) {
        WebhookDelivery delivery = deliveryRepository.findById(deliveryId).orElse(null);
        if (delivery == null) {
            return;
        }
        delivery.setLastStatus(result.status());
        if (result.delivered()) {
            delivery.setDeliveredAt(Instant.now());
            delivery.setNextAttemptAt(null);
            subscriptionRepository.resetFailureStreak(delivery.getSubscriptionId());
            return;
        }
        delivery.setNextAttemptAt(nextAttempt(delivery.getAttempts(), result));
        subscriptionRepository.findByIdForUpdate(delivery.getSubscriptionId())
                .ifPresent(subscription -> recordFailure(subscription, result.gone()));
    }

    @Transactional
    public int purgeFinished() {
        Instant now = Instant.now();
        return deliveryRepository.deleteFinished(now.minus(KEEP_DELIVERED), now.minus(KEEP_FAILED));
    }

    static Instant nextAttempt(int attempts, WebhookClient.Result result) {
        if (result.gone() || attempts > RETRY_DELAYS.size()) {
            return null;
        }
        Duration delay = RETRY_DELAYS.get(attempts - 1);
        Duration asked = result.retryAfter();
        return Instant.now().plus(asked != null && asked.compareTo(delay) > 0 ? asked : delay);
    }

    private static Claimed claim(WebhookDelivery delivery, WebhookSubscription subscription) {
        if (subscription == null) {
            delivery.setNextAttemptAt(null);
            return null;
        }
        return new Claimed(delivery, subscription.getUrl(), subscription.getFormat());
    }

    private void recordFailure(WebhookSubscription subscription, boolean gone) {
        subscription.setFailureStreak(subscription.getFailureStreak() + 1);
        if (!subscription.isActive() || !(gone || subscription.getFailureStreak() >= MAX_FAILURE_STREAK)) {
            return;
        }
        subscription.setActive(false);
        deliveryRepository.cancelPending(subscription.getId());
        subscriptions.invalidate();
        applicationRepository.findById(subscription.getApplicationId())
                .ifPresent(application -> notificationService.notify(application.getOwner().getId(),
                        NotificationType.server, null,
                        "A webhook of " + application.getName() + " was turned off after failing too often", null));
    }
}
