package com.accsaber.backend.model.dto.request.webhook;

import java.util.Set;

import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookFormat;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

public record WebhookRequest(
        @NotBlank @Size(max = 2000) String url,
        WebhookFormat format,
        @NotEmpty Set<WebhookEvent> events,
        WebhookTargetType targetType,
        @Size(max = 64) String targetId,
        Long userId) {
}
