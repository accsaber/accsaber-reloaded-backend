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
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Score;
import com.accsaber.backend.repository.score.ScoreRepository;

class MissionScoreTargetsTest {

    private static final Long USER_ID = 42L;

    private final ScoreRepository scoreRepository = mock(ScoreRepository.class);
    private final MissionPace pace = mock(MissionPace.class);
    private final MissionScoreTargets targets = new MissionScoreTargets(scoreRepository, null,
            pace);
    private final Category category = Category.builder().id(UUID.randomUUID()).build();

    @ParameterizedTest(name = "{0} stale scores on {1} -> {2}+ AP, {3} maps")
    @CsvSource({
            "300, easy, 919, 6",
            "300, medium, 939, 6",
            "300, hard, 959, 6",
            "300, extreme, 979, 6",
            "5, extreme, 998, 2"
    })
    void staleTargetComesOffYourBestHundredAndNeverAsksForMoreMapsThanReachIt(int scores, MissionBand band,
            double threshold, int count) {
        stubOlder(IntStream.range(0, scores).mapToObj(i -> score(999.6 - i, 960_000)).toList());

        when(pace.pbs(any())).thenReturn(6);

        UserMission mission = targets.stalePb(request(band, 30)).aim().apply(UserMission.builder()).build();

        assertThat(mission.getTargetThresholdAp()).isEqualTo(threshold);
        assertThat(mission.getTargetCount()).isEqualTo(count);
    }

    @Test
    void fourStaleScoresAreTooFew() {
        stubOlder(IntStream.range(0, 4).mapToObj(i -> score(900 - i, 960_000)).toList());

        assertThat(targets.stalePb(request(MissionBand.easy, 30))).isNull();
    }

    @ParameterizedTest(name = "{0} PB on {1} -> {2}")
    @CsvSource({ "960000, easy, 0.95", "960000, extreme, 0.9572", "998000, hard, 0.9975" })
    void nearPbLeavesAShareOfWhatThePbMissedAndAtLeastAFewHundredths(int pb, MissionBand band, double acc) {
        stubOlder(List.of(score(900, pb)));

        UserMission mission = targets.nearPb(request(band, 14)).aim().apply(UserMission.builder()).build();

        assertThat(mission.getTargetAcc()).isEqualTo(acc);
    }

    @ParameterizedTest(name = "{0} scores on {1} -> top {2}, {3}+ AP")
    @CsvSource({ "100, easy, 30, 971", "100, extreme, 5, 996", "24, easy, 12, 989" })
    void topPlayDepthNeverPassesHalfYourScores(int scores, MissionBand band, int depth, double threshold) {
        when(scoreRepository.findActiveApsByUserAndCategoryOrderByApDesc(USER_ID, category.getId()))
                .thenReturn(IntStream.range(0, scores).mapToObj(i -> 999.6 - i).toList());

        UserMission mission = targets.newTopPlay(request(band, null)).aim().apply(UserMission.builder()).build();

        assertThat(mission.getTargetCount()).isEqualTo(depth);
        assertThat(mission.getTargetThresholdAp()).isEqualTo(threshold);
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "easy, 0.0005", "medium, 0.004", "hard, 0.009", "extreme, 0.03" })
    void accGainIsAStepYouAlreadyMadeOnYourOwnPbs(MissionBand band, double gain) {
        when(scoreRepository.findRecentPbAccGains(eq(USER_ID), eq(category.getId()), any()))
                .thenReturn(List.of(0.03, 0.0002, 0.004, 0.0001, 0.009), List.of(0.03, 0.02, 0.01, 0.01));

        UserMission mission = targets.pbAccGain(request(band, null)).aim().apply(UserMission.builder()).build();

        assertThat(mission.getTargetAcc()).isEqualTo(gain);
        assertThat(targets.pbAccGain(request(band, null))).isNull();
    }

    private MissionRequest request(MissionBand band, Integer days) {
        MissionTemplate template = MissionTemplate.builder()
                .eventTargets(EventMissionTargets.builder().days(days).build()).build();
        MissionDraw draw = new MissionDraw(new MissionAssignmentContext(USER_ID, List.of(), Map.of(), Map.of()),
                Instant.EPOCH, MissionPool.weekly, new Random(1), null, null);
        return new MissionRequest(draw, template, category, band, 50.0);
    }

    private void stubOlder(List<Score> scores) {
        when(scoreRepository.findActiveByUserAndCategoryOlderThan(eq(USER_ID), eq(category.getId()), any()))
                .thenReturn(scores);
    }

    private static Score score(double ap, int score) {
        return Score.builder().ap(ap).score(score).mapDifficulty(MapDifficulty.builder().maxScore(1_000_000).build())
                .build();
    }
}
