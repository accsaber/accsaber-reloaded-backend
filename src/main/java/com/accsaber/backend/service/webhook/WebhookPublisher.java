package com.accsaber.backend.service.webhook;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.springframework.stereotype.Component;

import com.accsaber.backend.config.PlainDoubleJackson2Module;
import com.accsaber.backend.model.entity.webhook.WebhookDelivery;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.repository.webhook.WebhookDeliveryRepository;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookPublisher {

    private static final ObjectMapper MAPPER = PlainDoubleJackson2Module.mapper()
            .setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);

    private final WebhookSubscriptions subscriptions;
    private final WebhookDeliveryRepository deliveryRepository;

    public boolean wanted(WebhookEvent event, Collection<String> targetKeys) {
        return !subscriptions.match(event, targetKeys).isEmpty();
    }

    public void publish(WebhookEvent event, Collection<String> targetKeys, Supplier<Object> data) {
        publish(event, targetKeys, data, match -> true);
    }

    public void publish(WebhookEvent event, Collection<String> targetKeys, Supplier<Object> data,
            Predicate<WebhookSubscriptions.Match> allowed) {
        try {
            List<WebhookSubscriptions.Match> matches = subscriptions.match(event, targetKeys).stream()
                    .filter(match -> event.consent() == null || event.consent().applicationOnly()
                            || match.userId() != null)
                    .filter(allowed)
                    .toList();
            if (matches.isEmpty()) {
                return;
            }
            String payload = MAPPER.writeValueAsString(data.get());
            Instant now = Instant.now();
            deliveryRepository.saveAll(matches.stream()
                    .map(match -> WebhookDelivery.builder()
                            .subscriptionId(match.subscriptionId())
                            .eventType(event.wire())
                            .payload(payload)
                            .nextAttemptAt(now)
                            .build())
                    .toList());
        } catch (Exception e) {
            log.error("Could not queue {} webhook deliveries: {}", event.wire(), e.getMessage());
            subscriptions.invalidate();
        }
    }
}
