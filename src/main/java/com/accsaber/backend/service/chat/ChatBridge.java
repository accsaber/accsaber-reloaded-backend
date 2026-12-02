package com.accsaber.backend.service.chat;

import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import org.springframework.stereotype.Component;

import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.TooManyRequestsException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.chat.BridgedMessageRequest;
import com.accsaber.backend.model.entity.chat.ChatAttachment;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.discord.DiscordLinkService;
import com.accsaber.backend.service.media.AttachmentStore;
import com.accsaber.backend.service.media.MediaProcessingException;
import com.accsaber.backend.util.Texts;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class ChatBridge {

    private static final Set<String> DISCORD_HOSTS = Set.of("cdn.discordapp.com", "media.discordapp.net");

    private final DiscordLinkService discordLinkService;
    private final UserRepository userRepository;
    private final AttachmentStore attachmentStore;
    private final BridgedMessageRateLimitService rateLimitService;

    public ChatPost toPost(UUID applicationId, BridgedMessageRequest request, Predicate<Long> postsAsPlayer) {
        if (!rateLimitService.tryAcquire(Long.valueOf(request.discordId()))) {
            throw new TooManyRequestsException("This Discord account is sending messages too quickly");
        }
        List<ChatAttachment> sources = request.attachments() == null ? List.of() : request.attachments();
        if (Texts.blankToNull(request.content()) == null && sources.isEmpty()) {
            throw new ValidationException("content", "A message needs text or a file");
        }
        String avatar = Texts.blankToNull(request.senderAvatarUrl());
        if (avatar != null) {
            requireDiscordUrl("senderAvatarUrl", avatar);
        }
        sources.forEach(source -> requireDiscordUrl("attachments", source.url()));
        Long linked = linkedPlayer(request.discordId());
        Long playerId = linked != null && postsAsPlayer.test(linked) ? linked : null;
        return new ChatPost(playerId, request.content(), applicationId, playerId == null ? request.senderName() : null,
                playerId == null ? avatar : null, sources.stream().map(this::mirror).toList());
    }

    public Long linkedPlayer(String discordId) {
        Long playerId = discordLinkService.findUserId(discordId).orElse(null);
        if (playerId != null && userRepository.requireActive(playerId).isBanned()) {
            throw new ForbiddenException("This player is banned");
        }
        return playerId;
    }

    private ChatAttachment mirror(ChatAttachment source) {
        String name = Texts.blankToNull(source.name());
        if (name == null) {
            String path = URI.create(source.url()).getPath();
            name = path.substring(path.lastIndexOf('/') + 1);
        }
        return new ChatAttachment(mirroredUrl(source.url()), name, source.width(), source.height());
    }

    private String mirroredUrl(String url) {
        try {
            return attachmentStore.mirror(url);
        } catch (MediaProcessingException e) {
            log.warn("Could not mirror a bridged attachment, keeping the Discord link: {}", e.getMessage());
            return url;
        }
    }

    private static void requireDiscordUrl(String field, String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new ValidationException(field, "Not a valid URL");
        }
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null || !DISCORD_HOSTS.contains(uri.getHost())) {
            throw new ValidationException(field, "Only Discord CDN URLs are accepted");
        }
    }
}
