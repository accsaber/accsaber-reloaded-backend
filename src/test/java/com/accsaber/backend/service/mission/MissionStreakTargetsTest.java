package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.repository.score.ScoreRepository;

class MissionStreakTargetsTest {

    private final ScoreRepository scoreRepository = mock(ScoreRepository.class);
    private final MissionSkillService skillService = mock(MissionSkillService.class);
    private final MissionPace pace = mock(MissionPace.class);
    private final MissionStreakTargets targets = new MissionStreakTargets(scoreRepository, null, skillService, pace);
    private final Category category = Category.builder().id(UUID.randomUUID()).build();

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "easy, 5", "medium, 8", "hard, 11", "extreme, 14" })
    void theStreakIsOneYouReachInThatShareOfYourWeeks(MissionBand band, int streak) {
        when(pace.usualPbs(any())).thenReturn(10.0);
        when(scoreRepository.findWeeklyStreaks(eq(42L), eq(category.getId()), any(), eq(3)))
                .thenReturn(List.of(14, 11, 9, 8, 7, 6, 5, 4, 3, 0));

        UserMission mission = build(band);

        assertThat(mission.getTargetStreak()).isEqualTo(streak);
        assertThat(mission.getTargetCount()).isEqualTo(3);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "easy, 7", "medium, 10", "hard, 13", "extreme, 16" })
    void withoutThreeWeeksItIsOneMapOffYourCategoryStreak(MissionBand band, int streak) {
        when(pace.usualPbs(any())).thenReturn(40.0);
        when(scoreRepository.findWeeklyStreaks(any(), any(), any(), eq(5))).thenReturn(List.of(20, 18));
        when(skillService.representativeUserStreak(42L, category.getId(), band)).thenReturn(10);

        UserMission mission = build(band);

        assertThat(mission.getTargetStreak()).isEqualTo(streak);
        assertThat(mission.getTargetCount()).isEqualTo(1);
    }

    @Test
    void aStreakUnderThreeIsNoMission() {
        when(scoreRepository.findWeeklyStreaks(any(), any(), any(), eq(1))).thenReturn(List.of(9, 2, 2));

        assertThat(targets.inCategory(request(MissionBand.easy))).isNull();
    }

    private UserMission build(MissionBand band) {
        return targets.inCategory(request(band)).aim().apply(UserMission.builder()).build();
    }

    private MissionRequest request(MissionBand band) {
        MissionDraw draw = new MissionDraw(new MissionAssignmentContext(42L, List.of(), Map.of(), Map.of()),
                Instant.EPOCH, MissionPool.weekly, new Random(1), null, null);
        return new MissionRequest(draw, MissionTemplate.builder().targetCountMin(1).targetCountMax(5).build(),
                category, band, 50.0);
    }
}
