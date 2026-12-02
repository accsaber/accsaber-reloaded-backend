package com.accsaber.backend.service.chat;

import java.util.List;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.TooManyRequestsException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.model.entity.chat.ChatMessage;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.event.ChatMessageEvent;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.chat.ChatMessageRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.util.Texts;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ChatService {

    private final ChatMessageRepository chatRepository;
    private final UserRepository userRepository;
    private final DuplicateUserService duplicateUserService;
    private final ChatRateLimitService chatRateLimitService;
    private final ApplicationRepository applicationRepository;
    private final ApplicationEventPublisher eventPublisher;

    public Long requireParticipant(ChatChannel channel, UUID channelId, Long playerId) {
        Long userId = duplicateUserService.resolvePrimaryUserId(playerId);
        channel.assertParticipant(channelId, userId);
        return userId;
    }

    public Long requireParticipant(ChatChannel channel, UUID channelId, PlayerUserDetails principal) {
        return requireAccess(channel, channelId, principal.getUserId(), principal.getApplicationId() != null);
    }

    private Long requireAccess(ChatChannel channel, UUID channelId, Long playerId, boolean application) {
        if (!application) {
            return requireParticipant(channel, channelId, playerId);
        }
        Long userId = duplicateUserService.resolvePrimaryUserId(playerId);
        channel.assertRelayAllowed(channelId, userId);
        return userId;
    }

    public Page<ChatMessageResponse> getMessages(ChatChannel channel, UUID channelId, PlayerUserDetails principal,
            Pageable pageable) {
        requireParticipant(channel, channelId, principal);
        return getTranscript(channel, channelId, pageable);
    }

    public Page<ChatMessageResponse> getTranscript(ChatChannel channel, UUID channelId, Pageable pageable) {
        return responses(channel, channel.findMessages(channelId, pageable));
    }

    public Page<ChatMessageResponse> responses(ChatChannel channel, Page<ChatMessage> page) {
        return new PageImpl<>(channel.toResponses(page.getContent()), page.getPageable(), page.getTotalElements());
    }

    @Transactional
    public ChatMessageResponse sendMessage(ChatChannel channel, UUID channelId, ChatPost post) {
        String senderName = Texts.trimToNull(post.senderName());
        if (senderName != null && post.applicationId() == null) {
            throw new ValidationException("senderName", "Only an application can post for another sender");
        }
        Long userId = requireAccess(channel, channelId, post.playerId(), post.applicationId() != null);
        if (!chatRateLimitService.tryAcquire(userId)) {
            throw new TooManyRequestsException("You're sending messages too quickly. Please slow down.");
        }
        return store(channel, channelId, userRepository.requireActive(userId), post);
    }

    @Transactional
    public ChatMessageResponse relay(ChatChannel channel, UUID channelId, ChatPost post) {
        if (post.applicationId() == null
                || (post.playerId() == null && Texts.trimToNull(post.senderName()) == null)) {
            throw new ValidationException("senderName", "A relayed message needs an application and a sender");
        }
        User author = post.playerId() == null ? null
                : userRepository.requireActive(duplicateUserService.resolvePrimaryUserId(post.playerId()));
        return store(channel, channelId, author, post);
    }

    private ChatMessageResponse store(ChatChannel channel, UUID channelId, User author, ChatPost post) {
        String content = post.content() == null ? "" : post.content().trim();
        ChatMessage message = channel.newMessage(channelId, author, content);
        if (post.applicationId() != null) {
            message.setApplication(applicationRepository.getReferenceById(post.applicationId()));
            message.setSenderName(Texts.trimToNull(post.senderName()));
            message.setSenderAvatarUrl(post.senderAvatarUrl());
            message.setAttachments(post.attachments() == null || post.attachments().isEmpty() ? null
                    : post.attachments());
        }
        return post(channel, channelId, message);
    }

    @Transactional
    public ChatMessageResponse post(ChatChannel channel, UUID channelId, ChatMessage message) {
        ChatMessageResponse response = channel.toResponses(List.of(chatRepository.save(message))).getFirst();
        channel.prune(channelId);
        channel.posted(message);
        publish(channel, channelId, response, false);
        return response;
    }

    @Transactional
    public ChatMessageResponse edit(ChatChannel channel, UUID channelId, UUID messageId, UUID applicationId,
            String content) {
        ChatMessage message = chatRepository.findById(messageId)
                .filter(found -> found.getApplication() != null
                        && found.getApplication().getId().equals(applicationId) && isIn(found, channelId))
                .orElseThrow(() -> new ResourceNotFoundException("ChatMessage", messageId));
        String text = content == null ? "" : content.trim();
        if (text.isEmpty() && message.getAttachments() == null) {
            throw new ValidationException("content", "A message needs text or a file");
        }
        message.setContent(text);
        ChatMessageResponse response = channel.toResponses(List.of(message)).getFirst();
        publish(channel, channelId, response, true);
        return response;
    }

    private static boolean isIn(ChatMessage message, UUID channelId) {
        return (message.getClan() != null && channelId.equals(message.getClan().getId()))
                || (message.getCampaign() != null && channelId.equals(message.getCampaign().getId()));
    }

    private void publish(ChatChannel channel, UUID channelId, ChatMessageResponse response, boolean edited) {
        eventPublisher.publishEvent(new ChatMessageEvent(channelId, response,
                json -> channel.broadcast(channelId, json), channel.webhookEvent(),
                userId -> ChatChannel.allows(() -> channel.assertRelayAllowed(channelId, userId)), edited));
    }
}
