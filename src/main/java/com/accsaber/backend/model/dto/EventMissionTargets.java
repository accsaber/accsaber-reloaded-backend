package com.accsaber.backend.model.dto;

import java.time.Instant;
import java.util.UUID;

import com.accsaber.backend.model.entity.mission.MissionSection;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Builder;

@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record EventMissionTargets(
        UUID categoryId,
        UUID mapDifficultyId,
        String playerId,
        Double acc,
        Double ap,
        Integer score,
        Integer count,
        Integer xp,
        Double thresholdAp,
        Integer streak,
        Instant rankedBefore,
        Instant rankedAfter,
        Boolean curatedOnly,
        Boolean requirePass,
        Boolean requirePb,
        Integer maxPerUser,
        Integer days,
        Boolean clanmate,
        Boolean popular,
        MissionSection section,
        Integer xpPerPlayer,
        Integer maxXp) {

    public Long playerIdAsLong() {
        return playerId == null ? null : Long.valueOf(playerId);
    }
}
