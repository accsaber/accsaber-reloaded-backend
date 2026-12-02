package com.accsaber.backend.service.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.webhook.WebhookRequest;
import com.accsaber.backend.model.dto.response.webhook.WebhookResponse;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.application.ApplicationGrant;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookFormat;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.repository.webhook.WebhookDeliveryRepository;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;

class WebhookSubscriptionServiceTest {

    private static final UUID APP = UUID.randomUUID();
    private static final String URL = "https://bot.example.com/hook";

    private final WebhookSubscriptionRepository subscriptionRepository = mock(WebhookSubscriptionRepository.class);
    private final ApplicationGrantRepository grantRepository = mock(ApplicationGrantRepository.class);
    private final WebhookSender sender = mock(WebhookSender.class);
    private final ApplicationRepository applicationRepository = mock(ApplicationRepository.class);

    private static final String CLAN = UUID.randomUUID().toString();

    private WebhookSubscriptionService service;

    @BeforeEach
    void setUp() {
        service = new WebhookSubscriptionService(subscriptionRepository, mock(WebhookDeliveryRepository.class),
                applicationRepository, grantRepository,
                new WebhookSubscriptions(subscriptionRepository), sender,
                new WebhookMapper(mock(UserRepository.class),
                        mock(com.accsaber.backend.repository.clan.ClanRepository.class),
                        mock(com.accsaber.backend.service.clan.ClanCosmeticService.class),
                        mock(com.accsaber.backend.service.campaign.CampaignService.class),
                        mock(com.accsaber.backend.repository.map.MapDifficultyRepository.class),
                        mock(WebhookDeliveryRepository.class)));
        when(sender.ping(URL, WebhookFormat.json)).thenReturn(true);
        when(subscriptionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(grantRepository.findById(any())).thenReturn(Optional.empty());
    }

    private static WebhookRequest request(Set<WebhookEvent> events, WebhookTargetType type, String targetId,
            Long userId) {
        return new WebhookRequest(URL, null, events, type, targetId, userId);
    }

    @Test
    void anApplicationAddsAWebhookForItselfAndNotForAnotherApplication() {
        WebhookRequest request = request(EnumSet.of(WebhookEvent.SCORE_SUBMITTED), WebhookTargetType.player, "7",
                null);

        WebhookResponse created = service.create(APP, APP, request);

        assertThat(created.events()).containsExactly(WebhookEvent.SCORE_SUBMITTED);
        assertThat(created.target().type()).isEqualTo(WebhookTargetType.player);
        assertThatThrownBy(() -> service.create(UUID.randomUUID(), APP, request))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    void everyScoreOnTheSiteCannotBeSubscribedTo() {
        assertThatThrownBy(() -> service.create(APP, APP,
                request(EnumSet.of(WebhookEvent.SCORE_SUBMITTED), null, null, null)))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.create(APP, APP,
                request(EnumSet.of(WebhookEvent.CLAN_WAR_UPDATED), WebhookTargetType.map, CLAN, null)))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void aPrivateEventNeedsThePlayersGrantWithItsScope() {
        WebhookRequest chat = request(EnumSet.of(WebhookEvent.CLAN_CHAT_MESSAGE), WebhookTargetType.clan, CLAN, 7L);

        assertThatThrownBy(() -> service.create(APP, APP, chat)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> service.create(APP, APP,
                request(EnumSet.of(WebhookEvent.CLAN_CHAT_MESSAGE), WebhookTargetType.clan, CLAN, null)))
                .isInstanceOf(ValidationException.class);

        when(grantRepository.findById(any())).thenReturn(Optional.of(ApplicationGrant.builder()
                .scopes(EnumSet.of(ApplicationScope.CLANS_CHAT_READ)).build()));
        service.create(APP, APP, chat);

        verify(subscriptionRepository).save(any(WebhookSubscription.class));
    }

    @Test
    void relayingNotificationsToDiscordNeedsTheAdminGrantedScope() {
        WebhookRequest relay = request(EnumSet.of(WebhookEvent.NOTIFICATION_DISCORD), null, null, null);
        Application application = Application.builder().id(APP).build();
        when(applicationRepository.findById(APP)).thenReturn(Optional.of(application));

        assertThatThrownBy(() -> service.create(APP, APP, relay)).isInstanceOf(ForbiddenException.class);

        application.setScopes(EnumSet.of(ApplicationScope.NOTIFICATIONS_RELAY));
        assertThat(service.create(APP, APP, relay).grantedBy()).isNull();
    }

    @Test
    void aUrlThatDoesNotAnswerThePingIsNotSaved() {
        when(sender.ping(URL, WebhookFormat.json)).thenReturn(false);

        assertThatThrownBy(() -> service.create(APP, APP,
                request(EnumSet.of(WebhookEvent.MAP_STATUS_CHANGED), null, null, null)))
                .isInstanceOf(ValidationException.class);
        verify(subscriptionRepository, never()).save(any());
    }
}
