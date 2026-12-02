package com.accsaber.backend.service.chat;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.UnauthorizedException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.chat.BridgedMessageRequest;
import com.accsaber.backend.model.dto.request.chat.ChatRelayRequest;
import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.model.dto.response.chat.ChatRelayResponse;
import com.accsaber.backend.model.entity.chat.ChatRelay;
import com.accsaber.backend.repository.chat.ChatRelayRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.campaign.CampaignChatChannel;
import com.accsaber.backend.service.clan.ClanChatChannel;
import com.accsaber.backend.service.player.DuplicateUserService;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ChatRelayService {

    private final ChatRelayRepository relayRepository;
    private final ChatService chatService;
    private final ChatBridge chatBridge;
    private final ClanChatChannel clanChatChannel;
    private final CampaignChatChannel campaignChatChannel;
    private final ChatRelayMapper mapper;
    private final DuplicateUserService duplicateUserService;

    @Transactional
    public ChatRelayResponse create(UUID applicationId, ChatRelayRequest request) {
        UUID chatId = chatId(request.clanId(), request.campaignId());
        ChatChannel channel = channel(request.clanId());
        Long playerId = chatBridge.linkedPlayer(request.discordId());
        if (playerId == null) {
            throw new ForbiddenException("Link this Discord account to AccSaber first");
        }
        channel.assertRelayAllowed(chatId, playerId);
        if (relayRepository.existsByApplicationIdAndExternalId(applicationId, request.externalId())) {
            throw new ConflictException("That channel already relays a chat");
        }
        return mapper.toResponses(List.of(relayRepository.save(ChatRelay.builder()
                .applicationId(applicationId)
                .clanId(request.clanId())
                .campaignId(request.campaignId())
                .enabledBy(playerId)
                .externalId(request.externalId())
                .label(request.label())
                .build()))).getFirst();
    }

    @Transactional(readOnly = true)
    public List<ChatRelayResponse> list(Object principal, UUID clanId, UUID campaignId) {
        if (principal instanceof UUID applicationId) {
            return mapper.toResponses(relayRepository.findByApplicationId(applicationId));
        }
        UUID chatId = chatId(clanId, campaignId);
        chatService.requireParticipant(channel(clanId), chatId, player(principal).getUserId());
        return mapper.toResponses(clanId != null ? relayRepository.findByClanId(chatId)
                : relayRepository.findByCampaignId(chatId));
    }

    @Transactional
    public void delete(Object principal, UUID relayId) {
        ChatRelay relay = relayRepository.require(relayId);
        if (principal instanceof UUID applicationId) {
            requireOwn(relay, applicationId);
        } else {
            ChatChannel channel = channel(relay.getClanId());
            channel.assertRelayAllowed(relay.chatId(), duplicateUserService
                    .resolvePrimaryUserId(player(principal).getUserId()));
        }
        relayRepository.delete(relay);
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public ChatMessageResponse post(UUID applicationId, UUID relayId, BridgedMessageRequest request) {
        ChatRelay relay = relayRepository.require(relayId);
        requireOwn(relay, applicationId);
        ChatChannel channel = channel(relay.getClanId());
        return chatService.relay(channel, relay.chatId(), chatBridge.toPost(applicationId, request,
                playerId -> ChatChannel.allows(() -> channel.assertParticipant(relay.chatId(), playerId))));
    }

    @Transactional
    public ChatMessageResponse edit(UUID applicationId, UUID relayId, UUID messageId, String content) {
        ChatRelay relay = relayRepository.require(relayId);
        requireOwn(relay, applicationId);
        return chatService.edit(channel(relay.getClanId()), relay.chatId(), messageId, applicationId, content);
    }

    private static void requireOwn(ChatRelay relay, UUID applicationId) {
        if (!relay.getApplicationId().equals(applicationId)) {
            throw new ResourceNotFoundException("ChatRelay", relay.getId());
        }
    }

    private static PlayerUserDetails player(Object principal) {
        if (principal instanceof PlayerUserDetails player) {
            return player;
        }
        throw new UnauthorizedException("Player authentication required");
    }

    private static UUID chatId(UUID clanId, UUID campaignId) {
        if ((clanId == null) == (campaignId == null)) {
            throw new ValidationException("clanId", "Give a clanId or a campaignId, not both");
        }
        return clanId != null ? clanId : campaignId;
    }

    private ChatChannel channel(UUID clanId) {
        return clanId != null ? clanChatChannel : campaignChatChannel;
    }

}
