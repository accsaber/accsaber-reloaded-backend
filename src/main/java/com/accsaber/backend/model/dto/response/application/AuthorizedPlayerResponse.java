package com.accsaber.backend.model.dto.response.application;

import java.time.Instant;
import java.util.Set;

import com.accsaber.backend.model.dto.response.common.PlayerRef;
import com.accsaber.backend.model.entity.application.ApplicationScope;

public record AuthorizedPlayerResponse(
        PlayerRef player,
        Set<ApplicationScope> scopes,
        Instant authorizedAt) {
}
