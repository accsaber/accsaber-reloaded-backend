package com.accsaber.backend.model.dto.response.webhook;

import com.accsaber.backend.model.dto.response.notification.NotificationResponse;

public record DiscordNotificationResponse(String discordId, NotificationResponse notification) {
}
