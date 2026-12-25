package com.accsaber.backend.model.dto.response.webhook;

import com.accsaber.backend.model.dto.response.campaign.CampaignResponse;
import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;
import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.dto.response.common.PlayerRef;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;

public record WebhookTargetResponse(
        WebhookTargetType type,
        String id,
        PlayerRef player,
        PublicClanResponse clan,
        CampaignResponse campaign,
        MapDifficultyRef map) {
}
