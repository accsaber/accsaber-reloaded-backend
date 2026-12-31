package com.accsaber.backend.service.coach;

import java.util.Arrays;
import java.util.OptionalDouble;
import java.util.stream.DoubleStream;

import com.accsaber.backend.util.pattern.ChartPattern;
import com.accsaber.backend.util.pattern.ChartSwing;
import com.accsaber.backend.util.pattern.SwingStep;

final class CoachWrists {

    private static final int MIN_DOWNS = 10;
    private static final double PALM_IS_UP = 60;
    private static final double HALF = 0.5;

    private final CoachRun run;
    private final PatternNotes patterns;

    CoachWrists(CoachRun run, PatternNotes patterns) {
        this.run = run;
        this.patterns = patterns;
    }

    String advice(ChartPattern pattern, Integer hand) {
        OptionalDouble turned = run.motion() == null ? OptionalDouble.empty()
                : middle(pattern.stepsIn(patterns.steps()).filter(step -> hand == null || step.swing().hand() == hand)
                        .mapToDouble(step -> pattern == ChartPattern.PALM_UP ? fromDown(step.swing())
                                : turned(step)));
        if (turned.isEmpty()) {
            return CoachTips.of(pattern);
        }
        if (pattern == ChartPattern.PALM_UP) {
            return turned.getAsDouble() >= PALM_IS_UP
                    ? "You're already turning your palm up, nice! Now bring your arm towards the opposite side of your "
                            + "face and move your body to make room for it."
                    : "You're hitting these horizontally. Cheese the angle for now and slowly get used to turning your "
                            + "palm up, like if you're receiving something.";
        }
        return turned.getAsDouble() >= HALF ? CoachTips.of(pattern)
                : "You're barely rotating your wrist here. It works if you cheese the angle well, but rotating more is "
                        + "the stricter way to hit them.";
    }

    private double turned(SwingStep step) {
        int asked = step.swing().roll() - step.previous().roll();
        return difference(rollOf(step.swing()), rollOf(step.previous())) / asked;
    }

    private double fromDown(ChartSwing swing) {
        double[] downs = patterns.steps().stream().map(SwingStep::swing)
                .filter(other -> other.hand() == swing.hand() && other.pointsTo(ChartSwing.DOWN) && other.downSwing())
                .mapToDouble(this::rollOf).filter(roll -> !Double.isNaN(roll)).toArray();
        if (downs.length < MIN_DOWNS) {
            return Double.NaN;
        }
        double usual = Math.toDegrees(Math.atan2(
                Arrays.stream(downs).map(roll -> Math.sin(Math.toRadians(roll))).sum(),
                Arrays.stream(downs).map(roll -> Math.cos(Math.toRadians(roll))).sum()));
        return difference(rollOf(swing), usual);
    }

    private double rollOf(ChartSwing swing) {
        return run.motion().roll()[swing.first().index()];
    }

    private static double difference(double degrees, double from) {
        return ((degrees - from + 540) % 360 + 360) % 360 - 180;
    }

    private static OptionalDouble middle(DoubleStream values) {
        double[] sorted = values.filter(value -> !Double.isNaN(value)).sorted().toArray();
        return sorted.length == 0 ? OptionalDouble.empty() : OptionalDouble.of(sorted[sorted.length / 2]);
    }
}
