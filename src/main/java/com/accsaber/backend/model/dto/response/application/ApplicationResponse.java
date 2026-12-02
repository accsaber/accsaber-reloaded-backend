package com.accsaber.backend.model.dto.response.application;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.accsaber.backend.model.dto.response.common.PlayerRef;
import com.accsaber.backend.model.entity.application.ApplicationScope;

public record ApplicationResponse(
        UUID id,
        String name,
        String description,
        String iconUrl,
        PlayerRef owner,
        boolean confidential,
        List<String> redirectUris,
        Set<ApplicationScope> scopes,
        boolean active,
        Instant suspendedAt,
        String suspensionReason,
        Instant createdAt) {
}
