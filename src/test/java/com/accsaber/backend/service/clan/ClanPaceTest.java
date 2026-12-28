package com.accsaber.backend.service.clan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.LongStream;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository.MissionCycle;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.repository.score.PlayRepository.PlayCycle;
import com.accsaber.backend.repository.score.ScoreRepository;
import com.accsaber.backend.repository.score.ScoreRepository.ScoreCycle;

class ClanPaceTest {

    private static final Instant EXPIRES = Instant.parse("2027-01-11T04:05:00Z");
    private static final Instant UNTIL = Instant.parse("2027-01-04T04:05:00Z");
    private static final Instant SINCE = Instant.parse("2026-12-07T04:05:00Z");
    private static final UUID CATEGORY = UUID.randomUUID();
    private static final List<Long> MEMBERS = List.of(1L, 2L, 3L);

    private final ScoreRepository scoreRepository = mock(ScoreRepository.class);
    private final PlayRepository playRepository = mock(PlayRepository.class);
    private final UserMissionRepository missionRepository = mock(UserMissionRepository.class);
    private final ClanPace pace = new ClanPace(scoreRepository, playRepository, missionRepository);

    private record Scores(long getPlays, long getPbs, double getXp, long getPlayers) implements ScoreCycle {
    }

    private record Clears(long getClears, double getXp) implements MissionCycle {
    }

    private record Plays(long getCompleted, long getInARow, double getSeconds) implements PlayCycle {
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "SCORES_N, 16", "PLAY_N_MAPS, 32", "SNIPE_CLANMATE_ANY_MAP, 8", "XP_IN_WINDOW, 2400",
            "MISSIONS_COMPLETE_N, 8", "DISTINCT_MAPS_N, 12", "PLAYTIME_IN_WINDOW, 4800" })
    void aClanIsAskedForAShareOfItsUsualWeek(MissionType type, int target) {
        when(scoreRepository.findCycles(MEMBERS, CATEGORY, SINCE, UNTIL, 604_800)).thenReturn(List.of(
                new Scores(10, 5, 500, 2), new Scores(40, 20, 2000, 4), new Scores(90, 70, 9000, 9)));
        when(missionRepository.findWeeklyClears(MEMBERS, SINCE, UNTIL))
                .thenReturn(List.of(new Clears(5, 500), new Clears(15, 1500)));
        when(scoreRepository.findWeeklyUntouchedMaps(MEMBERS, false, 14, SINCE, UNTIL)).thenReturn(List.of(10L, 20L));
        when(playRepository.findCycles(MEMBERS, CATEGORY, SINCE, UNTIL, 604_800))
                .thenReturn(List.of(new Plays(1, 1, 5990), new Plays(1, 1, 6010)));

        assertThat(pace.target(template(type), MEMBERS, EXPIRES)).hasValue(target);
    }

    @ParameterizedTest(name = "{0} players a week -> {1} on the same day, {2} clears")
    @CsvSource({ "1, 1, 1", "4, 2, 3", "20, 6, 12" })
    void turnoutAndClearsGoByWhoUsuallyPlays(int players, int sameDay, int clears) {
        when(scoreRepository.findCycles(MEMBERS, null, SINCE, UNTIL, 604_800)).thenReturn(
                LongStream.of(players, players).<ScoreCycle>mapToObj(n -> new Scores(n, n, 0, n)).toList());

        assertThat(pace.target(template(MissionType.MEMBERS_PLAY_MAP_N), MEMBERS, EXPIRES)).hasValue(sameDay);
        assertThat(pace.memberClears(MEMBERS, EXPIRES)).hasValue(clears);
    }

    @ParameterizedTest
    @CsvSource({ "SCORES_N", "MEMBERS_PLAY_MAP_N", "XP_IN_WINDOW" })
    void oneActiveWeekIsNoPace(MissionType type) {
        when(scoreRepository.findCycles(MEMBERS, CATEGORY, SINCE, UNTIL, 604_800))
                .thenReturn(List.of(new Scores(40, 20, 2000, 4)));

        assertThat(pace.target(template(type), MEMBERS, EXPIRES)).isEmpty();
        assertThat(pace.memberClears(MEMBERS, EXPIRES)).isEmpty();
    }

    private static MissionTemplate template(MissionType type) {
        return MissionTemplate.builder().type(type)
                .eventTargets(EventMissionTargets.builder().categoryId(CATEGORY).days(14).build()).build();
    }
}
