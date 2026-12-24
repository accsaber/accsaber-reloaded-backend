package com.accsaber.backend.model.dto.response.item;

import java.time.Instant;

import com.accsaber.backend.model.dto.response.common.PlayerRef;

public record RedemptionResponse(PlayerRef player, Instant redeemedAt) {
}
