package com.accsaber.backend.service.webhook;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;
import com.accsaber.backend.model.entity.webhook.WebhookTarget;
import com.accsaber.backend.model.event.PlayersMergedEvent;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;
import com.accsaber.backend.service.infra.AfterCommit;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class WebhookSubscriptions {

    private static final String SITE_WIDE = "*";
    private static final Boolean KEY = Boolean.TRUE;

    private final WebhookSubscriptionRepository subscriptionRepository;

    private final LoadingCache<Boolean, Map<String, List<Match>>> index = Caffeine.newBuilder()
            .expireAfterWrite(Duration.ofMinutes(10))
            .build(key -> load());

    public record Match(UUID subscriptionId, UUID applicationId, Long userId) {
    }

    public List<Match> match(WebhookEvent event, Collection<String> targetKeys) {
        Map<String, List<Match>> byKey = index.get(KEY);
        if (byKey.isEmpty()) {
            return List.of();
        }
        Map<UUID, Match> matches = new LinkedHashMap<>();
        collect(byKey, event, SITE_WIDE, matches);
        targetKeys.forEach(target -> collect(byKey, event, target, matches));
        return List.copyOf(matches.values());
    }

    public void invalidate() {
        AfterCommit.run(index::invalidateAll);
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPlayersMerged(PlayersMergedEvent event) {
        index.invalidateAll();
    }

    private static void collect(Map<String, List<Match>> byKey, WebhookEvent event, String target,
            Map<UUID, Match> into) {
        byKey.getOrDefault(key(event, target), List.of())
                .forEach(match -> into.putIfAbsent(match.subscriptionId(), match));
    }

    private Map<String, List<Match>> load() {
        Map<String, List<Match>> byKey = new HashMap<>();
        for (WebhookSubscription subscription : subscriptionRepository.findByActiveTrue()) {
            Match match = new Match(subscription.getId(), subscription.getApplicationId(),
                    subscription.getUserId());
            for (WebhookEvent event : subscription.getEvents()) {
                targetKeys(subscription, event)
                        .forEach(target -> byKey.computeIfAbsent(key(event, target), k -> new ArrayList<>())
                                .add(match));
            }
        }
        return byKey;
    }

    private static List<String> targetKeys(WebhookSubscription subscription, WebhookEvent event) {
        if (subscription.getTargets().isEmpty()) {
            return List.of(SITE_WIDE);
        }
        return subscription.getTargets().stream()
                .filter(target -> event.allows(target.type()))
                .map(WebhookTarget::key)
                .toList();
    }

    private static String key(WebhookEvent event, String target) {
        return event.wire() + "|" + target;
    }
}
