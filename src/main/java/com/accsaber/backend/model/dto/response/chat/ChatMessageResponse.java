package com.accsaber.backend.model.dto.response.chat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.accsaber.backend.model.dto.response.clan.ClanWarRefResponse;
import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;
import com.accsaber.backend.model.dto.response.common.ApplicationRef;
import com.accsaber.backend.model.dto.response.common.PlayerRef;
import com.accsaber.backend.model.entity.chat.ChatAttachment;
import com.accsaber.backend.model.entity.chat.ChatEvent;

public record ChatMessageResponse(
        UUID id,
        PlayerRef author,
        String content,
        ChatEvent event,
        PlayerRef subject,
        PublicClanResponse clan,
        ClanWarRefResponse war,
        Instant createdAt,
        Boolean rankingTeam,
        ApplicationRef application,
        String senderName,
        String senderAvatarUrl,
        List<ChatAttachment> attachments) {
}
