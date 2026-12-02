package com.accsaber.backend.model.dto.request.application;

import java.util.Set;

import com.accsaber.backend.model.entity.application.ApplicationScope;

import jakarta.validation.constraints.NotNull;

public record ApplicationScopesRequest(@NotNull Set<ApplicationScope> scopes) {
}
