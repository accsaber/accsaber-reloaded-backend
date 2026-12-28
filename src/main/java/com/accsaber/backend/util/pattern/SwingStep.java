package com.accsaber.backend.util.pattern;

import static com.accsaber.backend.util.pattern.ChartSwing.DOWN;
import static com.accsaber.backend.util.pattern.ChartSwing.DOWN_IN;
import static com.accsaber.backend.util.pattern.ChartSwing.DOWN_OUT;
import static com.accsaber.backend.util.pattern.ChartSwing.IN;
import static com.accsaber.backend.util.pattern.ChartSwing.UP;
import static com.accsaber.backend.util.pattern.ChartSwing.UP_IN;

public record SwingStep(ChartSwing swing, ChartSwing previous, ChartSwing beforePrevious, ChartSwing next, ChartSwing other,
        boolean stream, boolean oddRhythm) {

    private static final double FAST_SECONDS = 0.25;
    private static final double BIG_TRAVEL = 2.2;
    private static final int OTHER_SIDE = 3;

    boolean isRoll() {
        return previous != null && !previous.dot() && !swing.dot() && previous.downSwing() != swing.downSwing()
                && turn() > 45 && !(rests(previous) && isFlat(swing)) && !(rests(swing) && isFlat(previous));
    }

    int turn() {
        return Math.abs(swing.roll() - previous.roll());
    }

    boolean isWristroll() {
        return isRoll() && swing.pointsTo(DOWN_IN, DOWN_OUT) && previous.pointsTo(DOWN_IN, DOWN_OUT)
                && swing.direction() != previous.direction() && swing.y() == 0 && previous.y() < 2;
    }

    private static boolean rests(ChartSwing swing) {
        return swing.pointsTo(UP, DOWN) && swing.roll() == 0;
    }

    private static boolean isFlat(ChartSwing swing) {
        return swing.isSideways() && swing.roll() == 90;
    }

    boolean isReset() {
        return previous != null && previous.downSwing() == swing.downSwing();
    }

    boolean changesLane() {
        return previous != null && Math.abs(previous.last().x() - swing.x()) >= 2;
    }

    boolean changesRow() {
        return previous != null && Math.abs(previous.last().y() - swing.y()) >= 2;
    }

    boolean travelsFar() {
        if (previous == null) {
            return false;
        }
        double[] exit = ChartSwing.cut(previous.direction());
        double[] entry = ChartSwing.cut(swing.direction());
        return Math.hypot(previous.last().x() + exit[0] - swing.x() + entry[0],
                previous.last().y() + exit[1] - swing.y() + entry[1]) >= BIG_TRAVEL;
    }

    boolean isFlick() {
        return isFast(previous, swing) && !isInARun();
    }

    boolean isBurst() {
        return isFast(previous, swing) && isInARun();
    }

    private boolean isInARun() {
        return isFast(beforePrevious, previous) || isFast(swing, next);
    }

    private static boolean isFast(ChartSwing from, ChartSwing to) {
        return from != null && to != null && to.time() - from.time() <= FAST_SECONDS;
    }

    boolean isShrado() {
        return previous != null && previous.pointsTo(DOWN_OUT) && swing.pointsTo(UP)
                && Math.abs(previous.x() - swing.x()) >= 2;
    }

    boolean isDouble() {
        return other != null;
    }

    boolean isHandclap() {
        return isDouble() && swing.pointsTo(IN, UP_IN, DOWN_IN) && other.pointsTo(IN, UP_IN, DOWN_IN);
    }

    boolean crossesHands() {
        return isDouble() && swing.x() + other.x() < OTHER_SIDE;
    }
}
