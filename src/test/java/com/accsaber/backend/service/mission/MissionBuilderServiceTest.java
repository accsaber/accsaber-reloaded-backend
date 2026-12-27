package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.Curve;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.model.entity.user.UserCategorySkill;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.user.UserRepository;

class MissionBuilderServiceTest {

    private MissionSkillService skillService;
    private MissionAssignmentContext ctx;
    private Category category;
    private Curve scoreCurve;

    @BeforeEach
    void setUp() {
        skillService = mock(MissionSkillService.class);
        category = Category.builder().id(UUID.randomUUID()).build();
        scoreCurve = Curve.builder().scale(1.0).shift(0.0).build();
        ctx = new MissionAssignmentContext(42L, List.of(), Map.of(), Map.of());
    }

    @Test
    void accAndApMapMissionsDrawTheSameMapBandAndRewardFromTheSameSeed() {
        MissionCalibrationService calibration = mock(MissionCalibrationService.class);
        MissionTargetService targets = mock(MissionTargetService.class);
        MissionBuilderService builder = new MissionBuilderService(mock(UserRepository.class), calibration,
                skillService, new MissionTargets(calibration, null, new MissionMapTargets(mock(ScoreRepository.class),
                        null, calibration, targets, skillService, null, null), null, null, null, null));
        Category mapCategory = Category.builder().id(UUID.randomUUID()).code("true_acc").scoreCurve(scoreCurve)
                .build();
        MissionAssignmentContext mapCtx = new MissionAssignmentContext(42L, List.of(mapCategory),
                Map.of(mapCategory.getId(), UserCategorySkill.builder().rawApForOneGain(800.0).build()), Map.of());
        MapPick picked = pick(11.0);
        when(targets.sampleEligibleMap(any(), any(), any(), any())).thenReturn(picked);
        when(targets.applyLeaderboardDensityDampener(any(), any(), any(), any(), any())).thenReturn(900.0);
        when(calibration.targetAccuracy(any(), any(), any(), any())).thenReturn(0.995);
        List<Item> items = List.of(Item.builder().id(UUID.randomUUID()).build(),
                Item.builder().id(UUID.randomUUID()).build());

        for (long seed = 0; seed < 20; seed++) {
            UserMission acc = builder.pickAndBuildForCategory(mapDraw(mapCtx, seed, items),
                    List.of(template(MissionType.ACC_ON_MAP)), mapCategory, null);
            UserMission ap = builder.pickAndBuildForCategory(mapDraw(mapCtx, seed, items),
                    List.of(template(MissionType.AP_ON_MAP)), mapCategory, null);

            Random expected = new Random(seed);
            int bandRoll = expected.nextInt(100);
            MissionBand band = bandRoll < 30 ? MissionBand.easy
                    : bandRoll < 70 ? MissionBand.medium : bandRoll < 95 ? MissionBand.hard : MissionBand.extreme;
            Item item = expected.nextInt(100) >= 15 ? null : items.get(expected.nextInt(items.size()));

            assertThat(acc.getBand()).isEqualTo(band);
            assertThat(acc.getItemReward()).isEqualTo(item);
            assertThat(acc.getTargetMapDifficulty()).isSameAs(picked.difficulty());
            assertThat(acc.getTargetAcc()).isEqualTo(0.995);
            assertThat(acc.getTargetScore()).isEqualTo(995);
            assertThat(acc.getTargetAp()).isNull();
            assertThat(ap.getBand()).isEqualTo(band);
            assertThat(ap.getItemReward()).isEqualTo(item);
            assertThat(ap.getTargetMapDifficulty()).isSameAs(picked.difficulty());
            assertThat(ap.getTargetAp()).isEqualTo(900.0);
            assertThat(ap.getTargetScore()).isEqualTo(995);
            assertThat(ap.getTargetAcc()).isNull();
        }
    }

    @Test
    void aSnipeTemplateWithDaysAimsAtWhoeverPassedYouInstead() {
        ScoreRepository scores = mock(ScoreRepository.class);
        MissionBuilderService builder = new MissionBuilderService(mock(UserRepository.class),
                mock(MissionCalibrationService.class), skillService, new MissionTargets(null,
                        new MissionScoreTargets(scores, null, null), null, null, null, null, null));
        User passer = User.builder().id(7L).build();
        Score pass = Score.builder().user(passer).score(960_000).scoreNoMods(960_000).ap(905.0)
                .mapDifficulty(MapDifficulty.builder().id(UUID.randomUUID()).maxScore(1_000_000).build()).build();
        when(scores.findRecentPassesOnUser(eq(42L), eq(category.getId()), any(), anyDouble(), anyDouble(), any()))
                .thenReturn(List.<Object[]>of(new Object[] { pass, 890.0 }));
        MissionTemplate takeBack = template(MissionType.SNIPE_PLAYER_ON_MAP);
        takeBack.setEventTargets(EventMissionTargets.builder().days(7).build());

        UserMission mission = builder.pickAndBuildForCategory(mapDraw(ctx, 1, List.of()), List.of(takeBack), category,
                null);

        assertThat(mission.getTargetPlayer()).isSameAs(passer);
        assertThat(mission.getTargetScore()).isEqualTo(960_000);
        assertThat(mission.getTargetAcc()).isEqualTo(0.96);
        assertThat(mission.getSnipeDistance()).isEqualTo(15.0);
    }

    private MissionDraw mapDraw(MissionAssignmentContext mapCtx, long seed, List<Item> items) {
        return new MissionDraw(mapCtx, Instant.EPOCH, MissionPool.daily, new Random(seed),
                new MissionPoolCache(List.of(), List.of(), items, null), null);
    }

    private MissionTemplate template(MissionType type) {
        return MissionTemplate.builder().id(UUID.randomUUID()).code(type.name()).type(type).weight(1).build();
    }

    private MapPick pick(double complexity) {
        return new MapPick(MapDifficulty.builder().id(UUID.randomUUID()).build(), complexity, 1000);
    }
}
