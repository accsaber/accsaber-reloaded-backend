package com.accsaber.backend.model.dto.response.application;

import java.time.Instant;
import java.util.Set;

import com.accsaber.backend.model.entity.application.ApplicationScope;

public record AuthorizedApplicationResponse(
        ApplicationResponse application,
        Set<ApplicationScope> scopes,
        Instant authorizedAt) {
}
