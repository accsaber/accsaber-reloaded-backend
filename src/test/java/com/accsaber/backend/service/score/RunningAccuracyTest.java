package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.util.ChartNote;

class RunningAccuracyTest {

    private static final NoteCut PERFECT = new NoteCut(ScoreType.normal, 70, 15, 30, null);
    private static final NoteCut MISS = new NoteCut(ScoreType.miss, 0, 0, 0, null);
    private static final List<ChartNote> NOTES = IntStream.range(0, 20)
            .mapToObj(beat -> new ChartNote(beat, 1, 0, 0, 1)).toList();
    private static final int MAX_SCORE = 115 * (1 + 4 * 2 + 8 * 4 + 7 * 8);

    @Test
    void fullComboOfPerfectCutsIsTheMaxScore() {
        assertThat(RunningAccuracy.maxScores(641)[640]).isEqualTo(582_475);
        assertThat(last(Collections.nCopies(20, PERFECT), List.of())).isEqualTo(1);
    }

    @Test
    void missHalvesTheMultiplierUntilTheComboIsBack() {
        List<NoteCut> cuts = new ArrayList<>(Collections.nCopies(20, PERFECT));
        cuts.set(15, MISS);

        assertThat(last(cuts, List.of()) * MAX_SCORE)
                .isCloseTo(MAX_SCORE - 115 * (8 + 4 * 4), within(0.001));
    }

    @Test
    void hitBombOrWallHalvesTheMultiplierWithoutLosingANote() {
        assertThat(last(Collections.nCopies(20, PERFECT), List.of(new ChartNote(15.5f, 0, 0, 0, 0))) * MAX_SCORE)
                .isCloseTo(MAX_SCORE - 115 * 4 * 4, within(0.001));
    }

    @Test
    void streakEndsOnAWorseCutAndTheComboOnlyOnAMistake() {
        List<NoteCut> cuts = new ArrayList<>(Collections.nCopies(20, PERFECT));
        cuts.set(2, new NoteCut(ScoreType.normal, 70, 14, 30, null));
        cuts.set(3, new NoteCut(ScoreType.normal, 69, 15, 30, null));
        cuts.set(12, MISS);

        RunningAccuracy play = running(cuts, List.of());
        assertThat(play.maxCombo()).isEqualTo(12);
        assertThat(play.streak115()).isEqualTo(8);
        assertThat(play.streaks()[114]).isEqualTo(2);

        RunningAccuracy bombed = running(cuts, List.of(new ChartNote(9.5f, 0, 0, 0, 0)));
        assertThat(bombed.maxCombo()).isEqualTo(10);
        assertThat(bombed.streak115()).isEqualTo(7);
    }

    @Test
    void fullMultiplierStartsOnTheFourteenthNoteOfAComboAndLaterAfterAMiss() {
        List<NoteCut> cuts = new ArrayList<>(Collections.nCopies(20, PERFECT));
        assertThat(running(cuts, List.of()).fullMultiplierFrom()).isEqualTo(13);

        cuts.set(3, MISS);
        assertThat(running(cuts, List.of()).fullMultiplierFrom()).isGreaterThan(13);
    }

    private static double last(List<NoteCut> cuts, List<ChartNote> comboBreaks) {
        return running(cuts, comboBreaks).accuracies()[cuts.size() - 1];
    }

    private static RunningAccuracy running(List<NoteCut> cuts, List<ChartNote> comboBreaks) {
        return RunningAccuracy.of(NOTES, cuts, comboBreaks, RunningAccuracy.maxScores(NOTES.size()));
    }
}
