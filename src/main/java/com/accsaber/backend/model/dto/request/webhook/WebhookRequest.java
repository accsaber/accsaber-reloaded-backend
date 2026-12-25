package com.accsaber.backend.model.dto.request.webhook;

import java.util.Set;

import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookFormat;
import com.accsaber.backend.model.entity.webhook.WebhookTarget;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record WebhookRequest(
        @NotBlank @Size(max = 2000) String url,
        WebhookFormat format,
        @NotEmpty Set<WebhookEvent> events,
        Set<@NotNull @Valid WebhookTarget> targets,
        Long userId) {

    public WebhookRequest {
        targets = targets == null ? Set.of() : targets;
    }
}
