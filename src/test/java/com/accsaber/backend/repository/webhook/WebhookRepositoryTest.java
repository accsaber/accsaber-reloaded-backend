package com.accsaber.backend.repository.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.application.ApplicationGrant;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.webhook.WebhookDelivery;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookFormat;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;
import com.accsaber.backend.model.entity.webhook.WebhookTarget;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;

import jakarta.persistence.EntityManager;

class WebhookRepositoryTest extends PostgresQueryTest {

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private WebhookSubscriptionRepository subscriptionRepository;
    @Autowired
    private WebhookDeliveryRepository deliveryRepository;
    @Autowired
    private ApplicationGrantRepository grantRepository;

    private Application application;
    private WebhookSubscription open;
    private WebhookSubscription consented;

    @BeforeEach
    void seed() {
        User player = User.builder().id(1L).name("Player").country("ES").build();
        entityManager.persist(player);
        application = Application.builder().owner(player).name("Bot").build();
        entityManager.persist(application);
        entityManager.persist(ApplicationGrant.builder().application(application).user(player)
                .scopes(EnumSet.of(ApplicationScope.CLANS_CHAT_READ)).build());
        open = subscription(null, WebhookTargetType.player, "1", WebhookEvent.SCORE_SUBMITTED);
        consented = subscription(1L, WebhookTargetType.clan, UUID.randomUUID().toString(),
                WebhookEvent.CLAN_CHAT_MESSAGE);
        entityManager.flush();
        entityManager.clear();
    }

    private WebhookSubscription subscription(Long userId, WebhookTargetType type, String targetId,
            WebhookEvent event) {
        WebhookSubscription subscription = WebhookSubscription.builder().applicationId(application.getId())
                .userId(userId).url("https://bot.example.com/hook").events(EnumSet.of(event))
                .targets(new HashSet<>(Set.of(new WebhookTarget(type, targetId)))).build();
        entityManager.persist(subscription);
        return subscription;
    }

    private WebhookDelivery delivery(Instant nextAttemptAt, Instant deliveredAt) {
        WebhookDelivery delivery = WebhookDelivery.builder().subscriptionId(open.getId())
                .eventType("score.submitted").payload("{\"accuracy\":0.98}").nextAttemptAt(nextAttemptAt)
                .deliveredAt(deliveredAt).build();
        entityManager.persist(delivery);
        return delivery;
    }

    @Test
    void aDueDeliveryIsClaimedOnceAndLeasedAwayFromTheNextSweep() {
        WebhookDelivery due = delivery(Instant.now().minusSeconds(5), null);
        delivery(Instant.now().plusSeconds(600), null);
        delivery(null, Instant.now());
        entityManager.flush();
        entityManager.clear();

        List<WebhookDelivery> claimed = deliveryRepository.claimDue(10, 120);

        assertThat(claimed).extracting(WebhookDelivery::getId).containsExactly(due.getId());
        assertThat(claimed.getFirst().getAttempts()).isEqualTo(1);
        assertThat(claimed.getFirst().getPayload()).contains("\"accuracy\"").contains("0.98");
        entityManager.clear();
        assertThat(deliveryRepository.claimDue(10, 120)).isEmpty();
    }

    @Test
    void recentStatesComeBackPerWebhookAndStopAtTheLimit() {
        delivery(null, Instant.now());
        delivery(null, null);
        delivery(Instant.now().plusSeconds(60), null);
        entityManager.flush();
        entityManager.clear();
        List<UUID> both = List.of(open.getId(), consented.getId());

        List<Object[]> states = deliveryRepository.findRecentStates(both, 50);

        assertThat(states).allSatisfy(row -> assertThat(row[0]).isEqualTo(open.getId()));
        assertThat(states).extracting(row -> row[1]).containsExactlyInAnyOrder("delivered", "failed", "pending");
        assertThat(deliveryRepository.findRecentStates(both, 2)).hasSize(2);
    }

    @Test
    void eventsReadBackFromJsonbAndOnlyActiveSubscriptionsAreIndexed() {
        assertThat(subscriptionRepository.findByActiveTrue()).hasSize(2);
        assertThat(subscriptionRepository.requireOf(consented.getId(), application.getId()).getEvents())
                .containsExactly(WebhookEvent.CLAN_CHAT_MESSAGE);
    }

    @Test
    void editedTargetsAreReplacedAndEachOneTakesASlotWhileSiteWideTakesOne() {
        WebhookTarget kept = new WebhookTarget(WebhookTargetType.player, "1");
        WebhookTarget added = new WebhookTarget(WebhookTargetType.map, UUID.randomUUID().toString());
        subscriptionRepository.requireForUpdate(open.getId(), application.getId()).getTargets().add(added);
        subscriptionRepository.requireForUpdate(consented.getId(), application.getId()).getTargets().clear();
        entityManager.flush();
        entityManager.clear();

        assertThat(subscriptionRepository.countSlots(application.getId())).isEqualTo(3);
        assertThat(subscriptionRepository.findByActiveTrue()).hasSize(2)
                .filteredOn(found -> found.getId().equals(open.getId())).first()
                .satisfies(found -> assertThat(found.getTargets()).containsExactlyInAnyOrder(kept, added));
    }

    @Test
    void anEditedUrlAndFormatAreWrittenAndAnotherApplicationCannotLockTheRow() {
        WebhookSubscription locked = subscriptionRepository.requireForUpdate(open.getId(), application.getId());
        locked.setUrl("https://bot.example.com/moved");
        locked.setFormat(WebhookFormat.discord);
        entityManager.flush();
        entityManager.clear();

        WebhookSubscription edited = subscriptionRepository.requireOf(open.getId(), application.getId());
        assertThat(edited.getUrl()).isEqualTo("https://bot.example.com/moved");
        assertThat(edited.getFormat()).isEqualTo(WebhookFormat.discord);
        assertThatThrownBy(() -> subscriptionRepository.requireForUpdate(open.getId(), UUID.randomUUID()))
                .isInstanceOf(ResourceNotFoundException.class);
    }

    @Test
    void revokingTheGrantDeletesTheWebhooksThatNeededItAndKeepsTheOthers() {
        delivery(Instant.now(), null);
        entityManager.flush();

        grantRepository.deleteGrant(application.getId(), 1L);
        entityManager.clear();

        assertThat(subscriptionRepository.findAll()).extracting(WebhookSubscription::getId)
                .containsExactly(open.getId());
        assertThat(deliveryRepository.count()).isEqualTo(1);
    }

    @Test
    void finishedDeliveriesArePurgedAndPendingOnesStay() {
        delivery(null, Instant.now().minusSeconds(60));
        delivery(null, null);
        delivery(Instant.now(), null);
        entityManager.flush();

        assertThat(deliveryRepository.cancelPending(open.getId())).isEqualTo(1);
        assertThat(deliveryRepository.deleteFinished(Instant.now(), Instant.now().plusSeconds(60))).isEqualTo(3);
        assertThat(subscriptionRepository.resetFailureStreak(open.getId())).isZero();
        assertThat(subscriptionRepository.deleteByApplication(application.getId())).isEqualTo(2);
    }
}
