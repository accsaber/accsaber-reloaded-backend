package com.accsaber.backend.model.dto.response;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.accsaber.backend.config.ComplexityRaterProperties;
import com.accsaber.backend.model.dto.request.map.ComplexityRaterSpec;
import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.MissionNoteTarget;
import com.accsaber.backend.model.dto.response.ModifierResponse;
import com.accsaber.backend.model.dto.response.admin.ComplexityComparisonResponse;
import com.accsaber.backend.config.PlainDoubleJackson2Module;
import com.accsaber.backend.config.PlainDoubleJacksonConfig;
import com.accsaber.backend.model.dto.response.application.AuthorizedApplicationResponse;
import com.accsaber.backend.model.dto.response.application.TokenResponse;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.dto.response.campaign.CampaignBarrierResponse;
import com.accsaber.backend.model.dto.response.campaign.CampaignDetailResponse;
import com.accsaber.backend.model.dto.response.campaign.CampaignDifficultyResponse;
import com.accsaber.backend.model.dto.response.campaign.CampaignItemAwardResponse;
import com.accsaber.backend.model.dto.response.campaign.CampaignLeaderboardEntry;
import com.accsaber.backend.model.dto.response.campaign.CampaignProgressBroadcast;
import com.accsaber.backend.model.dto.response.campaign.CampaignResponse;
import com.accsaber.backend.model.dto.response.campaign.CampaignTagResponse;
import com.accsaber.backend.model.dto.response.campaign.CampaignTextResponse;
import com.accsaber.backend.model.dto.response.clan.ClanMembershipResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarDetailResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarForecastResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarLastStandResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarHitResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarOrdersResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarParticipantResponse;
import com.accsaber.backend.model.entity.clan.war.ClanWarOrder;
import com.accsaber.backend.model.entity.clan.war.ClanWarTargeting;
import com.accsaber.backend.model.dto.response.clan.ClanWarResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarRewardsResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarStrikeMapResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarStrikePreviewResponse;
import com.accsaber.backend.model.dto.response.clan.ClanWarStrikeRulesResponse;
import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;
import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.dto.response.common.PlayerRef;
import com.accsaber.backend.model.dto.response.item.TradeResponse;
import com.accsaber.backend.model.dto.response.chat.ChatMessageResponse;
import com.accsaber.backend.model.dto.response.map.BatchResponse;
import com.accsaber.backend.model.dto.response.map.MapHubResponse;
import com.accsaber.backend.model.dto.response.map.MapPlaysResponse;
import com.accsaber.backend.model.dto.response.map.PublicMapDifficultyResponse;
import com.accsaber.backend.model.dto.response.milestone.MilestoneCompletedResponse;
import com.accsaber.backend.model.dto.response.milestone.MilestoneCompletionResponse;
import com.accsaber.backend.model.dto.response.milestone.MilestoneHolderResponse;
import com.accsaber.backend.model.dto.response.player.UserRelationResponse;
import com.accsaber.backend.model.dto.response.mission.MapOfTheDayResponse;
import com.accsaber.backend.model.dto.response.mission.MapOfTheDayScoreResponse;
import com.accsaber.backend.model.dto.response.score.CoachingResponse;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.model.dto.response.staff.PublicStaffUserResponse;
import com.accsaber.backend.model.dto.response.statistics.EventMissionLeaderboardResponse;
import com.accsaber.backend.model.dto.response.statistics.MapAvgApResponse;
import com.accsaber.backend.model.dto.response.statistics.MissionCompletorResponse;
import com.accsaber.backend.model.dto.response.statistics.UserMapImprovementsResponse;
import com.accsaber.backend.model.entity.campaign.CampaignBackgroundPlacement;
import com.accsaber.backend.model.entity.campaign.CampaignCompletionMode;
import com.accsaber.backend.model.entity.campaign.CampaignStatus;
import com.accsaber.backend.model.entity.campaign.CampaignVoteDirection;
import com.accsaber.backend.model.entity.campaign.UserCampaignStatus;
import com.accsaber.backend.model.entity.clan.war.ClanWarStatus;
import com.accsaber.backend.model.entity.clan.war.ClanWarTeam;
import com.accsaber.backend.model.entity.map.BatchStatus;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.model.entity.staff.StaffRole;
import com.accsaber.backend.service.mission.MissionMapper;
import com.accsaber.backend.util.pattern.ChartPattern;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import tools.jackson.databind.JsonNode;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import tools.jackson.databind.json.JsonMapper;

class ResponseJsonShapeTest {

    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID C = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    private static final Instant T1 = Instant.parse("2026-01-02T03:04:05Z");
    private static final Instant T2 = Instant.parse("2026-02-03T04:05:06Z");
    private static final PublicClanResponse CLAN = new PublicClanResponse(C, "slug", "Clan", "TAG", "#112233",
            "#445566", "#778899", "icon", "banner", List.of());
    private static final PlayerRef PLAYER = new PlayerRef("76561198000000001", "Player", "avatar", "cdnAvatar",
            "DE", CLAN, null);
    private static final MapDifficultyRef MAP = new MapDifficultyRef(A, B, "Song", "Sub", "Artist", "Mapper",
            "cover", "cdnCover", Difficulty.EXPERT_PLUS, C, "True Acc", "4e0e1", "Standard");

    private static JsonMapper mapper;

    @BeforeAll
    static void loadAppMapper() {
        AtomicReference<JsonMapper> ref = new AtomicReference<>();
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class))
                .withUserConfiguration(PlainDoubleJacksonConfig.class)
                .withPropertyValues("spring.jackson.default-property-inclusion=non_null")
                .run(ctx -> ref.set(ctx.getBean(JsonMapper.class)));
        mapper = ref.get();
    }

    @Test
    void playNestsItsMapAndLeavesOutWhatIsNotKnown() {
        JsonNode detail = json(new PlayDetailResponse(
                PlayResponse.builder().endedAt(T1).map(MAP).endType(PlayEndType.quit).leftCut(112.0)
                        .streak115(12)
                        .modifiers(List.of(ModifierResponse.builder().id(A).code("FS").build())).hasReplay(true)
                        .build(),
                List.of(new PlayDetailResponse.Cell(0, 1, 2, 8, 3, 1, 0, 200, 40, 90,
                        new PlayDetailResponse.Swing(-40.0123, 6.0, 300, 179.91, 12, 3000))),
                List.of(new PlayDetailResponse.CutCount(115, 3, 2, 4), new PlayDetailResponse.CutCount(114, 1, 0, null)),
                new PlayDetailResponse.Timeline(List.of(new PlayDetailResponse.Point(4, 0.98, 1.0, null)),
                        List.of(4.25), List.of(), List.of(), null,
                        List.of(new PlayDetailResponse.Pause(44.5, 3)))));

        assertThat(detail.get("play").get("map").get("songName").asString()).isEqualTo("Song");
        assertThat(detail.get("play").get("endType").asString()).isEqualTo("quit");
        assertThat(detail.get("play").get("leftCut").toString()).isEqualTo("112");
        assertThat(detail.get("play").has("accuracy")).isFalse();
        assertThat(detail.get("play").has("scoreNoMods")).isFalse();
        assertThat(detail.get("play").get("streak115").toString()).isEqualTo("12");
        assertThat(detail.get("play").has("wallHits")).isFalse();
        assertThat(detail.get("play").get("modifiers").get(0).get("code").asString()).isEqualTo("FS");
        assertThat(detail.get("play").get("hasReplay").asBoolean()).isTrue();
        assertThat(detail.get("cells").get(0).propertyNames()).containsExactlyInAnyOrder("hand", "x", "y",
                "direction", "hits", "misses", "badCuts", "pre", "center", "post", "swing");
        assertThat(detail.get("cells").get(0).get("swing").toString()).isEqualTo("{\"offset\":-40.0123,\"angle\":6,"
                + "\"preSwingAngle\":300,\"postSwingAngle\":179.91,\"timing\":12,\"speed\":3000}");
        assertThat(detail.get("play").has("leftOffset")).isFalse();
        assertThat(detail.get("cuts").toString()).isEqualTo("[{\"points\":115,\"left\":3,\"right\":2,\"streak\":4},"
                + "{\"points\":114,\"left\":1,\"right\":0}]");
        assertThat(detail.get("timeline").get("points").toString())
                .isEqualTo("[{\"second\":4,\"accuracy\":0.98,\"left\":1}]");
        assertThat(detail.get("timeline").get("pauses").toString()).isEqualTo("[{\"time\":44.5,\"duration\":3}]");

        assertThat(json(new PlayNoteResponse(8, 4.0, 1, 3, 2, 8, ScoreType.miss, null, null, null, null)).toString())
                .isEqualTo("{\"beat\":8,\"time\":4,\"hand\":1,\"x\":3,\"y\":2,\"direction\":8,\"type\":\"miss\"}");

        assertThat(json(new CoachingResponse(List.of("inner-crossover"), List.of(), List.of(
                new CoachingResponse.Finding("inner-crossover", CoachingResponse.Kind.problem, "INNER_CROSSOVER", null,
                "text", "advice", 0.21, 91.0,
                new CoachingResponse.Peers(93, 24, 6), List.of(4), List.of(new CoachingResponse.Clip(4, 61, 62.8)),
                null)))).toString())
                .isEqualTo("{\"top\":[\"inner-crossover\"],\"sections\":[],\"findings\":[{\"id\":\"inner-crossover\","
                        + "\"kind\":\"problem\",\"tip\":\"INNER_CROSSOVER\",\"text\":\"text\",\"try\":\"advice\","
                        + "\"cost\":0.21,\"accuracy\":91,\"peers\":{\"accuracy\":93,\"players\":24,\"beaten\":6},"
                        + "\"notes\":[4],\"worst\":[{\"note\":4,\"from\":61,\"to\":62.8}]}]}");

        JsonNode map = json(new MapPlaysResponse(5, 2, 1, 3, List.of(new MapPlaysResponse.Stop(44, null, 3))));
        assertThat(map.toString()).isEqualTo("{\"plays\":5,\"completed\":2,\"lastDay\":1,\"lastWeek\":3,"
                + "\"stops\":[{\"position\":44,\"plays\":3}]}");
    }

    @Test
    void applicationTokensUseOAuthFieldNamesAndScopesTheirWireNames() {
        JsonNode token = json(new TokenResponse("access", "Bearer", 3600, "refresh", "identify"));
        assertThat(token.propertyNames()).containsExactlyInAnyOrder("access_token", "token_type", "expires_in",
                "refresh_token", "scope");
        assertThat(token.get("expires_in").isIntegralNumber()).isTrue();

        JsonNode authorized = json(new AuthorizedApplicationResponse(null,
                java.util.EnumSet.of(ApplicationScope.CLANS_CHAT_READ), Instant.EPOCH));
        assertThat(authorized.get("scopes").get(0).asString()).isEqualTo("clans.chat.read");

        JsonNode application = json(new com.accsaber.backend.model.dto.response.application.ApplicationResponse(
                java.util.UUID.randomUUID(), "Bot", null, "https://cdn/application-icons/a.webp", null, true,
                java.util.List.of(),
                java.util.EnumSet.of(ApplicationScope.SUPPORTERS_MANAGE), false, Instant.EPOCH, "abuse",
                Instant.EPOCH));
        assertThat(application.get("scopes").get(0).asString()).isEqualTo("supporters.manage");
        assertThat(application.get("iconUrl").asString()).endsWith("a.webp");
        assertThat(application.get("suspensionReason").asString()).isEqualTo("abuse");
        assertThat(application.has("suspendedAt")).isTrue();

        JsonNode adminRow = json(new com.accsaber.backend.model.dto.response.application.AdminApplicationResponse(
                null, 3, 2));
        assertThat(adminRow.get("authorizedPlayers").asInt()).isEqualTo(3);
        assertThat(adminRow.get("webhooks").asInt()).isEqualTo(2);

        JsonNode webhook = json(new com.accsaber.backend.model.dto.response.webhook.WebhookResponse(
                java.util.UUID.randomUUID(), "https://bot.example.com/hook",
                com.accsaber.backend.model.entity.webhook.WebhookFormat.discord,
                java.util.EnumSet.of(com.accsaber.backend.model.entity.webhook.WebhookEvent.CLAN_WAR_HIT),
                List.of(new com.accsaber.backend.model.dto.response.webhook.WebhookTargetResponse(
                        com.accsaber.backend.model.entity.webhook.WebhookTargetType.player, "7", PLAYER, null, null,
                        null)),
                null, true, 0,
                List.of(com.accsaber.backend.model.dto.response.webhook.WebhookDeliveryState.delivered,
                        com.accsaber.backend.model.dto.response.webhook.WebhookDeliveryState.failed),
                Instant.EPOCH));
        assertThat(webhook.get("events").get(0).asString()).isEqualTo("clan.war.hit");
        assertThat(webhook.get("targets").get(0).get("type").asString()).isEqualTo("player");
        assertThat(webhook.get("targets").get(0).get("player").has("id")).isTrue();
        assertThat(webhook.get("targets").get(0).get("id").asString()).isEqualTo("7");
        assertThat(webhook.get("recentDeliveries").get(1).asString()).isEqualTo("failed");
        assertThat(webhook.get("format").asString()).isEqualTo("discord");
    }

    private static void assertSameJson(Object actual, Object legacy) {
        assertThat(mapper.readTree(mapper.writeValueAsString(actual)))
                .isEqualTo(mapper.readTree(mapper.writeValueAsString(legacy)));
    }

    private static JsonNode json(Object value) {
        return mapper.readTree(mapper.writeValueAsString(value));
    }

    private static void assertNestedPlayer(JsonNode json) {
        assertThat(json.get("player")).isEqualTo(json(PLAYER));
        assertThat(json.has("userId")).isFalse();
        assertThat(json.has("userName")).isFalse();
        assertThat(json.has("avatarUrl")).isFalse();
    }

    private static void assertNestedMap(JsonNode json) {
        assertThat(json.get("map")).isEqualTo(json(MAP));
        assertThat(json.get("map").get("id").asString()).isEqualTo(A.toString());
        assertThat(json.has("mapDifficultyId")).isFalse();
        assertThat(json.has("songName")).isFalse();
    }

    @Test
    void campaignDetailKeepsItsFlatShape() {
        PublicStaffUserResponse staff = PublicStaffUserResponse.builder().id(A).username("staff")
                .role(StaffRole.ADMIN).userId("1").avatarUrl("a").cdnAvatarUrl("c").active(true).build();
        CampaignBackgroundPlacement background = new CampaignBackgroundPlacement(100.0, 1.5, 2.0);
        List<CampaignTagResponse> tags = List.of(CampaignTagResponse.builder().id(A).name("tag").build());
        List<CampaignItemAwardResponse> items = List.of(CampaignItemAwardResponse.builder().itemId(A)
                .itemName("item").quantity(2).build());
        List<CampaignDifficultyResponse> difficulties = List.of(CampaignDifficultyResponse.builder().id(A).build());
        List<CampaignBarrierResponse> barriers = List.of(CampaignBarrierResponse.builder().id(B).build());
        List<CampaignTextResponse> texts = List.of(CampaignTextResponse.builder().id(C).content("hi").build());

        CampaignDetailResponse actual = CampaignDetailResponse.builder()
                .id(A).creatorId("1").creatorName("creator").creatorAlias("alias").name("name").slug("slug")
                .summary("summary").description("description").status(CampaignStatus.CURATED)
                .official(true).progressionAgnostic(true).completionMode(CampaignCompletionMode.TERMINAL)
                .legacy(true).completionXp(250.0).playlistExportEnabled(true).backgroundUrl("bg")
                .backgroundColor("#000").background(background).iconUrl("icon").difficultyCount(0)
                .totalUpvotes(3).totalDownvotes(1).voteScore(0.5).myVote(CampaignVoteDirection.UP)
                .tags(tags).completionItems(items).curatedAt(T1).curatedBy(staff).loved(true)
                .lovedAt(T2).lovedBy(staff).publishedAt(T1).createdAt(T2)
                .curatorNotes("notes").difficulties(difficulties).barriers(barriers).texts(texts).build();
        LegacyCampaignDetailResponse legacy = LegacyCampaignDetailResponse.builder()
                .id(A).creatorId("1").creatorName("creator").creatorAlias("alias").name("name").slug("slug")
                .summary("summary").description("description").status(CampaignStatus.CURATED).official(true)
                .progressionAgnostic(true).completionMode(CampaignCompletionMode.TERMINAL).legacy(true)
                .completionXp(250.0).curatorNotes("notes").playlistExportEnabled(true).backgroundUrl("bg")
                .backgroundColor("#000").background(background).iconUrl("icon").totalUpvotes(3).totalDownvotes(1)
                .voteScore(0.5).myVote(CampaignVoteDirection.UP).loved(true).lovedAt(T2).lovedBy(staff)
                .curatedAt(T1).curatedBy(staff).publishedAt(T1).createdAt(T2).tags(tags).difficulties(difficulties)
                .barriers(barriers).texts(texts).completionItems(items).build();

        assertSameJson(actual, legacy);
        assertThat(mapper.writeValueAsString(actual)).doesNotContain("difficultyCount");
    }

    @Test
    void campaignFavoriteOnlyShowsForASignedInViewer() {
        assertThat(json(CampaignResponse.builder().id(A).favorite(true).build()).get("favorite").asBoolean())
                .isTrue();
        assertThat(json(CampaignResponse.builder().id(A).build()).has("favorite")).isFalse();
    }

    @Test
    void complexityRaterCarriesTheBotEstimateSlopesAndThePayFairSettings() {
        ComplexityRaterProperties properties = new ComplexityRaterProperties();
        ComplexityRaterSpec.Coefficients line = new ComplexityRaterSpec.Coefficients();
        line.setIntercept(20.0);
        line.setMeanSlope(-10.0);
        properties.getCategories().put("tech_acc", line);

        JsonNode payload = json(ComplexityComparisonResponse.Rater.builder().version("v").rater(properties).build());
        JsonNode spec = payload.get("rater");

        assertThat(payload.get("version").asString()).isEqualTo("v");
        assertThat(payload.has("worstBands")).isFalse();
        assertThat(spec.has("version")).isFalse();
        assertThat(spec.has("boardCategories")).isFalse();
        assertThat(spec.get("payFair").get("minScores").asInt()).isEqualTo(50);
        assertThat(spec.get("payFair").get("fullScores").asInt()).isEqualTo(70);
        assertThat(spec.get("payFair").get("maxWeight").toString()).isEqualTo("0.6");
        assertThat(spec.get("payFair").has("maxNudge")).isFalse();
        assertThat(spec.get("categories").get("tech_acc").get("meanSlope").toString()).isEqualTo("-10");
        assertThat(spec.get("categories").get("tech_acc").has("outerSlope")).isTrue();
        assertThat(spec.get("categories").get("tech_acc").has("boardSlope")).isFalse();
    }

    @Test
    void campaignLeaderboardNestsThePlayer() {
        CampaignLeaderboardEntry entry = CampaignLeaderboardEntry.builder().rank(1).player(PLAYER).completedAt(T1)
                .averageAccuracy(0.98).averageAp(900.0).nodesCounted(4)
                .progressStatus(UserCampaignStatus.COMPLETED).completedNodes(4).totalNodes(5).build();

        assertNestedPlayer(json(entry));
    }

    @Test
    void warRewardsNestTheClanAndThePlayerWithPlainWholeNumbers() {
        JsonNode rewards = json(new ClanWarRewardsResponse(List.of(), 345.0, 1000.0,
                List.of(new ClanWarRewardsResponse.ClanReward(CLAN, 351.0, 1000.0, List.of())),
                List.of(new ClanWarRewardsResponse.PlayerReward(PLAYER, CLAN, 85.0, List.of()))));

        assertThat(rewards.get("clans").get(0).get("clan").get("tag").asString()).isEqualTo("TAG");
        assertThat(rewards.get("clans").get(0).get("clanXp").toString()).isEqualTo("351");
        assertThat(rewards.get("clans").get(0).get("standing").toString()).isEqualTo("1000");
        assertThat(rewards.get("players").get(0).get("player").get("id").isString()).isTrue();
        assertThat(rewards.get("players").get(0).get("xp").toString()).isEqualTo("85");
    }

    @Test
    void aRetreatingWarCarriesWhenItEndsAndAnOpenOneLeavesItOut() {
        JsonNode retreating = json(new ClanWarResponse(A, null, null, null, ClanWarStatus.active, null, null, null,
                null, null, null, T1, T2, T2, null));
        JsonNode open = json(new ClanWarResponse(A, null, null, null, ClanWarStatus.active, null, null, null,
                null, null, null, T1, null, null, null));

        assertThat(retreating.get("retreatAt").asString()).isEqualTo("2026-02-03T04:05:06Z");
        assertThat(retreating.get("wipedAt").asString()).isEqualTo("2026-02-03T04:05:06Z");
        assertThat(open.has("retreatAt")).isFalse();
        assertThat(open.has("wipedAt")).isFalse();
    }

    @Test
    void aLiveDifficultyKeepsItsFrozenShapeAndADeactivatedOneCarriesTheReason() {
        var live = PublicMapDifficultyResponse.builder().id(A).build();
        var rejected = PublicMapDifficultyResponse.builder().id(A)
                .deactivatedAt(T1).deactivationReason("Overmapped").importedBy(PLAYER).build();

        assertThat(json(live).has("deactivatedAt")).isFalse();
        assertThat(json(live).has("deactivationReason")).isFalse();
        assertThat(json(live).has("importedBy")).isFalse();
        assertThat(json(live).has("commentCount")).isFalse();
        assertThat(json(PublicMapDifficultyResponse.builder().id(A).commentCount(3).voteReasonCount(0).build())
                .toString()).contains("\"commentCount\":3", "\"voteReasonCount\":0");
        assertThat(json(rejected).get("deactivationReason").asString()).isEqualTo("Overmapped");
        assertThat(json(rejected).get("importedBy").get("id").asString()).isEqualTo("76561198000000001");
    }

    @Test
    void aCommentOnlyCarriesTheRankingTeamFlagWhenItIsSet() {
        JsonNode plain = json(new ChatMessageResponse(A, PLAYER, "hi", null, null, null, null, T1, null, null, null,
                null, null));
        JsonNode staff = json(new ChatMessageResponse(A, PLAYER, "hi", null, null, null, null, T1, true,
                new com.accsaber.backend.model.dto.response.common.ApplicationRef(A, "Bridge", "https://cdn/application-icons/a.webp"), "Steve",
                "https://cdn.discordapp.com/avatars/1/a.png",
                List.of(new com.accsaber.backend.model.entity.chat.ChatAttachment("https://cdn/chat/x.webp", "x.png", 800, 600))));

        assertThat(plain.has("rankingTeam")).isFalse();
        assertThat(staff.get("rankingTeam").asBoolean()).isTrue();
        assertThat(plain.has("application")).isFalse();
        assertThat(staff.get("application").get("name").asString()).isEqualTo("Bridge");
        assertThat(staff.get("application").get("iconUrl").asString()).endsWith("a.webp");
        assertThat(staff.get("senderName").asString()).isEqualTo("Steve");
        assertThat(staff.get("senderAvatarUrl").asString()).startsWith("https://cdn.discordapp.com/");
        assertThat(staff.get("attachments").get(0).get("url").asString()).isEqualTo("https://cdn/chat/x.webp");
        assertThat(staff.get("attachments").get(0).get("width").asInt()).isEqualTo(800);
    }

    @Test
    void theHubPageNestsItsCommentsInTheSamePageShapeTheCommentsRouteGives() {
        var comments = new PageImpl<>(
                List.of(new ChatMessageResponse(A, PLAYER, "hi", null, null, null, null, T1, null, null, null, null, null)),
                PageRequest.of(0, 50), 1);
        JsonNode hub = json(new MapHubResponse<>(PublicMapDifficultyResponse.builder().id(A).build(), null,
                comments, null));

        assertThat(hub.get("comments")).isEqualTo(json(comments));
        assertThat(hub.get("difficulty").get("id").asString()).isEqualTo(A.toString());
        assertThat(hub.has("subscribed")).isFalse();
    }

    @Test
    void aWarForecastCarriesEachTeamsWorth() {
        JsonNode forecast = json(new ClanWarForecastResponse(new java.util.EnumMap<>(
                java.util.Map.of(ClanWarTeam.attack, 1.0, ClanWarTeam.defend, 1.6))));

        assertThat(forecast.toString()).isEqualTo("{\"worth\":{\"attack\":1,\"defend\":1.6}}");
    }

    @Test
    void warDetailCarriesEachTeamsLastStandAndReviveSpeed() {
        JsonNode detail = json(new ClanWarDetailResponse(null, List.of(), List.of(), null,
                java.util.Map.of(ClanWarTeam.attack, new ClanWarLastStandResponse(1.0, 1.0, 1.0),
                        ClanWarTeam.defend, new ClanWarLastStandResponse(0.75, 2.25, 2.0))));

        assertThat(detail.get("lastStand").get("attack").toString())
                .isEqualTo("{\"damage\":1,\"reviveSpeed\":1,\"worth\":1}");
        assertThat(detail.get("lastStand").get("defend").get("worth").toString()).isEqualTo("2");
        assertThat(detail.get("lastStand").get("defend").get("reviveSpeed").toString()).isEqualTo("2.25");
    }

    @Test
    void warHitNestsTheMapRefAndThePlayers() {
        JsonNode hit = json(new ClanWarHitResponse(A, PLAYER, PLAYER, 0, MAP, false, false, 12.0, 88.0, false, 0.0,
                null, T1));

        assertNestedMap(hit);
        assertThat(hit.has("difficulty")).isFalse();
        assertThat(hit.get("damage").toString()).isEqualTo("12");
    }

    @Test
    void warParticipantNestsTheStrikePreviewWithPlainWholeNumbers() {
        ClanWarParticipantResponse row = new ClanWarParticipantResponse(PLAYER, A, null,
                new ClanWarOrdersResponse(ClanWarTargeting.follow, ClanWarOrder.halt, null), 80.0,
                new ClanWarStrikePreviewResponse(30.0, 3, 0, 0, 40.0, 80.0, 2.0, 0.5, 12.5, 10.0,
                        new ClanWarStrikeMapResponse(null, true, 0.75)), 1.0, 100.0, 0, 0, 1.25, 42.0, T2, T2,
                0.0, T1, null);

        JsonNode preview = json(row).get("strikePreview");
        assertThat(json(row).get("orders").get("order").asString()).isEqualTo("halt");
        assertThat(json(row).get("clanId").asString()).isEqualTo(A.toString());
        assertThat(json(row).has("clan")).isFalse();
        assertThat(json(row).get("bounty").toString()).isEqualTo("1.25");
        assertThat(json(row).get("breakStanding").toString()).isEqualTo("42");
        assertThat(json(row).get("reviveAt").asString()).isEqualTo(json(row).get("brokenAt").asString());

        assertNestedPlayer(json(row));
        assertThat(preview.get("damage").toString()).isEqualTo("30");
        assertThat(preview.get("hitsToBreak").asInt()).isEqualTo(3);
        assertThat(preview.get("disparity").toString()).isEqualTo("2");
        assertThat(preview.get("onMap").has("targetScore")).isFalse();
        assertThat(preview.get("onMap").has("hitUsed")).isFalse();
        assertThat(preview.get("onMap").get("repeatMap").asBoolean()).isTrue();
        assertThat(preview.get("onMap").get("mapPenalty").toString()).isEqualTo("0.75");
        assertThat(preview.get("lastStand").toString()).isEqualTo("0.5");
        assertThat(json(row).get("brokenAt").isString()).isTrue();
        JsonNode rules = json(new ClanWarStrikeRulesResponse(100.0, 15.0, 1.5, 1.0, 8.0, 0.3, 1.0, 1.05, 0.4,
                0.75, 0.5, 0.5, 0.5, 168, 48));
        assertThat(rules.get("guard").toString()).isEqualTo("100");
        assertThat(rules.get("brokenDurationHours").asInt()).isEqualTo(168);
        assertThat(rules.get("wipeDurationHours").asInt()).isEqualTo(48);
        assertThat(rules.get("mapBreakFloor").toString()).isEqualTo("0.5");
    }

    @Test
    void campaignProgressSocketNestsThePlayerWithoutNulls() throws Exception {
        ObjectMapper socketMapper = PlainDoubleJackson2Module.mapper()
                .setDefaultPropertyInclusion(JsonInclude.Include.NON_NULL);
        PlayerRef noClan = new PlayerRef("76561198000000001", "Player", null, "cdn", "DE", null, null);
        var frame = socketMapper.readTree(socketMapper.writeValueAsString(
                new CampaignProgressBroadcast("node_completed", noClan, null, null, T1)));

        assertThat(frame.get("player").get("id").isTextual()).isTrue();
        assertThat(frame.get("player").get("id").asText()).isEqualTo("76561198000000001");
        assertThat(frame.get("player").get("name").asText()).isEqualTo("Player");
        assertThat(frame.get("player").has("clan")).isFalse();
        assertThat(frame.get("player").has("membership")).isFalse();
        assertThat(frame.has("userId")).isFalse();
    }

    @Test
    void aChatRelayNestsItsApplicationAndWhoEnabledIt() {
        JsonNode relay = json(new com.accsaber.backend.model.dto.response.chat.ChatRelayResponse(A,
                new com.accsaber.backend.model.dto.response.common.ApplicationRef(A, "Arbot", null), PLAYER,
                new com.accsaber.backend.model.dto.response.clan.PublicClanResponse(A, "owls", "Owls", "OWL", null,
                        null, null, null, null, List.of()),
                null, "900", "Owls #chat", T1));

        assertThat(relay.get("application").get("name").asString()).isEqualTo("Arbot");
        assertThat(relay.get("enabledBy").has("id")).isTrue();
        assertThat(relay.get("label").asString()).isEqualTo("Owls #chat");
        assertThat(relay.get("clan").get("name").asString()).isEqualTo("Owls");
        assertThat(relay.has("clanId")).isFalse();
    }

    @Test
    void bridgeWebhookPayloadsNestTheCommentAndTheNotification() throws Exception {
        ObjectMapper socketMapper = PlainDoubleJackson2Module.mapper();
        var comment = new ChatMessageResponse(A, null, "hi", null, null, null, null, T1, null, null, "Steve",
                null, List.of(new com.accsaber.backend.model.entity.chat.ChatAttachment("https://cdn/chat/k/map.zip", "map.zip", null, null)));
        var relayed = new com.accsaber.backend.model.dto.response.webhook.DiscordNotificationResponse("111111",
                com.accsaber.backend.model.dto.response.notification.NotificationResponse.builder().title("hi")
                        .build());

        var commentJson = socketMapper.readTree(socketMapper.writeValueAsString(
                new com.accsaber.backend.model.dto.response.webhook.MapCommentResponse(null, comment)));
        var relayedJson = socketMapper.readTree(socketMapper.writeValueAsString(relayed));

        assertThat(commentJson.get("comment").get("senderName").asText()).isEqualTo("Steve");
        assertThat(commentJson.get("comment").get("attachments").get(0).get("url").asText()).endsWith("map.zip");
        assertThat(relayedJson.get("discordId").asText()).isEqualTo("111111");

        var voteJson = socketMapper.readTree(socketMapper.writeValueAsString(
                new com.accsaber.backend.model.dto.response.webhook.MapVoteCastResponse(MAP,
                        com.accsaber.backend.model.entity.map.VoteType.UPVOTE, "Clean", false, 2)));
        var statusJson = socketMapper.readTree(socketMapper.writeValueAsString(
                new com.accsaber.backend.model.dto.response.webhook.MapStatusChangeResponse(MAP,
                        com.accsaber.backend.model.entity.map.MapDifficultyStatus.QUEUE, true, "Too hard")));

        assertThat(voteJson.fieldNames()).toIterable().containsExactlyInAnyOrder("map", "vote", "reason",
                "updated", "rating");
        assertThat(voteJson.get("rating").isIntegralNumber()).isTrue();
        assertThat(voteJson.get("vote").asText()).isEqualTo("UPVOTE");
        assertThat(statusJson.get("reason").asText()).isEqualTo("Too hard");

        var clanMissionJson = socketMapper.readTree(socketMapper.writeValueAsString(
                new com.accsaber.backend.model.dto.response.clan.ClanMissionCompletedResponse(null,
                        com.accsaber.backend.model.dto.response.mission.MissionResponse.builder().name("Score").build(),
                        List.of(com.accsaber.backend.model.dto.response.mission.MissionContributorResponse.builder()
                                .rank(1).contribution(12).build()))));

        assertThat(clanMissionJson.get("mission").get("name").asText()).isEqualTo("Score");

        var memberJson = socketMapper.readTree(socketMapper.writeValueAsString(
                new com.accsaber.backend.model.dto.response.clan.ClanMemberChangeResponse(null, null)));
        var levelJson = socketMapper.readTree(socketMapper.writeValueAsString(
                new com.accsaber.backend.model.dto.response.clan.ClanLeveledUpResponse(null, 5, null)));

        assertThat(memberJson.has("player")).isTrue();
        assertThat(levelJson.get("level").isIntegralNumber()).isTrue();
        assertThat(clanMissionJson.get("contributors").get(0).get("contribution").isIntegralNumber()).isTrue();
        assertThat(relayedJson.get("notification").get("title").asText()).isEqualTo("hi");
    }

    @Test
    void milestoneSocketNestsThePlayerAndKeepsItsNulls() throws Exception {
        ObjectMapper socketMapper = PlainDoubleJackson2Module.mapper();
        var frame = socketMapper.readTree(socketMapper.writeValueAsString(MilestoneCompletedResponse.builder()
                .player(PLAYER).completedAt(T1).build()));

        assertThat(frame.get("player").get("id").isTextual()).isTrue();
        assertThat(frame.get("player").get("id").asText()).isEqualTo("76561198000000001");
        assertThat(frame.get("player").get("clan").get("tag").asText()).isEqualTo("TAG");
        assertThat(frame.get("player").get("membership").isNull()).isTrue();
        assertThat(frame.has("userId")).isFalse();
        assertThat(frame.has("userName")).isFalse();
        assertThat(frame.has("milestones")).isFalse();
    }

    @Test
    void milestoneSocketCarriesTheIconGroupAndQuerySpec() throws Exception {
        ObjectMapper socketMapper = PlainDoubleJackson2Module.mapper();
        var spec = new com.accsaber.backend.model.dto.MilestoneQuerySpec(
                new com.accsaber.backend.model.dto.MilestoneQuerySpec.SelectSpec("MAX", "ap"), "scores", List.of());
        var frame = socketMapper.readTree(socketMapper.writeValueAsString(MilestoneCompletedResponse.builder()
                .player(PLAYER).completedAt(T1)
                .milestones(List.of(MilestoneCompletedResponse.CompletedMilestone.builder()
                        .iconGroup("STREAK").querySpec(spec).build()))
                .build()));

        var milestone = frame.get("milestones").get(0);
        assertThat(milestone.get("iconGroup").asText()).isEqualTo("STREAK");
        assertThat(milestone.get("querySpec").get("select").get("column").asText()).isEqualTo("ap");
    }

    @Test
    void statisticsBoardsNestThePlayer() {
        assertNestedPlayer(json(MissionCompletorResponse.builder().player(PLAYER).missionsCompleted(4)
                .missionXp(120.0).build()));
        assertNestedPlayer(json(EventMissionLeaderboardResponse.builder().rank(2).player(PLAYER).completions(5)
                .xpEarned(500).itemsAwarded(1).lastCompletedAt(T1).build()));
        assertThat(json(PLAYER).get("id").asString()).isEqualTo("76561198000000001");
        assertThat(json(PLAYER).has("membership")).isFalse();
    }

    @Test
    void noteMissionsSendTheirNumbersOnBothMappers() throws Exception {
        MissionTemplate template = MissionTemplate.builder().type(MissionType.NOTE_GROUP_ACC_ON_MAP)
                .pool(MissionPool.daily).build();
        var response = MissionMapper.from(UserMission.builder().id(UUID.randomUUID()).template(template)
                .pool(MissionPool.daily).status(MissionStatus.active)
                .noteTarget(MissionNoteTarget.builder().to(300).pattern(ChartPattern.INNER_CROSSOVER).average(111.25)
                        .pbAverage(110.5).build())
                .build());

        String expected = "{\"from\":0,\"to\":300,\"pattern\":\"INNER_CROSSOVER\",\"average\":111.25,"
                + "\"pbAverage\":110.5}";
        assertThat(json(response).get("noteTarget").toString()).isEqualTo(expected);
        ObjectMapper socketMapper = PlainDoubleJackson2Module.mapper();
        assertThat(socketMapper.readTree(socketMapper.writeValueAsString(response)).get("noteTarget").toString())
                .isEqualTo(expected);
    }

    @Test
    void rankedWindowMissionsSendBothDatesToThePlugin() {
        Instant until = T1.plusSeconds(60);
        MissionTemplate template = MissionTemplate.builder().type(MissionType.PB_RANKED_BEFORE_N)
                .pool(MissionPool.event)
                .eventTargets(EventMissionTargets.builder().count(5).rankedAfter(T1).rankedBefore(until).build())
                .build();
        JsonNode mission = json(MissionMapper.from(UserMission.builder().id(UUID.randomUUID()).template(template)
                .pool(MissionPool.event).status(MissionStatus.active).targetRankedBefore(until).build()));

        assertThat(mission.get("targetRankedAfter").asString()).isEqualTo(T1.toString());
        assertThat(mission.get("targetRankedBefore").asString()).isEqualTo(until.toString());
    }

    @Test
    void clanMembershipSaysWhetherTheMemberIsInWars() {
        JsonNode membership = json(new ClanMembershipResponse(null, T1, T1, true, T1, 0.5, 40.0, 12.0, 3, 1, false));

        assertThat(membership.get("warParticipation").isBoolean()).isTrue();
        assertThat(membership.get("warParticipation").asBoolean()).isFalse();
    }

    @Test
    void statisticsBoardsNestTheMap() {
        JsonNode average = json(MapAvgApResponse.builder().map(MAP).averageWeightedAp(812.5).scoreCount(30)
                .latestScoreId(A).latestScoreTimeSet(T1).build());
        assertNestedMap(average);
        assertThat(average.get("averageWeightedAp").asDouble()).isEqualTo(812.5);

        JsonNode both = json(UserMapImprovementsResponse.builder().player(PLAYER).map(MAP).improvementCount(6)
                .latestScoreId(A).latestScoreTimeSet(T1).build());
        assertNestedPlayer(both);
        assertNestedMap(both);
        assertThat(both.get("map").get("difficulty").asString()).isEqualTo("EXPERT_PLUS");
    }

    @Test
    void milestoneHolderNestsThePlayer() {
        JsonNode holder = json(new MilestoneHolderResponse(PLAYER, T1));

        assertNestedPlayer(holder);
        assertThat(holder.get("completedAt").asString()).isEqualTo("2026-01-02T03:04:05Z");
    }

    @Test
    void mapOfTheDayNestsTheMapAndLeavesOutWhatItDoesNotKnow() {
        JsonNode scheduled = json(new MapOfTheDayResponse(LocalDate.of(2026, 1, 2), null, null, null, 50, 10,
                1000, null, null));
        assertThat(scheduled.get("day").asString()).isEqualTo("2026-01-02");
        assertThat(scheduled.get("baseXp").asInt()).isEqualTo(50);
        assertThat(scheduled.get("xpPerPlayer").asInt()).isEqualTo(10);
        assertThat(scheduled.has("finished")).isFalse();

        JsonNode entry = json(new MapOfTheDayScoreResponse(1, PLAYER, A, 950_000, 0.95, T1));
        assertNestedPlayer(entry);
        assertThat(entry.get("accuracy").asDouble()).isEqualTo(0.95);
    }

    @Test
    void discordLinkNestsThePlayer() {
        JsonNode link = json(DiscordLinkResponse.builder().discordId("123").player(PLAYER).createdAt(T1).build());

        assertThat(link.get("player")).isEqualTo(json(PLAYER));
        assertThat(link.get("userId").asString()).isEqualTo(PLAYER.id());
        assertThat(link.get("discordId").asString()).isEqualTo("123");
        assertThat(link.has("playerName")).isFalse();
    }

    @Test
    void milestoneCompletionNestsTheMap() {
        JsonNode completion = json(MilestoneCompletionResponse.builder().milestoneId(A).score(1000).maxScore(1100)
                .map(MAP).build());

        assertNestedMap(completion);
        assertThat(completion.has("coverUrl")).isFalse();
        assertThat(completion.get("maxScore").asInt()).isEqualTo(1100);
    }

    @Test
    void tradeNestsBothPlayersWithoutFlatIds() {
        JsonNode trade = json(TradeResponse.builder().fromUser(PLAYER).toUser(PLAYER).build());

        assertThat(trade.get("fromUser").get("id").isString()).isTrue();
        assertThat(trade.get("toUser").get("id").asString()).isEqualTo("76561198000000001");
        assertThat(trade.has("fromUserId")).isFalse();
        assertThat(trade.has("toUserId")).isFalse();
    }

    @Test
    void relationSendsUserIdsAsStrings() {
        var json = mapper.readTree(mapper.writeValueAsString(
                com.accsaber.backend.model.dto.response.player.PluginUserRelationResponse.builder().user(PLAYER)
                        .target(PLAYER).userId(76561198000000001L).targetUserId(76561198000000002L).build()));

        assertThat(json.get("userId").isString()).isTrue();
        assertThat(json.get("userId").asString()).isEqualTo("76561198000000001");
        assertThat(json.get("targetUserId").asString()).isEqualTo("76561198000000002");
        assertThat(json.get("user").has("id")).isTrue();
        assertThat(json.get("target").has("name")).isTrue();
    }

    @Test
    void publicBatchKeepsItsShape() {
        List<PublicMapDifficultyResponse> difficulties = List.of(PublicMapDifficultyResponse.builder().id(A)
                .songName("Song").difficulty(Difficulty.EXPERT_PLUS).complexity(7.0).build());
        BatchResponse<PublicMapDifficultyResponse> actual = BatchResponse.<PublicMapDifficultyResponse>builder()
                .id(A).name("name").description("description").status(BatchStatus.RELEASED)
                .difficulties(difficulties).releasedAt(T1).createdAt(T2).updatedAt(T1).build();
        LegacyPublicBatchResponse legacy = new LegacyPublicBatchResponse(A, "name", "description",
                BatchStatus.RELEASED, difficulties, T1, T2, T1);

        assertSameJson(actual, legacy);
    }

    @Getter
    @Builder
    static class LegacyCampaignDetailResponse {
        private UUID id;
        private String creatorId;
        private String creatorName;
        private String creatorAlias;
        private String name;
        private String slug;
        private String summary;
        private String description;
        private CampaignStatus status;
        private boolean official;
        private boolean progressionAgnostic;
        private CampaignCompletionMode completionMode;
        private boolean legacy;
        private Double completionXp;
        private String curatorNotes;
        private boolean playlistExportEnabled;
        private String backgroundUrl;
        private String backgroundColor;
        private CampaignBackgroundPlacement background;
        private String iconUrl;
        private int totalUpvotes;
        private int totalDownvotes;
        private double voteScore;
        private CampaignVoteDirection myVote;
        private boolean loved;
        private Instant lovedAt;
        private PublicStaffUserResponse lovedBy;
        private Instant curatedAt;
        private PublicStaffUserResponse curatedBy;
        private Instant publishedAt;
        private Instant createdAt;
        private List<CampaignTagResponse> tags;
        private List<CampaignDifficultyResponse> difficulties;
        private List<CampaignBarrierResponse> barriers;
        private List<CampaignTextResponse> texts;
        private List<CampaignItemAwardResponse> completionItems;
    }

    @Getter
    @AllArgsConstructor
    static class LegacyPublicBatchResponse {
        private final UUID id;
        private final String name;
        private final String description;
        private final BatchStatus status;
        private final List<PublicMapDifficultyResponse> difficulties;
        private final Instant releasedAt;
        private final Instant createdAt;
        private final Instant updatedAt;
    }
}
