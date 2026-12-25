package com.accsaber.backend.service.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.EnumSet;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.webhook.WebhookRequest;
import com.accsaber.backend.model.dto.response.webhook.WebhookResponse;
import com.accsaber.backend.model.dto.response.webhook.WebhookTargetResponse;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.application.ApplicationGrant;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookFormat;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;
import com.accsaber.backend.model.entity.webhook.WebhookTarget;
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
                        mock(WebhookDeliveryRepository.class)),
                new TransactionTemplate(mock(PlatformTransactionManager.class)));
        when(sender.ping(URL, WebhookFormat.json)).thenReturn(true);
        when(subscriptionRepository.save(any())).thenAnswer(call -> call.getArgument(0));
        when(grantRepository.findById(any())).thenReturn(Optional.empty());
    }

    private static WebhookRequest request(Set<WebhookEvent> events, WebhookTargetType type, String targetId,
            Long userId) {
        return request(events, type == null ? null : Set.of(new WebhookTarget(type, targetId)), userId);
    }

    private static WebhookRequest request(Set<WebhookEvent> events, Set<WebhookTarget> targets, Long userId) {
        return new WebhookRequest(URL, null, events, targets, userId);
    }

    @Test
    void anApplicationAddsAWebhookForItselfAndNotForAnotherApplication() {
        WebhookRequest request = request(EnumSet.of(WebhookEvent.SCORE_SUBMITTED), WebhookTargetType.player, "7",
                null);

        WebhookResponse created = service.create(APP, APP, request);

        assertThat(created.events()).containsExactly(WebhookEvent.SCORE_SUBMITTED);
        assertThat(created.targets().getFirst().type()).isEqualTo(WebhookTargetType.player);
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
    void everyEventAndEveryTargetInAMixNeedsAtLeastOneMatch() {
        Set<WebhookTarget> playerAndCampaign = Set.of(new WebhookTarget(WebhookTargetType.player, "7"),
                new WebhookTarget(WebhookTargetType.campaign, CLAN));

        assertThat(service.create(APP, APP, request(
                EnumSet.of(WebhookEvent.CRATE_OPENED, WebhookEvent.CAMPAIGN_COMPLETED), playerAndCampaign, null))
                .targets()).extracting(WebhookTargetResponse::id).containsExactly("7", CLAN);
        assertThatThrownBy(() -> service.create(APP, APP, request(
                EnumSet.of(WebhookEvent.CRATE_OPENED), playerAndCampaign, null)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("campaign");
        assertThatThrownBy(() -> service.create(APP, APP, request(
                EnumSet.of(WebhookEvent.CAMPAIGN_COMPLETED, WebhookEvent.MAP_VOTE_CAST), playerAndCampaign, null)))
                .isInstanceOf(ValidationException.class).hasMessageContaining("map.vote.cast");
    }

    @Test
    void anIdThatWouldNeverMatchAnEventIsRefused() {
        assertThatThrownBy(() -> service.create(APP, APP, request(EnumSet.of(WebhookEvent.CLAN_WAR_HIT),
                WebhookTargetType.clan, "ACC00000-0000-0000-0000-00000000000A", null)))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void notificationsCannotFollowAnotherPlayerNextToTheOneWhoAuthorized() {
        when(grantRepository.findById(any())).thenReturn(Optional.of(ApplicationGrant.builder()
                .scopes(EnumSet.of(ApplicationScope.NOTIFICATIONS_READ)).build()));

        assertThatThrownBy(() -> service.create(APP, APP, request(
                EnumSet.of(WebhookEvent.NOTIFICATION_CREATED),
                Set.of(new WebhookTarget(WebhookTargetType.player, "7"),
                        new WebhookTarget(WebhookTargetType.player, "8")), 7L)))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void theCapCountsTargetsAndAnEditOnlyCountsWhatItAdds() {
        WebhookSubscription stored = stored();
        when(subscriptionRepository.countSlots(APP)).thenReturn(200L);

        service.update(APP, APP, stored.getId(),
                request(EnumSet.of(WebhookEvent.SCORE_SUBMITTED), WebhookTargetType.player, "8", null));
        assertThat(stored.getTargets()).containsExactly(new WebhookTarget(WebhookTargetType.player, "8"));

        assertThatThrownBy(() -> service.update(APP, APP, stored.getId(), request(
                EnumSet.of(WebhookEvent.SCORE_SUBMITTED), Set.of(new WebhookTarget(WebhookTargetType.player, "8"),
                        new WebhookTarget(WebhookTargetType.player, "9")), null)))
                .isInstanceOf(ConflictException.class);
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

    private WebhookSubscription stored() {
        WebhookSubscription stored = WebhookSubscription.builder().id(UUID.randomUUID()).applicationId(APP).url(URL)
                .events(EnumSet.of(WebhookEvent.SCORE_SUBMITTED))
                .targets(new HashSet<>(Set.of(new WebhookTarget(WebhookTargetType.player, "7"))))
                .active(false).failureStreak(20).build();
        when(subscriptionRepository.findByIdAndApplicationId(stored.getId(), APP)).thenReturn(Optional.of(stored));
        when(subscriptionRepository.findByIdForUpdate(stored.getId())).thenReturn(Optional.of(stored));
        when(subscriptionRepository.requireOf(any(), any())).thenCallRealMethod();
        when(subscriptionRepository.requireForUpdate(any(), any())).thenCallRealMethod();
        return stored;
    }

    @Test
    void editingTheEventsAndTargetSkipsThePingAndKeepsTheRest() {
        WebhookSubscription stored = stored();

        WebhookResponse edited = service.update(APP, APP, stored.getId(),
                request(EnumSet.of(WebhookEvent.CLAN_WAR_HIT), WebhookTargetType.clan, CLAN, null));

        assertThat(edited.events()).containsExactly(WebhookEvent.CLAN_WAR_HIT);
        assertThat(stored.getTargets()).containsExactly(new WebhookTarget(WebhookTargetType.clan, CLAN));
        assertThat(stored.isActive()).isFalse();
        assertThat(stored.getFailureStreak()).isEqualTo(20);
        verify(sender, never()).ping(any(), any());
    }

    @Test
    void aNewUrlIsOnlyKeptAfterItAnswersThePing() {
        WebhookSubscription stored = stored();
        String moved = "https://bot.example.com/moved";
        WebhookRequest request = new WebhookRequest(moved, null, EnumSet.of(WebhookEvent.SCORE_SUBMITTED),
                Set.of(new WebhookTarget(WebhookTargetType.player, "7")), null);

        assertThatThrownBy(() -> service.update(APP, APP, stored.getId(), request))
                .isInstanceOf(ValidationException.class);
        assertThat(stored.getUrl()).isEqualTo(URL);

        when(sender.ping(moved, WebhookFormat.json)).thenReturn(true);
        service.update(APP, APP, stored.getId(), request);

        assertThat(stored.getUrl()).isEqualTo(moved);
        assertThat(stored.getFailureStreak()).isZero();
    }

    @Test
    void anEditCannotAddAPrivateEventWithoutTheGrant() {
        WebhookSubscription stored = stored();

        assertThatThrownBy(() -> service.update(APP, APP, stored.getId(),
                request(EnumSet.of(WebhookEvent.CLAN_CHAT_MESSAGE), WebhookTargetType.clan, CLAN, 7L)))
                .isInstanceOf(ForbiddenException.class);
        assertThat(stored.getEvents()).containsExactly(WebhookEvent.SCORE_SUBMITTED);
    }
}
