package com.accsaber.backend.model.dto.response.mission;

import java.time.Instant;
import java.time.LocalDate;

import com.accsaber.backend.model.dto.response.map.PublicMapDifficultyResponse;
import com.fasterxml.jackson.annotation.JsonInclude;

@JsonInclude(JsonInclude.Include.NON_NULL)
public record MapOfTheDayResponse(LocalDate day, PublicMapDifficultyResponse map, Integer players, Integer xp,
        Integer baseXp, Integer xpPerPlayer, Integer maxXp, Instant endsAt, Boolean finished) {
}
