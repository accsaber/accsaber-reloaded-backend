package com.accsaber.backend.model.dto.request.application;

import java.util.Set;
import java.util.UUID;

import com.accsaber.backend.model.entity.application.ApplicationScope;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record AuthorizationRequest(
        @NotNull UUID applicationId,
        @NotBlank String redirectUri,
        @NotEmpty Set<ApplicationScope> scopes,
        @NotBlank @Pattern(regexp = "[A-Za-z0-9_-]{43}") String codeChallenge) {
}
