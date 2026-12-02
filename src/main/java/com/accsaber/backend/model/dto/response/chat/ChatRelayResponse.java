package com.accsaber.backend.model.dto.response.chat;

import java.time.Instant;
import java.util.UUID;

import com.accsaber.backend.model.dto.response.campaign.CampaignResponse;
import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;
import com.accsaber.backend.model.dto.response.common.ApplicationRef;
import com.accsaber.backend.model.dto.response.common.PlayerRef;

public record ChatRelayResponse(
        UUID id,
        ApplicationRef application,
        PlayerRef enabledBy,
        PublicClanResponse clan,
        CampaignResponse campaign,
        String externalId,
        String label,
        Instant createdAt) {
}
