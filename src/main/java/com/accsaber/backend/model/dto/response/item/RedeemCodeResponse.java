package com.accsaber.backend.model.dto.response.item;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.accsaber.backend.model.dto.response.milestone.MilestoneRewardResponse;

public record RedeemCodeResponse(UUID id, String code, boolean active, List<MilestoneRewardResponse> rewards,
        long redemptions, Instant startsAt, Instant endsAt, Instant createdAt) {
}
