package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.score.PlayRepository.PlayCycle;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.score.ScoreRepository.ScoreCycle;

class MissionPaceTest {

    private static final Instant EXPIRES = Instant.parse("2026-12-28T04:00:00Z");

    private final ScoreRepository scoreRepository = mock(ScoreRepository.class);
    private final PlayRepository playRepository = mock(PlayRepository.class);
    private final MissionPace pace = new MissionPace(scoreRepository, playRepository);

    private record Cycle(long getPlays, long getPbs, double getXp, long getPlayers) implements ScoreCycle {
    }

    private record PlayedCycle(long getCompleted, long getInARow, double getSeconds) implements PlayCycle {
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "easy, 5", "medium, 8", "hard, 13", "extreme, 15" })
    void countsFollowYourMedianDayAndStayUnderTheTemplateMaximum(MissionBand band, int count) {
        givenPbs(MissionPool.daily, 0, 2, 9, 11, 40);

        assertThat(pace.pbs(request(MissionPool.daily, band))).isEqualTo(count);
    }

    @ParameterizedTest(name = "{0} -> {1} PBs")
    @CsvSource({ "easy, 4", "medium, 6", "hard, 10", "extreme, 15" })
    void aDayOfPbsStopsThereTooSoGrindersStillGetFourDifferentCounts(MissionBand band, int expected) {
        givenPbs(MissionPool.daily, 40, 40);

        assertThat(pace.dailyPbs(request(MissionPool.daily, band))).isEqualTo(expected);
    }

    @Test
    void oneActiveWeekIsNoPaceSoTheTemplateMinimumIsUsed() {
        givenPbs(MissionPool.weekly, 0, 9);

        assertThat(pace.pbs(request(MissionPool.weekly, MissionBand.easy))).isEqualTo(3);
        assertThat(pace.pbs(request(MissionPool.weekly, MissionBand.extreme))).isEqualTo(6);
        assertThat(pace.usualXp(request(MissionPool.weekly, MissionBand.easy))).isZero();
    }

    @ParameterizedTest(name = "{0} minutes a week on {1} -> {2}")
    @CsvSource({ "20, extreme, 40", "60, hard, 78", "260, easy, 30", "260, extreme, 120" })
    void playtimeStopsWhereExtremeReachesTheTemplateMaximum(int minutes, MissionBand band, int expected) {
        PlayCycle week = new PlayedCycle(1, 1, minutes * 60);
        when(playRepository.findCycles(any(), any(), any(), any(), anyLong())).thenReturn(List.of(week, week));

        assertThat(pace.minutes(new MissionRequest(request(MissionPool.weekly, band).draw(),
                MissionTemplate.builder().targetCountMin(10).targetCountMax(120).build(), null, band, 50.0)))
                .isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} -> {1} in a row")
    @CsvSource({ "easy, 4", "hard, 10", "extreme, 15" })
    void runsInARowStopThereTooSoEasyIsNeverAskedForTheMaximum(MissionBand band, int expected) {
        PlayCycle day = new PlayedCycle(40, 40, 0);
        when(playRepository.findCycles(any(), any(), any(), any(), anyLong())).thenReturn(List.of(day, day));

        assertThat(pace.playsInARow(request(MissionPool.daily, band))).isEqualTo(expected);
    }

    private void givenPbs(MissionPool pool, long... pbs) {
        Duration cycle = Duration.ofDays(pool == MissionPool.daily ? 1 : 7);
        Instant until = EXPIRES.minus(cycle);
        Instant since = until.minus(cycle.multipliedBy(pool == MissionPool.daily ? 30 : 4));
        when(scoreRepository.findCycles(List.of(42L), null, since, until, cycle.toSeconds()))
                .thenReturn(LongStream.of(pbs).<ScoreCycle>mapToObj(n -> new Cycle(n, n, 0, 1)).toList());
    }

    private static MissionRequest request(MissionPool pool, MissionBand band) {
        MissionDraw draw = new MissionDraw(new MissionAssignmentContext(42L, List.of(), Map.of(), Map.of()), EXPIRES,
                pool, new Random(1), null, null);
        return new MissionRequest(draw, MissionTemplate.builder().targetCountMin(3).targetCountMax(15).build(), null,
                band, 50.0);
    }
}
