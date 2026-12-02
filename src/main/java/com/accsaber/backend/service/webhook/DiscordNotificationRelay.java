package com.accsaber.backend.service.webhook;

import java.util.Arrays;
import java.util.List;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.dto.response.webhook.DiscordNotificationResponse;
import com.accsaber.backend.model.entity.notification.NotificationType;
import com.accsaber.backend.model.entity.user.UserSettingKey;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.event.NotificationCreatedEvent;
import com.accsaber.backend.service.discord.DiscordLinkService;
import com.accsaber.backend.service.player.UserSettingsService;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class DiscordNotificationRelay {

    private final WebhookPublisher publisher;
    private final UserSettingsService userSettingsService;
    private final DiscordLinkService discordLinkService;

    void relay(NotificationCreatedEvent event) {
        NotificationType type = event.notification().getType();
        if (type == NotificationType.server || !publisher.wanted(WebhookEvent.NOTIFICATION_DISCORD, List.of())) {
            return;
        }
        NotificationType[] chosen = userSettingsService.get(event.userId(), UserSettingKey.NOTIFICATIONS_DISCORD,
                NotificationType[].class);
        if (chosen == null || !Arrays.asList(chosen).contains(type)) {
            return;
        }
        discordLinkService.findDiscordId(event.userId())
                .ifPresent(discordId -> publisher.publish(WebhookEvent.NOTIFICATION_DISCORD, List.of(),
                        () -> new DiscordNotificationResponse(discordId, event.notification())));
    }
}
