package com.accsaber.backend.service.chat;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarRefResponse;
import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;
import com.accsaber.backend.model.entity.chat.ChatMessage;
import com.accsaber.backend.model.dto.response.common.ApplicationRef;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.service.clan.ClanRefCache;

public interface ChatChannel {

    void assertParticipant(UUID channelId, Long userId);

    Page<ChatMessage> findMessages(UUID channelId, Pageable pageable);

    ChatMessage newMessage(UUID channelId, User author, String content);

    List<ChatMessageResponse> toResponses(List<ChatMessage> messages);

    default void assertRelayAllowed(UUID channelId, Long userId) {
        assertParticipant(channelId, userId);
    }

    default WebhookEvent webhookEvent() {
        return null;
    }

    default void prune(UUID channelId) {
    }

    default void posted(ChatMessage message) {
    }

    void broadcast(UUID channelId, String json);

    static boolean allows(Runnable check) {
        try {
            check.run();
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    static ChatMessageResponse toResponse(ChatMessage message, PublicClanResponse clan) {
        return toResponse(message, clan, null);
    }

    static ChatMessageResponse toResponse(ChatMessage message, PublicClanResponse clan, Boolean rankingTeam) {
        return new ChatMessageResponse(message.getId(), ClanRefCache.playerRef(message.getUser()), message.getContent(),
                message.getEvent(), ClanRefCache.playerRef(message.getSubjectUser()), clan,
                ClanWarRefResponse.of(message.getWar()), message.getCreatedAt(), rankingTeam,
                ApplicationRef.of(message.getApplication()), message.getSenderName(),
                message.getSenderAvatarUrl(), message.getAttachments());
    }
}
