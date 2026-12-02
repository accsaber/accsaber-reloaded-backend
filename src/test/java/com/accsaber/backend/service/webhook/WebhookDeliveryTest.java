package com.accsaber.backend.service.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.accsaber.backend.client.WebhookClient;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.webhook.WebhookDelivery;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.webhook.WebhookDeliveryRepository;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;
import com.accsaber.backend.service.notification.NotificationService;
import com.accsaber.backend.util.PublicAddresses;

class WebhookDeliveryTest {

    private static final String JWT_SECRET = Base64.getEncoder().encodeToString(new byte[32]);

    private final WebhookSubscriptionRepository subscriptionRepository = mock(WebhookSubscriptionRepository.class);
    private final WebhookDeliveryRepository deliveryRepository = mock(WebhookDeliveryRepository.class);
    private final WebhookSubscriptions subscriptions = new WebhookSubscriptions(subscriptionRepository);

    private static WebhookSubscription subscription(Long userId, WebhookTargetType type, String targetId,
            WebhookEvent... events) {
        return WebhookSubscription.builder().id(UUID.randomUUID()).applicationId(UUID.randomUUID()).userId(userId)
                .url("https://example.com/hook").events(EnumSet.copyOf(List.of(events))).targetType(type)
                .targetId(targetId).build();
    }

    @Nested
    class Signing {

        @Test
        void theKeyIsTheSameAfterARestartAndItsSignaturesVerify() throws Exception {
            WebhookSigner signer = new WebhookSigner(JWT_SECRET);
            byte[] x509 = HexFormat.of().parseHex("302a300506032b6570032100" + signer.publicKey());
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(x509)));
            verifier.update("1700000000.{\"a\":1}".getBytes(StandardCharsets.UTF_8));

            assertThat(new WebhookSigner(JWT_SECRET).publicKey()).isEqualTo(signer.publicKey());
            assertThat(verifier.verify(HexFormat.of().parseHex(signer.sign("1700000000.{\"a\":1}")))).isTrue();
        }
    }

    @Nested
    class Targets {

        @Test
        void privateAndSpecialAddressesAreNeverPublic() throws Exception {
            for (String address : List.of("127.0.0.1", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.169.254",
                    "100.64.0.1", "0.0.0.0", "::1", "fc00::1", "fe80::1", "64:ff9b::a00:1", "240.0.0.1")) {
                assertThat(PublicAddresses.isPublic(InetAddress.getByName(address))).as(address).isFalse();
            }
            assertThat(PublicAddresses.isPublic(InetAddress.getByName("93.184.216.34"))).isTrue();
            assertThat(PublicAddresses.isPublic(InetAddress.getByName("2606:4700::1111"))).isTrue();
        }

        @Test
        void aNameThatResolvesToThisMachineIsNeverConnectedTo() throws Exception {
            com.sun.net.httpserver.HttpServer server = com.sun.net.httpserver.HttpServer
                    .create(new java.net.InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            server.createContext("/", exchange -> {
                exchange.sendResponseHeaders(204, -1);
                exchange.close();
            });
            server.start();
            try {
                String url = "http://localhost:" + server.getAddress().getPort() + "/hook";

                assertThat(new WebhookClient(true).post(url, java.util.Map.of(), "{}").block().status())
                        .isEqualTo(204);
                assertThat(new WebhookClient(false).post(url, java.util.Map.of(), "{}").block().status()).isNull();
            } finally {
                server.stop(0);
            }
        }

        @Test
        void onlyHttpsUrlsWithADomainNameAreAccepted() {
            WebhookClient client = new WebhookClient(false);

            assertThat(client.rejection("https://bot.example.com/hooks/accsaber")).isNull();
            assertThat(client.rejection("http://bot.example.com/hook")).isNotNull();
            assertThat(client.rejection("https://127.0.0.1/hook")).isNotNull();
            assertThat(client.rejection("https://[::1]/hook")).isNotNull();
            assertThat(client.rejection("https://user:pass@bot.example.com/hook")).isNotNull();
            assertThat(new WebhookClient(true).rejection("http://localhost:3000/hook")).isNull();
        }
    }

    @Nested
    class Publishing {

        private final WebhookPublisher publisher = new WebhookPublisher(subscriptions, deliveryRepository);

        @Test
        void aDeliveryIsQueuedOncePerSubscriptionThatMatchesTheEventAndTarget() {
            WebhookSubscription player = subscription(null, WebhookTargetType.player, "7",
                    WebhookEvent.SCORE_SUBMITTED, WebhookEvent.CLAN_WAR_HIT);
            WebhookSubscription otherPlayer = subscription(null, WebhookTargetType.player, "8",
                    WebhookEvent.SCORE_SUBMITTED);
            WebhookSubscription otherEvent = subscription(null, WebhookTargetType.player, "7",
                    WebhookEvent.MILESTONE_COMPLETED);
            when(subscriptionRepository.findByActiveTrue()).thenReturn(List.of(player, otherPlayer, otherEvent));

            publisher.publish(WebhookEvent.SCORE_SUBMITTED, List.of("player:7", "map:abc"),
                    () -> java.util.Map.of("accuracy", 0.98));

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<WebhookDelivery>> saved = ArgumentCaptor.forClass(List.class);
            verify(deliveryRepository).saveAll(saved.capture());
            assertThat(saved.getValue()).hasSize(1);
            assertThat(saved.getValue().getFirst().getSubscriptionId()).isEqualTo(player.getId());
            assertThat(saved.getValue().getFirst().getPayload()).isEqualTo("{\"accuracy\":0.98}");
        }

        @Test
        void nothingIsBuiltOrWrittenWhenNobodySubscribed() {
            when(subscriptionRepository.findByActiveTrue()).thenReturn(List.of());
            AtomicBoolean built = new AtomicBoolean();

            publisher.publish(WebhookEvent.SCORE_SUBMITTED, List.of("player:7"), () -> {
                built.set(true);
                return "x";
            });

            assertThat(built).isFalse();
            verify(deliveryRepository, never()).saveAll(anyList());
        }

        @Test
        void aPrivateEventOnlyReachesAPlayerWhoMayStillSeeIt() {
            WebhookSubscription member = subscription(7L, WebhookTargetType.clan, "c1",
                    WebhookEvent.CLAN_CHAT_MESSAGE);
            WebhookSubscription left = subscription(8L, WebhookTargetType.clan, "c1",
                    WebhookEvent.CLAN_CHAT_MESSAGE);
            when(subscriptionRepository.findByActiveTrue()).thenReturn(List.of(member, left));

            publisher.publish(WebhookEvent.CLAN_CHAT_MESSAGE, List.of("clan:c1"), () -> "hi",
                    match -> match.userId() == 7L);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<WebhookDelivery>> saved = ArgumentCaptor.forClass(List.class);
            verify(deliveryRepository).saveAll(saved.capture());
            assertThat(saved.getValue()).extracting(WebhookDelivery::getSubscriptionId)
                    .containsExactly(member.getId());
        }
    }

    @Nested
    class Discord {

        @Test
        void aChatLineNamesTheBridgedSenderAndCanNeverPingAnyone() {
            String body = DiscordMessages.body("clan.chat.message",
                    "{\"author\":{\"name\":\"Owner\"},\"senderName\":\"Steve\",\"content\":\"@everyone gg\"}");

            assertThat(body).contains("\"content\":\"**Steve**: @everyone gg\"")
                    .contains("\"allowed_mentions\":{\"parse\":[]}");
        }

        @Test
        void aScoreReadsAsOneLineAndAnUnknownShapeStillSendsSomething() {
            assertThat(DiscordMessages.body("score.submitted",
                    "{\"userName\":\"Tiku\",\"songName\":\"Reality Check\",\"difficulty\":\"EXPERT_PLUS\","
                            + "\"accuracy\":0.9812,\"ap\":612.5}"))
                    .contains("**Tiku** set 98.12% on **Reality Check** (EXPERT_PLUS) for 612.50 AP");
            assertThat(DiscordMessages.body("ping", "{}")).contains("AccSaber webhook connected.");
            assertThat(DiscordMessages.body("something.new", "not json")).contains("something.new");
        }
    }

    @Nested
    class Completing {

        private final ApplicationRepository applicationRepository = mock(ApplicationRepository.class);
        private final NotificationService notificationService = mock(NotificationService.class);
        private final WebhookDeliveryService service = new WebhookDeliveryService(deliveryRepository,
                subscriptionRepository, applicationRepository, subscriptions, notificationService);

        @Test
        void retriesBackOffAndStopAfterTheLastOne() {
            WebhookClient.Result failed = new WebhookClient.Result(500, null);
            WebhookClient.Result throttled = new WebhookClient.Result(429, Duration.ofMinutes(10));
            Instant now = Instant.now();

            assertThat(WebhookDeliveryService.nextAttempt(1, failed)).isBetween(now.plusSeconds(55),
                    now.plusSeconds(65));
            assertThat(WebhookDeliveryService.nextAttempt(1, throttled)).isAfter(now.plusSeconds(590));
            assertThat(WebhookDeliveryService.nextAttempt(5, failed)).isAfter(now.plus(Duration.ofHours(5)));
            assertThat(WebhookDeliveryService.nextAttempt(6, failed)).isNull();
            assertThat(WebhookDeliveryService.nextAttempt(1, new WebhookClient.Result(410, null))).isNull();
        }

        @Test
        void aGoneUrlTurnsTheWebhookOffAndTellsTheOwner() {
            WebhookSubscription subscription = subscription(null, WebhookTargetType.player, "7",
                    WebhookEvent.SCORE_SUBMITTED);
            WebhookDelivery delivery = WebhookDelivery.builder().id(UUID.randomUUID())
                    .subscriptionId(subscription.getId()).attempts(1).nextAttemptAt(Instant.now()).build();
            when(deliveryRepository.findById(delivery.getId())).thenReturn(Optional.of(delivery));
            when(subscriptionRepository.findByIdForUpdate(subscription.getId()))
                    .thenReturn(Optional.of(subscription));
            when(applicationRepository.findById(subscription.getApplicationId())).thenReturn(Optional.of(
                    Application.builder().name("Bot").owner(User.builder().id(1L).name("Owner").build()).build()));

            service.complete(delivery.getId(), new WebhookClient.Result(410, null));

            assertThat(subscription.isActive()).isFalse();
            assertThat(delivery.getNextAttemptAt()).isNull();
            verify(deliveryRepository).cancelPending(subscription.getId());
            verify(notificationService).notify(any(), any(), any(), any(), any());
        }

        @Test
        void aSuccessClearsTheFailureStreak() {
            WebhookDelivery delivery = WebhookDelivery.builder().id(UUID.randomUUID())
                    .subscriptionId(UUID.randomUUID()).attempts(2).nextAttemptAt(Instant.now()).build();
            when(deliveryRepository.findById(delivery.getId())).thenReturn(Optional.of(delivery));

            service.complete(delivery.getId(), new WebhookClient.Result(204, null));

            assertThat(delivery.getDeliveredAt()).isNotNull();
            assertThat(delivery.getNextAttemptAt()).isNull();
            verify(subscriptionRepository).resetFailureStreak(delivery.getSubscriptionId());
        }
    }
}
