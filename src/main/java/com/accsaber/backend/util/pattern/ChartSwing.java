package com.accsaber.backend.util.pattern;

import java.util.List;

import com.accsaber.backend.util.ChartNote;

public record ChartSwing(int hand, double time, List<Note> notes, boolean dot, int direction, boolean downSwing, int roll) {

    public static final int UP = 0;
    public static final int DOWN = 1;
    static final int IN = 2;
    static final int OUT = 3;
    static final int UP_IN = 4;
    static final int UP_OUT = 5;
    static final int DOWN_IN = 6;
    static final int DOWN_OUT = 7;
    static final int DOT = 8;
    private static final int OUTER_COLUMN = 3;
    private static final int INNER_COLUMN = 2;

    private static final double[][] CUTS = { { 0, 1 }, { 0, -1 }, { -1, 0 }, { 1, 0 }, { -1, 1 }, { 1, 1 },
            { -1, -1 }, { 1, -1 } };
    private static final int LANES = 3;
    private static final double STACK_SECONDS = 0.002;
    private static final int OFF_THE_ARROW = 67;

    public record Note(int index, double time, int x, int y, int direction) {

        static Note of(int index, TimedNote note) {
            return note.hand() == 0
                    ? new Note(index, note.time(), LANES - note.x(), note.y(), ChartNote.mirrored(note.direction()))
                    : new Note(index, note.time(), note.x(), note.y(), Math.clamp(note.direction(), 0, DOT));
        }
    }

    static double[] cut(int direction) {
        return CUTS[direction];
    }

    static int degreesBetween(double[] a, double[] b) {
        double cosine = (a[0] * b[0] + a[1] * b[1]) / (Math.hypot(a[0], a[1]) * Math.hypot(b[0], b[1]));
        return (int) Math.round(Math.toDegrees(Math.acos(Math.clamp(cosine, -1, 1))));
    }

    static int closestDirection(double[] line) {
        int closest = 0;
        for (int direction = 1; direction < CUTS.length; direction++) {
            if (degreesBetween(line, CUTS[direction]) < degreesBetween(line, CUTS[closest])) {
                closest = direction;
            }
        }
        return closest;
    }

    ChartSwing withWrist(boolean down, int wristRoll) {
        return new ChartSwing(hand, time, notes, dot, direction, down, wristRoll);
    }

    public Note first() {
        return notes.getFirst();
    }

    Note last() {
        return notes.getLast();
    }

    int x() {
        return first().x();
    }

    int y() {
        return first().y();
    }

    public boolean pointsTo(int... directions) {
        if (dot) {
            return false;
        }
        for (int wanted : directions) {
            if (direction == wanted) {
                return true;
            }
        }
        return false;
    }

    boolean isDiagonal() {
        return direction >= UP_IN;
    }

    public boolean isHorizontal() {
        return direction == IN || direction == OUT;
    }

    public boolean isOuterLane() {
        return x() == OUTER_COLUMN;
    }

    boolean isInnerLane() {
        return x() == INNER_COLUMN;
    }

    boolean isCrossover() {
        return x() < INNER_COLUMN;
    }

    public boolean isPalmUp() {
        return downSwing && pointsTo(UP_IN, UP_OUT);
    }

    boolean isSlider() {
        double start = notes.stream().mapToDouble(Note::time).min().orElseThrow();
        double end = notes.stream().mapToDouble(Note::time).max().orElseThrow();
        return end - start > STACK_SECONDS;
    }

    boolean isStack() {
        return notes.size() == 2 && isInLine() && !hasGap();
    }

    boolean isTower() {
        return notes.size() > 2 && isInLine();
    }

    boolean isWindow() {
        return notes.size() == 2 && isInLine() && hasGap();
    }

    private boolean isInLine() {
        return !isSlider() && degreesBetween(line(), CUTS[direction]) < OFF_THE_ARROW;
    }

    private boolean hasGap() {
        return Math.max(Math.abs(line()[0]), Math.abs(line()[1])) > 1;
    }

    private double[] line() {
        return new double[] { last().x() - first().x(), last().y() - first().y() };
    }
}
