package com.accsaber.backend.util.pattern;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

class ChartFlowTest {

    private static final int RIGHT = 1;
    private static final int LEFT = 0;

    @Test
    void joinTheClubHasAPalmUpItsFollowUpAndTwoWristrolls() {
        List<SwingStep> steps = read(note(48.6, 3, 1, 5), note(49.0, 1, 0, 6), note(49.4, 3, 1, 3),
                note(49.8, 1, 2, 4), note(50.4, 3, 0, 7), note(50.8, 1, 0, 6), note(51.0, 2, 1, 5),
                note(51.4, 1, 0, 6), note(51.8, 2, 2, 0), note(52.4, 2, 0, 1), note(52.6, 2, 2, 0),
                note(53.2, 3, 0, 1), note(53.4, 3, 1, 0), note(53.8, 1, 0, 6), note(54.4, 3, 0, 7));

        assertThat(times(steps, ChartPattern.PALM_UP)).containsExactly(49.8);
        assertThat(times(steps, ChartPattern.WRISTROLL)).containsExactly(50.8, 54.4);
        assertThat(rolls(steps)).doesNotContain(49.4, 50.4);
    }

    @Test
    void lushLifeRollsAndHocusPocusDoesNot() {
        assertThat(times(read(note(15.83, 2, 2, 5), note(16.75, 1, 0, 6), note(17.05, 3, 0, 7)),
                ChartPattern.WRISTROLL)).containsExactly(17.05);
        List<SwingStep> hocusPocus = read(note(18.92, 1, 0, 1), note(19.38, 2, 2, 0), note(19.85, 3, 1, 7),
                note(20.31, 1, 2, 4));
        assertThat(times(hocusPocus, ChartPattern.PALM_UP)).isEmpty();
        assertThat(rolls(hocusPocus)).isEmpty();
    }

    @Test
    void horizontalIntoAStraightDownIsANormalNote() {
        List<SwingStep> hypnotize = ChartFlow.read(List.of(new TimedNote(42.19, LEFT, 2, 1, 3),
                new TimedNote(42.19, LEFT, 3, 1, 3), new TimedNote(42.66, LEFT, 0, 1, 2),
                new TimedNote(43.13, LEFT, 0, 0, 1), new TimedNote(43.36, LEFT, 1, 2, 0)));

        assertThat(rolls(hypnotize)).isEmpty();
        assertThat(times(hypnotize, ChartPattern.STACK)).containsExactly(42.19);
    }

    @Test
    void crossoversAreTheTwoLanesOfTheOtherHand() {
        List<SwingStep> steps = ChartFlow.read(IntStream.range(0, 8)
                .mapToObj(i -> new TimedNote(i, i / 4, i % 4, 0, i % 2)).toList());

        assertThat(times(steps, ChartPattern.CROSSOVER)).containsExactly(2.0, 3.0, 4.0, 5.0);
        assertThat(times(steps, ChartPattern.INNER_CROSSOVER)).containsExactly(2.0, 5.0);
        assertThat(times(steps, ChartPattern.OUTER_CROSSOVER)).containsExactly(3.0, 4.0);
    }

    @Test
    void stacksTowersAndWindowsNeverOverlap() {
        List<SwingStep> steps = read(note(1, 2, 0, 1), note(1, 2, 1, 1), note(2, 2, 0, 0), note(2, 2, 1, 0),
                note(2, 2, 2, 0), note(3, 2, 0, 1), note(3, 2, 2, 1));

        assertThat(times(steps, ChartPattern.STACK)).containsExactly(1.0);
        assertThat(times(steps, ChartPattern.TOWER)).containsExactly(2.0);
        assertThat(times(steps, ChartPattern.WINDOW)).containsExactly(3.0);
    }

    private static TimedNote note(double time, int x, int y, int direction) {
        return new TimedNote(time, RIGHT, x, y, direction);
    }

    private static List<SwingStep> read(TimedNote... notes) {
        return ChartFlow.read(List.of(notes));
    }

    private static List<Double> times(List<SwingStep> steps, ChartPattern pattern) {
        return pattern.stepsIn(steps).map(step -> step.swing().time()).toList();
    }

    private static List<Double> rolls(List<SwingStep> steps) {
        return Stream.of(ChartPattern.WRISTROLL, ChartPattern.ROLL_90, ChartPattern.ROLL_135)
                .flatMap(pattern -> times(steps, pattern).stream())
                .toList();
    }
}
