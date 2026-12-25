package com.accsaber.backend.model.dto.response.webhook;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.accsaber.backend.model.dto.response.common.PlayerRef;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookFormat;

public record WebhookResponse(
        UUID id,
        String url,
        WebhookFormat format,
        Set<WebhookEvent> events,
        List<WebhookTargetResponse> targets,
        PlayerRef grantedBy,
        boolean active,
        int failureStreak,
        List<WebhookDeliveryState> recentDeliveries,
        Instant createdAt) {
}
