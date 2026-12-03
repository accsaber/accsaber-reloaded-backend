package com.accsaber.backend.service.webhook;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.accsaber.backend.client.WebhookClient;
import com.accsaber.backend.model.dto.response.webhook.WebhookKeyResponse;
import com.accsaber.backend.model.entity.webhook.WebhookDelivery;
import com.accsaber.backend.model.entity.webhook.WebhookFormat;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.scheduler.Schedulers;

@Slf4j
@Component
@RequiredArgsConstructor
public class WebhookSender {

    private static final int BATCH = 50;
    private static final Duration PING_TIMEOUT = Duration.ofSeconds(10);

    private final WebhookDeliveryService deliveryService;
    private final WebhookClient client;
    private final WebhookSigner signer;
    private final DiscordMessages discordMessages;

    public void sendDue() {
        for (WebhookDeliveryService.Claimed claimed : deliveryService.claimDue(BATCH)) {
            WebhookDelivery delivery = claimed.delivery();
            String body = body(claimed.format(), delivery.getId(), delivery.getEventType(),
                    delivery.getCreatedAt(), delivery.getPayload());
            client.post(claimed.url(), headers(claimed.url(), delivery.getId(), delivery.getEventType(), body), body)
                    .publishOn(Schedulers.boundedElastic())
                    .subscribe(result -> deliveryService.complete(delivery.getId(), result),
                            error -> log.error("Webhook delivery {} could not be recorded: {}", delivery.getId(),
                                    error.getMessage()));
        }
    }

    public WebhookKeyResponse signingKey() {
        return new WebhookKeyResponse("Ed25519", signer.publicKey());
    }

    public String rejection(String url) {
        return client.rejection(url);
    }

    public boolean ping(String url, WebhookFormat format) {
        UUID id = UUID.randomUUID();
        String body = body(format, id, "ping", Instant.now(), "{}");
        WebhookClient.Result result = client.post(url, headers(url, id, "ping", body), body).block(PING_TIMEOUT);
        return result != null && result.delivered();
    }

    private Map<String, String> headers(String url, UUID deliveryId, String eventType, String body) {
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        return Map.of(
                "User-Agent", "AccSaber-Webhooks",
                "X-AccSaber-Event", eventType,
                "X-AccSaber-Delivery", deliveryId.toString(),
                "X-AccSaber-Timestamp", timestamp,
                "X-AccSaber-Signature", signer.sign(timestamp + "." + url + "." + body));
    }

    private String body(WebhookFormat format, UUID id, String eventType, Instant createdAt, String data) {
        if (format == WebhookFormat.discord) {
            return discordMessages.body(eventType, data);
        }
        return "{\"id\":\"" + id + "\",\"type\":\"" + eventType + "\",\"createdAt\":\"" + createdAt
                + "\",\"data\":" + data + "}";
    }
}
