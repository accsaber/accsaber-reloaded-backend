package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.Curve;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.score.ScoreRepository;

class MissionMapTargetsTest {

    private static final Long USER_ID = 42L;

    private final ScoreRepository scoreRepository = mock(ScoreRepository.class);
    private final MapDifficultyRepository difficultyRepository = mock(MapDifficultyRepository.class);
    private final MissionSkillService skillService = mock(MissionSkillService.class);
    private final MissionMapTargets targets = new MissionMapTargets(scoreRepository, difficultyRepository, null, null,
            skillService, null, null);
    private final UUID categoryId = UUID.randomUUID();
    private final MissionDraw draw = new MissionDraw(
            new MissionAssignmentContext(USER_ID, List.of(), Map.of(), Map.of()), Instant.EPOCH,
            MissionPool.weekly, new Random(1), MissionPoolCache.empty(), null);

    @ParameterizedTest(name = "complexity {0}, shift {1}, {2}, target {3} -> {4}")
    @CsvSource({
            "12.9, 0, medium, 5000, 1093.92",
            "10.1, 0, medium, 5000, 856.48",
            "12.0, 2, medium, 5000, 848",
            "11.2, 0, medium, 500, 500",
            "10.0, 0, extreme, 5000, 920"
    })
    void complexityCapScalesTheRepresentativeAccuracyByThePickedMap(double complexity, double shift, MissionBand band,
            double target, double capped) {
        stubRepresentativeNormalizedAp(80.0);

        assertThat(targets.capAtComplexity(request(band, shift), pick(complexity), target))
                .isCloseTo(capped, within(0.001));
    }

    @Test
    void complexityCapLeavesTargetAloneWhenThePlayerHasNoUsableHistory() {
        stubRepresentativeNormalizedAp(null);

        assertThat(targets.capAtComplexity(request(MissionBand.medium, 0), pick(11.2), 1010.0)).isEqualTo(1010.0);
    }

    @Test
    void complexityCapSamplesEachComplexityBandOnlyOncePerUser() {
        stubRepresentativeNormalizedAp(80.0);

        targets.capAtComplexity(request(MissionBand.easy, 0), pick(10.1), 5000.0);
        targets.capAtComplexity(request(MissionBand.hard, 0), pick(12.9), 5000.0);
        targets.capAtComplexity(request(MissionBand.hard, 0), pick(7.5), 5000.0);

        verify(skillService, times(1)).representativeNormalizedApForComplexityBand(USER_ID, categoryId, 0.0, 10.0,
                13.0);
        verify(skillService, times(1)).representativeNormalizedApForComplexityBand(USER_ID, categoryId, 0.0, 7.0,
                10.0);
    }

    @Test
    void thePopularMapIsLookedUpOncePerRollAndIsEasyWithoutAPb() {
        MapDifficulty popular = popularMap();

        targets.newPb(request(MissionBand.hard, 0));
        MissionTarget target = targets.newPb(request(MissionBand.hard, 0));

        assertThat(target.band()).isEqualTo(MissionBand.easy);
        assertThat(target.aim().apply(UserMission.builder()).build().getTargetMapDifficulty()).isSameAs(popular);
        verify(scoreRepository, times(1)).findMostPlayedMapId(any(), anyInt(), any());
    }

    @ParameterizedTest(name = "a PB over {0} of your scores, rolled {1} -> {2}")
    @CsvSource({
            "0.39, extreme, easy",
            "0.42, extreme, medium",
            "0.79, easy, medium",
            "0.80, easy, hard",
            "0.90, easy, extreme"
    })
    void howGoodThePbIsDecidesTheBandAndNotTheRoll(double beaten, MissionBand rolled, MissionBand expected) {
        MapDifficulty popular = popularMap();
        when(scoreRepository.findByUser_IdAndMapDifficulty_IdAndActiveTrue(USER_ID, popular.getId()))
                .thenReturn(Optional.of(Score.builder().ap(982.0).build()));
        when(scoreRepository.findShareOfScoresBelowAp(USER_ID, categoryId, 982.0)).thenReturn(beaten);

        assertThat(targets.newPb(request(rolled, 0)).band()).isEqualTo(expected);
    }

    @Test
    void aWeekWithoutPlaysHasNoPopularMap() {
        assertThat(targets.newPb(request(MissionBand.hard, 0))).isNull();
    }

    @Test
    void popularFalseTakesTheLeastPlayedMap() {
        MapDifficulty forgotten = MapDifficulty.builder().id(UUID.randomUUID()).build();
        when(scoreRepository.findLeastPlayedMapId(eq(categoryId), anyInt(), any())).thenReturn(forgotten.getId());
        when(difficultyRepository.findById(forgotten.getId())).thenReturn(Optional.of(forgotten));

        MissionTarget target = targets.newPb(request(MissionBand.hard, 0, false));

        assertThat(target.aim().apply(UserMission.builder()).build().getTargetMapDifficulty()).isSameAs(forgotten);
    }

    private MapDifficulty popularMap() {
        MapDifficulty popular = MapDifficulty.builder().id(UUID.randomUUID()).build();
        when(scoreRepository.findMostPlayedMapId(eq(categoryId), anyInt(), any())).thenReturn(popular.getId());
        when(difficultyRepository.findById(popular.getId())).thenReturn(Optional.of(popular));
        return popular;
    }

    private MissionRequest request(MissionBand band, double shift) {
        return request(band, shift, true);
    }

    private MissionRequest request(MissionBand band, double shift, boolean popular) {
        Category category = Category.builder().id(categoryId)
                .scoreCurve(Curve.builder().scale(1.0).shift(shift).build()).build();
        MissionTemplate template = MissionTemplate.builder()
                .eventTargets(EventMissionTargets.builder().popular(popular).build()).build();
        return new MissionRequest(draw, template, category, band, 50.0);
    }

    private void stubRepresentativeNormalizedAp(Double value) {
        when(skillService.representativeNormalizedApForComplexityBand(any(), any(), anyDouble(), anyDouble(),
                anyDouble())).thenReturn(value);
    }

    private static MapPick pick(double complexity) {
        return new MapPick(MapDifficulty.builder().id(UUID.randomUUID()).build(), complexity, 1000);
    }
}
