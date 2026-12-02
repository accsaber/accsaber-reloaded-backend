package com.accsaber.backend.model.dto.response.webhook;

import java.time.Instant;
import java.util.UUID;

public record WebhookDeliveryResponse(
        UUID id,
        String event,
        int attempts,
        Integer lastStatus,
        Instant deliveredAt,
        Instant nextAttemptAt,
        Instant createdAt) {
}
