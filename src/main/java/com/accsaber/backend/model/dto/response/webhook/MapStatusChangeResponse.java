package com.accsaber.backend.model.dto.response.webhook;

import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;

public record MapStatusChangeResponse(MapDifficultyRef map, MapDifficultyStatus status, boolean rejected,
        String reason) {
}
