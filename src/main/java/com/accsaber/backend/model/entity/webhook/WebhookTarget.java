package com.accsaber.backend.model.entity.webhook;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

@Embeddable
public record WebhookTarget(
        @NotNull @Enumerated(EnumType.STRING)
        @Column(name = "target_type", nullable = false, length = 16) WebhookTargetType type,
        @NotBlank @Size(max = 64)
        @Column(name = "target_id", nullable = false, length = 64) String id) {

    public String key() {
        return type.key(id);
    }
}
