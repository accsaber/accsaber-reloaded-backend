package com.accsaber.backend.service.mission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.accsaber.backend.model.dto.EventMissionTargets;
import com.accsaber.backend.model.dto.MissionNoteTarget;
import com.accsaber.backend.model.entity.Category;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.MissionSection;
import com.accsaber.backend.model.entity.mission.MissionTemplate;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.service.infra.ModifierCacheService;
import com.accsaber.backend.service.map.NoteDifficultyService;
import com.accsaber.backend.service.map.NoteLayoutService;
import com.accsaber.backend.util.pattern.ChartPattern;

class MissionPlayTargetsTest {

    private final PlayRepository playRepository = mock(PlayRepository.class);
    private final MapDifficultyRepository difficultyRepository = mock(MapDifficultyRepository.class);
    private final NoteLayoutService noteLayoutService = mock(NoteLayoutService.class);
    private final NoteDifficultyService noteDifficultyService = mock(NoteDifficultyService.class);
    private final ModifierCacheService modifierCacheService = mock(ModifierCacheService.class);
    private final MissionPace pace = mock(MissionPace.class);
    private final MissionPlayTargets targets = new MissionPlayTargets(playRepository, difficultyRepository,
            noteLayoutService, noteDifficultyService, modifierCacheService, pace);
    private final Category category = Category.builder().id(UUID.randomUUID()).build();
    private final MapDifficulty difficulty = RecordedPlays.difficulty();

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "easy, 100", "medium, 104", "hard, 106", "extreme, 108" })
    void wholeMapAsksForASecondToSixthLowestCutOfThePb(MissionBand band, int cut) {
        int[] lowest = { 95, 98, 104, 106, 107, 108 };
        givenPb(i -> i < lowest.length ? lowest[i] : 112);

        MissionNoteTarget target = note(targets.minCut(request(band, MissionSection.whole)));

        assertThat(target).isEqualTo(MissionNoteTarget.builder().to(RecordedPlays.NOTES).cut(cut).build());
    }

    @Test
    void openingOnlyLooksAtTheFirstTenNotesOfThePb() {
        givenPb(i -> i == 3 ? 104 : i == 10 ? 101 : 112);

        assertThat(note(targets.minCut(request(MissionBand.easy, MissionSection.first))))
                .isEqualTo(MissionNoteTarget.builder().to(10).cut(104).build());
        assertThat(note(targets.minCut(request(MissionBand.medium, MissionSection.first))))
                .isEqualTo(MissionNoteTarget.builder().to(10).cut(112).build());
    }

    @Test
    void worstSectionIsWhereEveryonesCutsAreLowestAndTheCutIsYourOwn() {
        givenPb(i -> 109);
        List<byte[]> players = Stream.generate(() -> RecordedPlays.cuts(RecordedPlays.NOTES,
                i -> i >= 30 && i < 50 ? 100 : 112)).limit(5).toList();
        when(playRepository.findLatestCutsPerPlayer(eq(difficulty.getId()), anyInt()))
                .thenReturn(players, players.subList(0, 4));

        assertThat(note(targets.minCut(request(MissionBand.easy, MissionSection.worst))))
                .isEqualTo(MissionNoteTarget.builder().from(30).to(50).cut(109).startsAt(30.0).endsAt(49.0).build());
        assertThat(targets.minCut(request(MissionBand.easy, MissionSection.worst))).isNull();
    }

    @ParameterizedTest(name = "{0} -> notes {1} to {2}, {3}")
    @CsvSource({ "medium, 0, 40, 110.01", "hard, 40, 80, 112.01" })
    void halvesStartWithTheWeakerOne(MissionBand band, int from, int to, double average) {
        givenPb(i -> i < 40 ? 110 : 112);

        assertThat(note(targets.halfPb(request(band, null))))
                .isEqualTo(MissionNoteTarget.builder().from(from).to(to).average(average).build());
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "easy, 105.01", "extreme, 106.01" })
    void weakSpotIsThePatternYouLoseMoreOnThanOnYourOtherNotes(MissionBand band, double average) {
        givenPb(i -> i % 2 == 0 ? 105 : 113);

        MissionNoteTarget target = note(targets.weakSpot(request(band, null)));

        assertThat(target).isEqualTo(MissionNoteTarget.builder().to(RecordedPlays.NOTES)
                .pattern(ChartPattern.OUTER_LANE).pbAverage(105.0).average(average).build());
    }

    @Test
    void whatTheMapMakesHardForEveryoneIsNotAWeakSpot() {
        givenPb(i -> i % 2 == 0 ? 105 : 113);
        byte[] difficulties = new byte[RecordedPlays.NOTES];
        IntStream.range(0, RecordedPlays.NOTES).forEach(i -> difficulties[i] = (byte) (i % 2 == 0 ? 200 : 10));
        when(noteDifficultyService.find(difficulty.getId())).thenReturn(Optional.of(difficulties));

        assertThat(targets.weakSpot(request(MissionBand.easy, null))).isNull();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "easy, 0.9513", "hard, 0.9565", "extreme, 0.96" })
    void accFloorGoesFromUnderYourPbToOverItOnExtreme(MissionBand band, double acc) {
        givenPb(i -> 110);

        assertThat(mission(targets.accFloor(request(band, null))).getTargetAcc()).isEqualTo(acc);
    }

    @Test
    void trailingIsOnlyExtremeAndAsksForLessThanTheWholePb() {
        givenPb(i -> i < 40 ? 100 : 115);

        assertThat(mission(targets.trailingPb(request(MissionBand.extreme, null))).getTargetAcc()).isEqualTo(0.9419);
        assertThat(targets.trailingPb(request(MissionBand.hard, null))).isNull();
    }

    @Test
    void aPbThatWasAheadAtHalftimeIsNoTrailingMission() {
        givenPb(i -> i < 40 ? 115 : 100);

        assertThat(targets.trailingPb(request(MissionBand.extreme, null))).isNull();
    }

    @ParameterizedTest(name = "{0} -> {1}")
    @CsvSource({ "easy, 101", "medium, 102", "hard, 104", "extreme, 105" })
    void lastNotesSkipAStepBetweenMediumAndHard(MissionBand band, int cut) {
        givenPb(i -> i >= 70 ? 101 + i - 70 : 115);

        assertThat(note(targets.minCut(request(band, MissionSection.last))).cut()).isEqualTo(cut);
    }

    @Test
    void cutsAreTheMedianPlayTimesTheRolledPlays() {
        when(playRepository.findRecentCuts(any(), any(), any(), any())).thenReturn(
                List.of(perfect(10), perfect(43), perfect(80)), List.of(perfect(10), perfect(43)));
        when(pace.completedPlays(any())).thenReturn(4);

        assertThat(mission(targets.cuts115(request(MissionBand.medium, null))).getTargetCount()).isEqualTo(170);
        assertThat(targets.cuts115(request(MissionBand.medium, null))).isNull();
    }

    @Test
    void playersWithoutARecordedPbGetAnotherMission() {
        when(playRepository.findNormalSpeedPbTimes(any(), any(), any(), anyLong(), any())).thenReturn(List.of());

        assertThat(targets.halfPb(request(MissionBand.easy, null))).isNull();
    }

    private static byte[] perfect(int cuts) {
        return RecordedPlays.cuts(RecordedPlays.NOTES, i -> i < cuts ? 115 : 110);
    }

    private void givenPb(IntUnaryOperator points) {
        Play play = RecordedPlays.play(difficulty, PlayEndType.completed, points).build();
        when(playRepository.findNormalSpeedPbTimes(eq(42L), eq(category.getId()), any(), anyLong(), any()))
                .thenReturn(List.of(play.getEndedAt()));
        when(playRepository.findById(new Play.Key(42L, play.getEndedAt()))).thenReturn(Optional.of(play));
        when(difficultyRepository.findById(difficulty.getId())).thenReturn(Optional.of(difficulty));
        when(noteLayoutService.findChart(difficulty.getId())).thenReturn(Optional.of(RecordedPlays.CHART));
    }

    private MissionRequest request(MissionBand band, MissionSection section) {
        MissionTemplate template = MissionTemplate.builder()
                .eventTargets(EventMissionTargets.builder().section(section).build()).build();
        MissionDraw draw = new MissionDraw(new MissionAssignmentContext(42L, List.of(), Map.of(), Map.of()),
                Instant.EPOCH, MissionPool.weekly, new Random(1), null, null);
        return new MissionRequest(draw, template, category, band, 50.0);
    }

    private static UserMission mission(MissionTarget target) {
        return target.aim().apply(UserMission.builder()).build();
    }

    private static MissionNoteTarget note(MissionTarget target) {
        return mission(target).getNoteTarget();
    }
}
