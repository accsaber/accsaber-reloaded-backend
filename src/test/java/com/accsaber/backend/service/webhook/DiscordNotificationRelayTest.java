package com.accsaber.backend.service.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.accsaber.backend.model.dto.response.notification.NotificationResponse;
import com.accsaber.backend.model.dto.response.webhook.DiscordNotificationResponse;
import com.accsaber.backend.model.entity.notification.NotificationType;
import com.accsaber.backend.model.entity.user.UserSettingKey;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.event.NotificationCreatedEvent;
import com.accsaber.backend.service.discord.DiscordLinkService;
import com.accsaber.backend.service.player.UserSettingsService;

class DiscordNotificationRelayTest {

    private final WebhookPublisher publisher = mock(WebhookPublisher.class);
    private final UserSettingsService settings = mock(UserSettingsService.class);
    private final DiscordLinkService links = mock(DiscordLinkService.class);
    private final DiscordNotificationRelay relay = new DiscordNotificationRelay(publisher, settings, links);

    private static NotificationCreatedEvent event(NotificationType type) {
        return new NotificationCreatedEvent(7L, NotificationResponse.builder().type(type).title("hi").build());
    }

    @Test
    @SuppressWarnings("unchecked")
    void onlyTheKindsAPlayerPickedReachTheirDiscordAccount() {
        when(publisher.wanted(WebhookEvent.NOTIFICATION_DISCORD, List.of())).thenReturn(true);
        when(settings.get(7L, UserSettingKey.NOTIFICATIONS_DISCORD, NotificationType[].class))
                .thenReturn(new NotificationType[] { NotificationType.map_followed });
        when(links.findDiscordId(7L)).thenReturn(Optional.of("111111"));

        relay.relay(event(NotificationType.market_sold));
        verify(publisher, never()).publish(any(), any(), any());

        relay.relay(event(NotificationType.map_followed));
        ArgumentCaptor<Supplier<Object>> payload = ArgumentCaptor.forClass(Supplier.class);
        verify(publisher).publish(eq(WebhookEvent.NOTIFICATION_DISCORD), eq(List.of()), payload.capture());
        assertThat(((DiscordNotificationResponse) payload.getValue().get()).discordId()).isEqualTo("111111");
    }
}
