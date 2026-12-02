package com.accsaber.backend.service.webhook;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.dto.response.common.ApplicationRef;
import com.accsaber.backend.model.dto.response.webhook.ChatRelayMessage;
import com.accsaber.backend.model.entity.chat.ChatRelay;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.event.ChatMessageEvent;
import com.accsaber.backend.repository.chat.ChatRelayRepository;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class ChatRelayPublisher {

    private final WebhookPublisher publisher;
    private final ChatRelayRepository relayRepository;

    void publish(ChatMessageEvent event) {
        WebhookEvent type = event.webhookEvent();
        if (type == WebhookEvent.MAP_COMMENT_CREATED || !publisher.wanted(WebhookEvent.CHAT_RELAY_MESSAGE, List.of())) {
            return;
        }
        List<ChatRelay> relays = type == WebhookEvent.CLAN_CHAT_MESSAGE
                ? relayRepository.findByClanId(event.channelId())
                : relayRepository.findByCampaignId(event.channelId());
        ApplicationRef author = event.message().application();
        Map<UUID, List<String>> destinations = relays.stream()
                .filter(relay -> author == null || !author.id().equals(relay.getApplicationId()))
                .collect(Collectors.groupingBy(ChatRelay::getApplicationId,
                        Collectors.mapping(ChatRelay::getExternalId, Collectors.toList())));
        destinations.forEach((applicationId, externalIds) -> publisher.publish(WebhookEvent.CHAT_RELAY_MESSAGE,
                List.of(), () -> new ChatRelayMessage(externalIds, event.message()),
                match -> applicationId.equals(match.applicationId())));
    }
}
