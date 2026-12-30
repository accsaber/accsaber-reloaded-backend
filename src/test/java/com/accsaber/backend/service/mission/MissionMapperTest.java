package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.MissionNoteTarget;
import com.accsaber.backend.model.dto.response.mission.MissionResponse;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.mission.Event;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionStatus;
import com.accsaber.backend.model.entity.mission.MissionContribution;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.util.pattern.ChartPattern;

class MissionMapperTest {

    @Test
    void aPerMemberParentCountsMembersNotTheGoalEachMemberHas() {
        MissionTemplate template = MissionTemplate.builder().type(MissionType.SCORES_N).pool(MissionPool.clan)
                .description("Set {count} new scores this week.").build();
        UserMission parent = UserMission.builder().id(UUID.randomUUID()).template(template).pool(MissionPool.clan)
                .status(MissionStatus.active).targetCount(2).build();
        UserMission child = UserMission.builder().id(UUID.randomUUID()).template(template).pool(MissionPool.clan)
                .status(MissionStatus.active).targetCount(4).parentMission(parent).build();

        assertThat(MissionMapper.from(parent).getDescription()).isEqualTo("2 members clear their own goal this week.");
        assertThat(MissionMapper.from(parent).getPerMember()).isTrue();
        assertThat(MissionMapper.from(child).getDescription()).isEqualTo("Set 4 new scores this week.");
        assertThat(MissionMapper.from(child).getPerMember()).isNull();
    }

    @Test
    void apGainOverallExposesFractionalApAndMirrorsIntoTheCountPairThePluginReads() {
        UserMission mission = mission(MissionType.AP_GAIN_OVERALL);
        mission.setProgressAp(2.4321);
        mission.setTargetAp(5.0);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getProgressValue()).isEqualByComparingTo(2.43);
        assertThat(response.getTargetValue()).isEqualByComparingTo(5.0);
        assertThat(response.getProgressCount()).isEqualTo(2);
        assertThat(response.getTargetCount()).isEqualTo(5);
    }

    @Test
    void mirroredProgressNeverReadsAsCompleteBeforeItIs() {
        UserMission mission = mission(MissionType.AP_GAIN_OVERALL);
        mission.setProgressAp(4.99);
        mission.setTargetAp(5.0);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getProgressCount()).isEqualTo(4);
        assertThat(response.getTargetCount()).isEqualTo(5);
    }

    @Test
    void mirroringLeavesRealCountMissionsAlone() {
        UserMission mission = mission(MissionType.SCORES_N);
        mission.setProgressCount(3);
        mission.setTargetCount(10);
        mission.setTargetAp(5.0);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getProgressCount()).isEqualTo(3);
        assertThat(response.getTargetCount()).isEqualTo(10);
    }

    @Test
    void countTypesReportTheirCountPair() {
        UserMission mission = mission(MissionType.PLAY_N_MAPS);
        mission.setProgressCount(3);
        mission.setTargetCount(10);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getProgressValue()).isEqualByComparingTo(3.0);
        assertThat(response.getTargetValue()).isEqualByComparingTo(10.0);
    }

    @Test
    void aCountOfOneIsNotPlural() {
        UserMission mission = mission(MissionType.SCORES_N);
        mission.getTemplate().setDescription("Set {count} new score{s}.");
        mission.setTargetCount(1);

        assertThat(MissionMapper.from(mission).getDescription()).isEqualTo("Set 1 new score.");
        mission.setTargetCount(2);
        assertThat(MissionMapper.from(mission).getDescription()).isEqualTo("Set 2 new scores.");
    }

    @Test
    void playtimeIsKeptInSecondsAndShownInMinutes() {
        UserMission mission = mission(MissionType.PLAYTIME_IN_WINDOW);
        mission.getTemplate().setDescription("Play AccSaber for {count} minutes today.");
        mission.setProgressCount(179);
        mission.setTargetCount(1200);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getDescription()).isEqualTo("Play AccSaber for 20 minutes today.");
        assertThat(response.getProgressCount()).isEqualTo(2);
        assertThat(response.getTargetCount()).isEqualTo(20);
        assertThat(response.getProgressValue()).isEqualTo(2.0);
        assertThat(response.getTargetValue()).isEqualTo(20.0);
    }

    @Test
    void sharedPlaytimeShowsWhatEachPlayerAddedInMinutes() {
        UserMission mission = mission(MissionType.PLAYTIME_IN_WINDOW);
        mission.setPool(MissionPool.clan);
        MissionContribution contribution = MissionContribution.builder().mission(mission)
                .user(User.builder().id(1L).name("Player").build()).contribution(1259).build();

        assertThat(MissionMapper.from(mission, new MissionMapper.SharedContext(Map.of(), Map.of(mission.getId(), 1259.0)))
                .getYourContribution()).isEqualTo(20.0);
        assertThat(MissionMapper.toContributorResponse(contribution, 1).getContribution()).isEqualTo(20.0);
    }

    @Test
    void noteMissionsNameTheirNotesAndTimes() {
        UserMission mission = mission(MissionType.MIN_CUT_ON_MAP);
        mission.getTemplate().setDescription("{notes} notes, {cut}, {from} to {to}, {half}, {pattern} {average}");
        mission.setNoteTarget(MissionNoteTarget.builder().from(40).to(60).cut(107).startsAt(59.4).endsAt(125.9)
                .pattern(ChartPattern.INNER_CROSSOVER).average(110.5).build());

        assertThat(MissionMapper.from(mission).getDescription())
                .isEqualTo("20 notes, 107, 0:59 to 2:05, second half, inner crossovers 110.50");
    }

    @Test
    void xpWindowMeasuresProgressCountAgainstTargetXp() {
        UserMission mission = mission(MissionType.XP_IN_WINDOW);
        mission.setProgressCount(400);
        mission.setTargetXp(1000);
        mission.setTargetCount(null);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getProgressValue()).isEqualByComparingTo(400.0);
        assertThat(response.getTargetValue()).isEqualByComparingTo(1000.0);
    }

    @Test
    void aMapTargetCarriesTheDifficultyTheFrontendLinksTo() {
        com.accsaber.backend.model.entity.map.Map map = com.accsaber.backend.model.entity.map.Map.builder()
                .id(UUID.randomUUID()).songName("Ghost").beatsaverCode("1a2b").build();
        MapDifficulty difficulty = MapDifficulty.builder().id(UUID.randomUUID()).map(map)
                .difficulty(Difficulty.EXPERT_PLUS).characteristic("Standard")
                .status(MapDifficultyStatus.RANKED).build();
        UserMission mission = mission(MissionType.ACC_ON_MAP);
        mission.setTargetMapDifficulty(difficulty);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getTargetMap().getId()).isEqualTo(difficulty.getId());
        assertThat(((com.accsaber.backend.model.dto.response.mission.PluginMissionResponse) response)
                .getTargetMapDifficultyId()).isEqualTo(difficulty.getId());
        assertThat(response.getTargetMap().getMapId()).isEqualTo(map.getId());
        assertThat(response.getTargetMap().getSongName()).isEqualTo("Ghost");
        assertThat(response.getTargetMap().getBeatsaverCode()).isEqualTo("1a2b");
        assertThat(response.getTargetMap().getDifficulty()).isEqualTo(Difficulty.EXPERT_PLUS);
        assertThat(response.getTargetMap().getCharacteristic()).isEqualTo("Standard");
    }

    @Test
    void binaryTypesHaveNoPairToDrawABarFrom() {
        UserMission mission = mission(MissionType.ACC_ON_MAP);
        mission.setTargetAcc(0.9700);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getProgressValue()).isNull();
        assertThat(response.getTargetValue()).isNull();
    }

    @Test
    void templateResponseCarriesTheTargetWithoutProgress() {
        Instant startsAt = Instant.now().minus(Duration.ofDays(8));
        Event event = Event.builder()
                .startsAt(startsAt)
                .endsAt(startsAt.plus(Duration.ofDays(28)))
                .build();
        MissionTemplate template = MissionTemplate.builder()
                .id(UUID.randomUUID())
                .code("alphas_end_w2_ap_gain")
                .name("We're going up")
                .description("Gain 5 AP overall.")
                .type(MissionType.AP_GAIN_OVERALL)
                .pool(MissionPool.event)
                .eventTargets(EventMissionTargets.builder().ap(5.0).build())
                .build();

        MissionResponse response = MissionMapper.fromTemplate(template, event, Instant.now(),
                new MissionMapper.TargetContext(Map.of(), Map.of(), Map.of()));

        assertThat(response.getTargetValue()).isEqualByComparingTo(5.0);
        assertThat(response.getProgressValue()).isNull();
        assertThat(response.getTargetCount()).isEqualTo(5);
    }

    @ParameterizedTest(name = "top {0} on {1} -> {2}")
    @CsvSource({ "10, 1, Get a new top 10 score on 1 map.", "1, 5, Get a new top 1 score on 5 maps." })
    void aNewTopMissionNamesTheRankAndCountsTheMaps(int rank, int maps, String description) {
        UserMission mission = mission(MissionType.NEW_TOP_PLAY_N);
        mission.getTemplate().setDescription("Get a new top {rank} score on {count} map{s}.");
        mission.setTargetRank(rank);
        mission.setTargetCount(maps);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getDescription()).isEqualTo(description);
        assertThat(response.getTargetValue()).isEqualTo(maps);
    }

    @Test
    void communityMissionsCarryTheSharedHeadcountAndYourOwnShare() {
        UserMission mission = mission(MissionType.SCORES_N);
        mission.setPool(MissionPool.community);
        mission.setProgressCount(3200);
        mission.setTargetCount(5000);

        MissionResponse response = MissionMapper.from(mission,
                new MissionMapper.SharedContext(
                        Map.of(mission.getId(), 412L),
                        Map.of(mission.getId(), 27.0)));

        assertThat(response.getProgressValue()).isEqualByComparingTo(3200.0);
        assertThat(response.getContributors()).isEqualTo(412L);
        assertThat(response.getYourContribution()).isEqualByComparingTo(27.0);
    }

    @Test
    void aCommunityMissionYouHaveNotTouchedReportsNoShareButStillCountsHeads() {
        UserMission mission = mission(MissionType.SCORES_N);
        mission.setPool(MissionPool.community);
        mission.setTargetCount(5000);

        MissionResponse response = MissionMapper.from(mission,
                new MissionMapper.SharedContext(Map.of(mission.getId(), 412L), Map.of()));

        assertThat(response.getContributors()).isEqualTo(412L);
        assertThat(response.getYourContribution()).isNull();
    }

    @Test
    void personalMissionsCarryNoCommunityFieldsAtAll() {
        UserMission mission = mission(MissionType.SCORES_N);
        mission.setProgressCount(3);
        mission.setTargetCount(10);

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getContributors()).isNull();
        assertThat(response.getYourContribution()).isNull();
    }

    @Test
    void aWeeklyCommunityMissionSaysWhichWeekItDiesWith() {
        Instant startsAt = Instant.now().minus(Duration.ofDays(20));
        Event event = Event.builder()
                .startsAt(startsAt)
                .endsAt(startsAt.plus(Duration.ofDays(42)))
                .build();
        UserMission mission = communityMission(event,
                startsAt.plus(Duration.ofDays(14)), startsAt.plus(Duration.ofDays(21)));

        MissionResponse response = MissionMapper.from(mission, MissionMapper.SharedContext.EMPTY);

        assertThat(response.getCode()).isEqualTo("accursed_totality_w3_community_streaks");
        assertThat(response.getWeek()).isEqualTo(3);
        assertThat(response.getEndsWithWeek()).isTrue();
    }

    @Test
    void anEventLongCommunityMissionSaysItDoesNotDieWithAWeek() {
        Instant startsAt = Instant.now().minus(Duration.ofDays(20));
        Event event = Event.builder()
                .startsAt(startsAt)
                .endsAt(startsAt.plus(Duration.ofDays(42)))
                .build();
        UserMission mission = communityMission(event, startsAt, null);

        MissionResponse response = MissionMapper.from(mission, MissionMapper.SharedContext.EMPTY);

        assertThat(response.getWeek()).isEqualTo(1);
        assertThat(response.getEndsWithWeek()).isFalse();
    }

    @Test
    void personalMissionsCarryNoSchedulingFieldsFromTheirTemplate() {
        UserMission mission = mission(MissionType.SCORES_N);
        mission.getTemplate().setCode("alphas_end_w1_pb");

        MissionResponse response = MissionMapper.from(mission);

        assertThat(response.getCode()).isNull();
        assertThat(response.getWeek()).isNull();
        assertThat(response.getEndsWithWeek()).isNull();
    }

    private UserMission communityMission(Event event, Instant unlocksAt, Instant completableUntil) {
        MissionTemplate template = MissionTemplate.builder()
                .code("accursed_totality_w3_community_streaks")
                .name("Beadwork")
                .description("The community racks up {count} total 115s together this week.")
                .type(MissionType.STREAK_SUM_N)
                .pool(MissionPool.community)
                .event(event)
                .unlocksAt(unlocksAt)
                .completableUntil(completableUntil)
                .build();
        return UserMission.builder()
                .id(UUID.randomUUID())
                .template(template)
                .pool(MissionPool.community)
                .status(MissionStatus.active)
                .targetCount(9000)
                .progressCount(0)
                .progressAp(0.0)
                .xpReward(250)
                .build();
    }

    private UserMission mission(MissionType type) {
        return UserMission.builder()
                .id(UUID.randomUUID())
                .template(MissionTemplate.builder().type(type).name(type.name())
                        .description(type.name()).build())
                .pool(MissionPool.event)
                .status(MissionStatus.active)
                .progressCount(0)
                .progressAp(0.0)
                .xpReward(0)
                .build();
    }
}
