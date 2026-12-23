package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.service.score.PlayRecording.NoteEvent;
import com.accsaber.backend.service.score.PlayRecording.Step;
import com.accsaber.backend.util.ChartNote;

class PlayRecordingTest {

    @Test
    void cutLandsWhereTheOffsetSaysItDid() {
        NoteEvent hit = PlayRecordings.recording(false).notes().getFirst();

        assertThat(hit.note()).isEqualTo(new ChartNote(2, 1, 0, 0, 1));
        assertThat(hit.time()).isEqualTo(0.99f);
        assertThat(hit.cut().saber().point()).containsExactly(new float[] { -0.34f, 0.85f, 1 }, within(1e-6f));
    }

    @Test
    void leftHandedPlayKeepsTheSideItWasPlayedOn() {
        NoteEvent hit = PlayRecordings.recording(true).notes().getFirst();

        assertThat(hit.note()).isEqualTo(new ChartNote(2, 2, 0, 1, 1));
        assertThat(hit.cut().saber().point()).containsExactly(new float[] { 0.26f, 0.85f, 1 }, within(1e-6f));
    }

    @Test
    void mistakesCostComboAndEnergyAndWallsOnlyCombo() {
        PlayRecording play = PlayRecordings.recording(false);

        assertThat(play.steps()).extracting(Step::time).containsExactly(0.99f, 1.5f, 2.15f, 2.5f, 3f);
        assertThat(play.steps()).extracting(Step::score).containsOnly(113);
        assertThat(play.steps()).extracting(Step::combo).containsExactly(1, 0, 0, 0, 0);
        assertThat(play.steps()).extracting(step -> Math.round(step.energy() * 100))
                .containsExactly(51, 36, 21, 21, 6);
        assertThat(play.walls()).containsExactly(play.steps().get(3));
    }
}
