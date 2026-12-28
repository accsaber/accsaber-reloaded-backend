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
import java.util.Set;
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
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.score.ScoreRepository.PassCount;
import com.accsaber.backend.repository.user.UserCategorySkillRepository;

class MissionScoreTargetsTest {

    private static final Long USER_ID = 42L;

    private final ScoreRepository scoreRepository = mock(ScoreRepository.class);
    private final MissionPace pace = mock(MissionPace.class);
    private final UserCategorySkillRepository skillRepository = mock(UserCategorySkillRepository.class);
    private final MissionScoreTargets targets = new MissionScoreTargets(scoreRepository, skillRepository, pace);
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

    @ParameterizedTest(name = "{0} active weeks on {1} -> top {2}, {3}+ AP")
    @CsvSource({ "4, easy, 40, 961", "4, medium, 20, 981", "4, extreme, 1, 1000", "2, easy, 40, 961",
            "2, extreme, 2, 999" })
    void topPlaySpotComesFromYourWeeksOrYourNumberOfScores(int weeks, MissionBand band, int depth,
            double threshold) {
        when(scoreRepository.findActiveApsByUserAndCategoryOrderByApDesc(USER_ID, category.getId()))
                .thenReturn(IntStream.range(0, 100).mapToObj(i -> 999.6 - i).toList());
        when(scoreRepository.findWeeklyBestAps(eq(USER_ID), eq(category.getId()), any()))
                .thenReturn(IntStream.of(0, 19, 39, 59).limit(weeks).mapToObj(i -> 999.6 - i).toList());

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

    private record Passes(Long getUserId, int getMaps) implements PassCount {
    }

    @Test
    void youPassSomeoneWhoIsAheadOnAsManyMapsAsYouUsuallyDo() {
        when(skillRepository.findNearestUserIds(eq(category.getId()), eq(USER_ID), eq(50.0), eq(12.0), eq(false),
                any(), any())).thenReturn(List.of(1L, 2L, 3L));
        when(scoreRepository.findUsualPasses(eq(USER_ID), eq(category.getId()), eq(List.of(1L, 2L, 3L)), any(),
                eq(604_800L), eq(3), eq(0.20))).thenReturn(List.of(new Passes(2L, 4), new Passes(3L, 1)));
        when(scoreRepository.findPlayersAheadOnMaps(USER_ID, category.getId(), Set.of(2L, 3L), 6))
                .thenReturn(List.of(User.builder().id(2L).build()));

        UserMission mission = targets.passPlayer(request(MissionBand.hard, null)).aim().apply(UserMission.builder())
                .build();

        assertThat(mission.getTargetPlayer().getId()).isEqualTo(2L);
        assertThat(mission.getTargetCount()).isEqualTo(4);
        assertThat(targets.passPlayer(request(MissionBand.easy, null))).isNull();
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
