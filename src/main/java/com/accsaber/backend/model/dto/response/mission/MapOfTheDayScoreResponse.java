package com.accsaber.backend.model.dto.response.mission;

import java.time.Instant;
import java.util.UUID;

import com.accsaber.backend.model.dto.response.common.PlayerRef;

public record MapOfTheDayScoreResponse(long rank, PlayerRef player, UUID scoreId, Integer score, Double accuracy,
        Instant timeSet) {
}
