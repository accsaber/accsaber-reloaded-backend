package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Swing;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;

class NoteMotionTest {

    private static final int FRAMES = 201;
    private static final int RIGHT_X = 8;
    private static final int HEAD_X = 15;
    private static final int HEAD_Z = 17;

    private final float[][] channels = standingStill();

    @Test
    void hiltDistanceComesFromTheTimingTheNoteSpeedAndTheHead() {
        fill(HEAD_Z, 0.1f);

        assertThat(measure(List.of(note(0.5, 2, 0)), 14.0).reach()[0]).isCloseTo(100, within(0.01));
        assertThat(measure(List.of(note(0.5, 2, 50)), 14.0).reach()[0]).isCloseTo(170, within(0.01));
        assertThat(measure(List.of(note(0.5, 2, 0)), null).reach()[0]).isNaN();
    }

    @Test
    void leanIsTowardTheSideOfTheNote() {
        channels[HEAD_X][100] = 0.05f;
        List<PlayNoteResponse> notes = List.of(note(0.5, 3, 0), note(1, 3, 0), note(1, 0, 0), note(1.5, 3, 0),
                note(1.8, 3, 0));

        assertThat(measure(notes, null).lean()).containsExactly(new double[] { 0, 5, -5, 0, 0 }, within(0.01));
    }

    @Test
    void wideSwingIsMeasuredPastBothNotes() {
        channels[RIGHT_X][75] = 0.5f;
        channels[RIGHT_X][100] = 0.4f;

        double[] width = measure(List.of(note(0.5, 2, 0), note(1, 3, 0), miss(1.2), note(1.5, 2, 0)), null).width();

        assertThat(width[1]).isCloseTo(10, within(0.01));
        assertThat(width[0]).isNaN();
        assertThat(width[3]).isNaN();
    }

    @Test
    void leftHandedPlayerIsReadMirrored() {
        channels[HEAD_X][100] = 0.05f;
        ReplayMotion mirrored = new ReplayMotion(true, null, false, channels, null);
        List<PlayNoteResponse> notes = List.of(note(0.5, 0, 0), note(1, 0, 0), note(1.5, 0, 0));

        assertThat(NoteMotion.of(notes, mirrored, null).lean()[1]).isCloseTo(5, within(0.01));
    }

    private NoteMotion measure(List<PlayNoteResponse> notes, Double noteSpeed) {
        return NoteMotion.of(notes, new ReplayMotion(false, null, false, channels, null), noteSpeed);
    }

    private static PlayNoteResponse note(double time, int x, int timing) {
        return new PlayNoteResponse(time, time, 1, x, 0, 1, ScoreType.normal, 70, 15, 30,
                new Swing(0.0, 0.0, 100, 60, timing, 2500));
    }

    private static PlayNoteResponse miss(double time) {
        return new PlayNoteResponse(time, time, 1, 2, 0, 1, ScoreType.miss, null, null, null, null);
    }

    private static float[][] standingStill() {
        float[][] still = new float[24][FRAMES];
        for (int i = 0; i < FRAMES; i++) {
            still[0][i] = i / 100f;
            still[7][i] = 1;
            still[14][i] = 1;
            still[RIGHT_X][i] = 0.3f;
            still[23][i] = 1.8f;
        }
        return still;
    }

    private void fill(int channel, float value) {
        Arrays.fill(channels[channel], value);
    }
}
