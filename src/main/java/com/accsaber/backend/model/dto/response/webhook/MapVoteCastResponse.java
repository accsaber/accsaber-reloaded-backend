package com.accsaber.backend.model.dto.response.webhook;

import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.entity.map.VoteType;

public record MapVoteCastResponse(MapDifficultyRef map, VoteType vote, String reason, boolean updated,
        long rating) {
}
