package com.accsaber.backend.service.chat;

import java.util.List;
import java.util.UUID;

import com.accsaber.backend.model.dto.request.chat.SendChatMessageRequest;
import com.accsaber.backend.model.entity.chat.ChatAttachment;
import com.accsaber.backend.security.PlayerUserDetails;

public record ChatPost(Long playerId, String content, UUID applicationId, String senderName,
        String senderAvatarUrl, List<ChatAttachment> attachments) {

    public static ChatPost of(PlayerUserDetails principal, SendChatMessageRequest request) {
        PlayerUserDetails player = PlayerUserDetails.require(principal);
        return new ChatPost(player.getUserId(), request.getContent(), player.getApplicationId(),
                request.getSenderName(), null, null);
    }
}
