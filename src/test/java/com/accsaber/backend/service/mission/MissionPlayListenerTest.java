package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import java.util.function.IntUnaryOperator;
import java.util.function.ToDoubleFunction;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.MissionNoteTarget;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyStatus;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.MissionTrigger;
import com.accsaber.backend.model.entity.mission.MissionType;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.model.event.PlaySubmittedEvent;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.mission.UserMissionRepository;
import com.accsaber.backend.service.infra.ModifierCacheService;
import com.accsaber.backend.service.map.NoteLayoutService;
import com.accsaber.backend.util.pattern.ChartPattern;

class MissionPlayListenerTest {

    private final MapDifficultyRepository difficultyRepository = mock(MapDifficultyRepository.class);
    private final NoteLayoutService noteLayoutService = mock(NoteLayoutService.class);
    private final ModifierCacheService modifierCacheService = mock(ModifierCacheService.class);
    private final MissionProgressService progressService = mock(MissionProgressService.class);
    private final MissionPlayListener listener = new MissionPlayListener(difficultyRepository,
            mock(UserMissionRepository.class),
            new MissionPlayEvaluator(noteLayoutService, modifierCacheService), progressService);
    private final MapDifficulty difficulty = RecordedPlays.difficulty();

    @BeforeEach
    void setUp() {
        difficulty.setStatus(MapDifficultyStatus.RANKED);
        difficulty.setCategory(Category.builder().id(UUID.randomUUID()).code("true_acc").build());
        when(difficultyRepository.findByIdAndActiveTrueWithCategory(difficulty.getId()))
                .thenReturn(Optional.of(difficulty));
        when(noteLayoutService.findChart(difficulty.getId())).thenReturn(Optional.of(RecordedPlays.CHART));
    }

    @ParameterizedTest(name = "{0} with {1} recorded seconds")
    @CsvSource(nullValues = "-", value = { "CUTS_115_N, 44, 40", "PLAYTIME_IN_WINDOW, 44.5, 44",
            "PLAYTIME_IN_WINDOW, 900, 100", "PLAYTIME_IN_WINDOW, -, 0" })
    void aQuitStillCountsItsCutsAndItsTime(MissionType type, Float finishedTime, double credited) {
        Play play = RecordedPlays.play(difficulty, PlayEndType.quit, i -> i % 2 == 0 ? 115 : 110)
                .finishedTime(finishedTime).build();

        assertThat(credit(mission(type, null), play, false)).isEqualTo(credited);
    }

    @ParameterizedTest(name = "{0} after 2 maps -> {1} left, {2} added")
    @CsvSource(nullValues = "-", value = { "completed, 2, 1", "restarted, 0, 0", "quit, 0, 0", "failed, 0, 0",
            "-, 2, 0" })
    void anythingButAFinishEndsTheRow(PlayEndType endType, int left, double added) {
        UserMission mission = mission(MissionType.NO_RESTART_STREAK_N, null);
        mission.setProgressCount(2);

        assertThat(credit(mission, play(endType, i -> 110), false)).isEqualTo(added);
        assertThat(mission.getProgressCount()).isEqualTo(left);
    }

    @Test
    void noFailDoesNotCountWhenThePassIsRequired() {
        UserMission mission = mission(MissionType.NO_RESTART_STREAK_N, null);
        mission.getTemplate().setEventTargets(EventMissionTargets.builder().requirePass(true).build());
        when(modifierCacheService.containsNoFail(anyList())).thenReturn(true);

        assertThat(credit(mission, play(PlayEndType.completed, i -> 110), false)).isZero();
    }

    @ParameterizedTest(name = "nothing under {0} on notes {1} to {2} -> {3}")
    @CsvSource({ "105, 0, 80, 0", "104, 0, 80, 1", "110, 60, 80, 1", "111, 60, 80, 0" })
    void minCutOnlyLooksAtItsNotes(int cut, int from, int to, double credited) {
        MissionNoteTarget target = MissionNoteTarget.builder().from(from).to(to).cut(cut).build();

        assertThat(credit(mission(MissionType.MIN_CUT_ON_MAP, target),
                play(PlayEndType.completed, i -> i == 20 ? 104 : 110), false)).isEqualTo(credited);
    }

    @ParameterizedTest(name = "{0} at {1} -> {2}")
    @CsvSource({ "OUTER_LANE, 106, 1", "OUTER_LANE, 106.01, 0", ", 109, 1", ", 109.01, 0" })
    void averageCountsThePatternOrElseEveryNote(ChartPattern pattern, double average, double credited) {
        MissionNoteTarget target = MissionNoteTarget.builder().to(80).pattern(pattern).average(average).build();

        assertThat(credit(mission(MissionType.NOTE_GROUP_ACC_ON_MAP, target),
                play(PlayEndType.completed, i -> i % 2 == 0 ? 106 : 112), false)).isEqualTo(credited);
    }

    @ParameterizedTest(name = "PB {0}, halftime target {1} -> {2}")
    @CsvSource({ "true, 0.97, 1", "true, 0.95, 0", "false, 0.97, 0" })
    void trailingNeedsAPbThatWasBehindAtHalftime(boolean pb, double pbHalftime, double credited) {
        UserMission mission = mission(MissionType.TRAILING_PB_ON_MAP, null);
        mission.setTargetAcc(pbHalftime);

        assertThat(credit(mission, play(PlayEndType.completed, i -> i < 40 ? 110 : 115), pb)).isEqualTo(credited);
    }

    @Test
    void accFloorIgnoresTheNotesBeforeEightTimesCombo() {
        UserMission mission = mission(MissionType.ACC_FLOOR_ON_MAP, null);
        mission.setTargetAcc(0.95);

        assertThat(credit(mission, play(PlayEndType.completed, i -> i == 0 ? 60 : 115), false)).isEqualTo(1);
        assertThat(credit(mission, play(PlayEndType.completed, i -> i >= 13 && i < 20 ? 90 : 115), false)).isZero();
    }

    @Test
    void unfinishedPlaysPlaysOnOtherMapsAndOlderPlaysDoNotCount() {
        MissionNoteTarget target = MissionNoteTarget.builder().to(80).cut(100).build();
        UserMission mission = mission(MissionType.MIN_CUT_ON_MAP, target);
        Play finished = play(PlayEndType.completed, i -> 110);

        assertThat(credit(mission, play(PlayEndType.quit, i -> 110), false)).isZero();
        mission.setAssignedAt(finished.getEndedAt().plusSeconds(1));
        assertThat(credit(mission, finished, false)).isZero();
        mission.setAssignedAt(finished.getEndedAt());
        assertThat(credit(mission, finished, false)).isEqualTo(1);
        mission.setTargetMapDifficulty(MapDifficulty.builder().id(UUID.randomUUID()).build());
        assertThat(credit(mission, finished, false)).isZero();
    }

    @Test
    void campaignOnlyMapsDoNotCount() {
        difficulty.setStatus(MapDifficultyStatus.CAMPAIGN);

        listener.onPlaySubmitted(new PlaySubmittedEvent(play(PlayEndType.completed, i -> 110), false));

        verifyNoInteractions(progressService);
    }

    private double credit(UserMission mission, Play play, boolean pb) {
        double[] credited = new double[1];
        doAnswer(call -> {
            ToDoubleFunction<UserMission> contribution = call.getArgument(3);
            credited[0] = contribution.applyAsDouble(mission);
            return null;
        }).when(progressService).creditAll(eq(42L), eq(MissionTrigger.PLAY), eq(play.getEndedAt()), any());
        listener.onPlaySubmitted(new PlaySubmittedEvent(play, pb));
        return credited[0];
    }

    private Play play(PlayEndType endType, IntUnaryOperator points) {
        return RecordedPlays.play(difficulty, endType, points).build();
    }

    private UserMission mission(MissionType type, MissionNoteTarget target) {
        return UserMission.builder().template(MissionTemplate.builder().type(type).build())
                .targetMapDifficulty(difficulty).noteTarget(target)
                .assignedAt(RecordedPlays.ENDED.minusSeconds(60)).build();
    }
}
