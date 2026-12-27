package com.accsaber.backend.model.dto.request.mission;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

public record MapOfTheDayRequest(@NotNull UUID mapDifficultyId) {
}
