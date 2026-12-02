package com.accsaber.backend.model.event;

import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;

import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;

public record ChatMessageEvent(UUID channelId, ChatMessageResponse message, Consumer<String> sink,
        WebhookEvent webhookEvent, Predicate<Long> participant, boolean edited) {
}
