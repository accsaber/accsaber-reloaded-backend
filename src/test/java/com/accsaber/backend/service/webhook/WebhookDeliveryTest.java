package com.accsaber.backend.service.webhook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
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
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
import com.accsaber.backend.model.entity.webhook.WebhookFormat;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;
import com.accsaber.backend.model.entity.webhook.WebhookTarget;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.webhook.WebhookDeliveryRepository;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;
import com.accsaber.backend.service.notification.NotificationService;
import com.accsaber.backend.util.PublicAddresses;

import reactor.core.publisher.Mono;

class WebhookDeliveryTest {

    private static final String JWT_SECRET = Base64.getEncoder().encodeToString(new byte[32]);

    private final WebhookSubscriptionRepository subscriptionRepository = mock(WebhookSubscriptionRepository.class);
    private final WebhookDeliveryRepository deliveryRepository = mock(WebhookDeliveryRepository.class);
    private final WebhookSubscriptions subscriptions = new WebhookSubscriptions(subscriptionRepository);

    private static WebhookSubscription subscription(Long userId, WebhookTargetType type, String targetId,
            WebhookEvent... events) {
        return WebhookSubscription.builder().id(UUID.randomUUID()).applicationId(UUID.randomUUID()).userId(userId)
                .url("https://example.com/hook").events(EnumSet.copyOf(List.of(events)))
                .targets(Set.of(new WebhookTarget(type, targetId))).build();
    }

    @Nested
    class Signing {

        @Test
        void theKeyIsTheSameAfterARestartAndItsSignaturesVerify() throws Exception {
            WebhookSigner signer = new WebhookSigner(JWT_SECRET);
            String message = "1700000000.https://a.example.com/hook.{\"a\":1}";

            assertThat(new WebhookSigner(JWT_SECRET).publicKey()).isEqualTo(signer.publicKey());
            assertThat(verifies(signer, message, HexFormat.of().parseHex(signer.sign(message)))).isTrue();
        }

        @Test
        void aDeliveryOnlyVerifiesAtTheUrlItWasSentTo() throws Exception {
            WebhookSigner signer = new WebhookSigner(JWT_SECRET);
            WebhookClient client = mock(WebhookClient.class);
            when(client.post(any(), any(), any()))
                    .thenReturn(Mono.just(new WebhookClient.Result(204, null)));
            WebhookSender sender = new WebhookSender(null, client, signer, new DiscordMessages(List.of("accsaber.com")));
            String url = "https://a.example.com/hook";

            sender.ping(url, WebhookFormat.json);

            @SuppressWarnings("unchecked")
            ArgumentCaptor<Map<String, String>> headers = ArgumentCaptor.forClass(Map.class);
            ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
            verify(client).post(eq(url), headers.capture(), body.capture());
            String prefix = headers.getValue().get("X-AccSaber-Timestamp") + ".";
            byte[] signature = HexFormat.of().parseHex(headers.getValue().get("X-AccSaber-Signature"));
            assertThat(verifies(signer, prefix + url + "." + body.getValue(), signature)).isTrue();
            assertThat(verifies(signer, prefix + "https://b.example.com/hook." + body.getValue(), signature))
                    .isFalse();
            assertThat(verifies(signer, prefix + body.getValue(), signature)).isFalse();
        }

        private static boolean verifies(WebhookSigner signer, String message, byte[] signature) throws Exception {
            byte[] x509 = HexFormat.of().parseHex("302a300506032b6570032100" + signer.publicKey());
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(x509)));
            verifier.update(message.getBytes(StandardCharsets.UTF_8));
            return verifier.verify(signature);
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

                assertThat(new WebhookClient(true).post(url, Map.of(), "{}").block().status())
                        .isEqualTo(204);
                assertThat(new WebhookClient(false).post(url, Map.of(), "{}").block().status()).isNull();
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
                    () -> Map.of("accuracy", 0.98));

            @SuppressWarnings("unchecked")
            ArgumentCaptor<List<WebhookDelivery>> saved = ArgumentCaptor.forClass(List.class);
            verify(deliveryRepository).saveAll(saved.capture());
            assertThat(saved.getValue()).hasSize(1);
            assertThat(saved.getValue().getFirst().getSubscriptionId()).isEqualTo(player.getId());
            assertThat(saved.getValue().getFirst().getPayload()).isEqualTo("{\"accuracy\":0.98}");
        }

        @Test
        void aScoreMatchingTwoTargetsGoesOutOnceAndAnEventIgnoresTargetsItDoesNotWorkWith() {
            WebhookSubscription mixed = subscription(null, WebhookTargetType.player, "7",
                    WebhookEvent.SCORE_SUBMITTED, WebhookEvent.CRATE_OPENED);
            mixed.setTargets(Set.of(new WebhookTarget(WebhookTargetType.player, "7"),
                    new WebhookTarget(WebhookTargetType.clan, "c1"), new WebhookTarget(WebhookTargetType.map, "m1")));
            when(subscriptionRepository.findByActiveTrue()).thenReturn(List.of(mixed));

            assertThat(subscriptions.match(WebhookEvent.SCORE_SUBMITTED, List.of("player:7", "clan:c1", "map:m1")))
                    .hasSize(1);
            assertThat(subscriptions.match(WebhookEvent.SCORE_SUBMITTED, List.of("player:8", "map:m1"))).hasSize(1);
            assertThat(subscriptions.match(WebhookEvent.CRATE_OPENED, List.of("map:m1"))).isEmpty();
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

        private final DiscordMessages messages = new DiscordMessages(List.of("accsaber.com"));

        private String body(String eventType, Object payload) throws Exception {
            return messages.body(eventType, com.accsaber.backend.config.PlainDoubleJackson2Module.mapper()
                    .writeValueAsString(payload));
        }

        @Test
        void aChatLineNamesTheBridgedSenderAndCanNeverPingAnyone() {
            String body = messages.body("clan.chat.message",
                    "{\"author\":{\"name\":\"Owner\"},\"senderName\":\"Steve\",\"content\":\"@everyone gg\"}");

            assertThat(body).contains("\"content\":\"**Steve**: @everyone gg\"")
                    .contains("\"allowed_mentions\":{\"parse\":[]}");
        }

        @Test
        void aLeaveNamesThePlayerAndALevelUpListsWhatItUnlocked() {
            String left = messages.body("clan.member.left", "{\"clan\":{\"slug\":\"owls\",\"name\":\"Owls\"},"
                    + "\"player\":{\"id\":\"7\",\"name\":\"Tiku\"}}");
            String leveled = messages.body("clan.leveled.up", "{\"clan\":{\"slug\":\"owls\",\"name\":\"Owls\"},"
                    + "\"level\":5,\"unlocks\":{\"capacities\":{\"member_slots\":2},\"arenas\":[\"category_turf\"],"
                    + "\"rulesets\":[],\"cosmetics\":[{\"name\":\"Rampart\"}]}}");

            assertThat(left).contains("[**Tiku**](https://accsaber.com/players/7) left "
                    + "[**Owls**](https://accsaber.com/clans/owls)");
            assertThat(leveled).contains("reached level **5**")
                    .contains("{\"name\":\"Unlocked\",\"value\":\"+2 member slots, category turf, Rampart\"");
        }

        @Test
        void aClanMissionNamesTheClanAndItsTopContributors() {
            String body = messages.body("clan.mission.completed", "{\"clan\":{\"slug\":\"owls\",\"name\":\"Owls\"},"
                    + "\"mission\":{\"name\":\"Score 40 times\",\"clanXpReward\":600},"
                    + "\"contributors\":[{\"player\":{\"id\":\"7\",\"name\":\"Tiku\"}}]}");

            assertThat(body).contains("[**Owls**](https://accsaber.com/clans/owls) completed the clan mission "
                    + "**Score 40 times**")
                    .contains("{\"name\":\"Top contributors\",\"value\":\"[**Tiku**](https://accsaber.com/players/7)\"")
                    .contains("{\"name\":\"Clan XP\",\"value\":\"600\"");
        }

        @Test
        void aVoteNeverNamesWhoCastItAndCarriesItsReason() {
            String body = messages.body("map.vote.cast", "{\"map\":{\"id\":\"" + UUID.randomUUID()
                    + "\",\"songName\":\"Reality Check\",\"difficulty\":\"HARD\"},\"vote\":\"DOWNVOTE\","
                    + "\"reason\":\"Too *hard*\",\"updated\":false,\"rating\":-2}");

            assertThat(body).contains("A new **downvote** vote on ")
                    .contains("{\"name\":\"Reason\",\"value\":\"Too \\\\*hard\\\\*\"")
                    .contains("{\"name\":\"Current rating\",\"value\":\"-2\"");
        }

        @Test
        void aScoreLinksThePlayerAndTheMapAndShowsItsNumbers() throws Exception {
            UUID mapId = UUID.randomUUID();
            String body = body("score.submitted", com.accsaber.backend.model.dto.response.score.ScoreResponse
                    .builder().userId("7").userName("Ti_ku").mapId(mapId).songName("Reality Check")
                    .difficulty(com.accsaber.backend.model.entity.map.Difficulty.EXPERT_PLUS).accuracy(0.9812)
                    .ap(612.5).rank(3).misses(1).badCuts(1).mapAuthor("Mapper").cdnCoverUrl("https://cdn/c.png")
                    .build());

            assertThat(body).contains("[**Ti\\\\_ku**](https://accsaber.com/players/7) set **98.12%** on "
                    + "[**Reality Check**](https://accsaber.com/maps/" + mapId + ") (Expert+)")
                    .contains("{\"name\":\"AP\",\"value\":\"612.50\"")
                    .contains("{\"name\":\"Rank\",\"value\":\"#3\"")
                    .contains("{\"name\":\"Misses\",\"value\":\"2\"")
                    .contains("\"thumbnail\":{\"url\":\"https://cdn/c.png\"}");
        }

        @Test
        void aWarNamesBothLeadClansFromTheRealPayload() throws Exception {
            var red = new com.accsaber.backend.model.dto.response.clan.PublicClanResponse(UUID.randomUUID(), "red",
                    "Red", "RED", null, null, null, null, null, null);
            var blue = new com.accsaber.backend.model.dto.response.clan.PublicClanResponse(UUID.randomUUID(), "blue",
                    "Blue", "BLU", null, null, null, null, null, null);
            UUID warId = UUID.randomUUID();
            var war = new com.accsaber.backend.model.dto.response.clan.ClanWarResponse(warId, null, null, null,
                    null, null, null,
                    new com.accsaber.backend.model.dto.response.clan.ClanWarTeamResponse(red, 40, 40, List.of()),
                    new com.accsaber.backend.model.dto.response.clan.ClanWarTeamResponse(blue, 55.5, 55.5,
                            List.of()),
                    null, null, Instant.ofEpochSecond(1800000000), null, null, null);

            assertThat(body("clan.war.declared", war))
                    .contains("[**Red**](https://accsaber.com/clans/red) declared [war](https://accsaber.com/clans/wars/"
                            + warId + ") on [**Blue**](https://accsaber.com/clans/blue)")
                    .contains("\"value\":\"40 vs 55.50\"")
                    .contains("<t:1800000000:R>");
        }

        @Test
        void anUnknownShapeStillSendsSomething() {
            assertThat(messages.body("ping", "{}")).contains("AccSaber webhook connected.");
            assertThat(messages.body("something.new", "not json")).contains("\"content\":\"something.new\"");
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
