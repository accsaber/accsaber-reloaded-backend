package com.accsaber.backend.service.coach;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.service.score.NoteLosses;
import com.accsaber.backend.util.pattern.ChartPattern;
import com.accsaber.backend.util.pattern.ChartSwing;
import com.accsaber.backend.util.pattern.SwingStep;

final class CoachAdvice {

    private static final double CHEESED_DEGREES = 25;
    private static final int MIN_BIASED_NOTES = 5;
    private static final double CLOSE_SECONDS = 0.4;

    private final CoachRun run;
    private final PatternNotes patterns;

    CoachAdvice(CoachRun run, PatternNotes patterns) {
        this.run = run;
        this.patterns = patterns;
    }

    String on(ChartPattern pattern, Integer hand, int[] notes) {
        return switch (pattern) {
            case OUTER_LANE -> mostlyStraight(notes)
                    ? "Cheese the angle on the ups and downs! One direct swing, diagonally outward, so you don't "
                            + "have to circle."
                    : CoachTips.of(pattern);
            case OUTER_LANE_UP, OUTER_LANE_DOWN ->
                CoachTips.of(outwardTilt(notes) >= CHEESED_DEGREES ? ChartPattern.OUTER_LANE : pattern);
            case TOP_ROW_DOWNCUT -> topRowDowncuts(notes);
            case INNER_CROSSOVER, OUTER_CROSSOVER -> crossovers(pattern, notes);
            case PALM_DOWN -> palmDowns(notes);
            case STACK -> mostly(notes, step -> step.swing().isOuterLane())
                    ? "You can't angle cheese outer lane stacks. Move your body towards the outer lane and treat the "
                            + "stack as one swing on the furthest note."
                    : CoachTips.of(pattern);
            case DOUBLE -> new CoachDoubles(run, patterns).advice(notes);
            case PALM_UP, WRISTROLL, ROLL_90 -> new CoachWrists(run, patterns).advice(pattern, hand);
            default -> CoachTips.of(pattern);
        };
    }

    private boolean mostly(int[] notes, Predicate<SwingStep> wanted) {
        List<SwingStep> steps = patterns.stepsOn(notes);
        return 2 * steps.stream().filter(wanted).count() > steps.size();
    }

    private String crossovers(ChartPattern pattern, int[] notes) {
        return mostly(notes, step -> step.previous() != null
                && step.swing().time() - step.previous().time() < CLOSE_SECONDS)
                        ? "Most of these come right after the last note, so go for an ample, relaxed swing and move "
                                + "your body with it."
                        : CoachTips.of(pattern);
    }

    private String palmDowns(int[] notes) {
        if (mostly(notes, step -> step.previous() != null && step.previous().isPalmUp())) {
            return "Go straight from the palm up into these, all in one motion.";
        }
        return mostly(notes, step -> step.previous() != null && step.previous().isHorizontal())
                ? "You're coming from a horizontal on most of these, so hit them horizontally too."
                : CoachTips.of(ChartPattern.PALM_DOWN);
    }

    private String topRowDowncuts(int[] notes) {
        if (losesPreSwing(notes)) {
            return "Give yourself a good swing angle towards them, most of what you lose here is the swing before the "
                    + "note.";
        }
        double bias = run.hasSwings() ? CutSides.bias(IntStream.of(notes).mapToObj(run.notes()::get)
                .filter(CutSides::isUpOrDown), MIN_BIASED_NOTES) : 0;
        return bias == 0 ? CoachTips.of(ChartPattern.TOP_ROW_DOWNCUT)
                : "You're hitting these " + Math.round(Math.abs(bias)) + " mm too far " + (bias < 0 ? "left" : "right")
                        + ". Reset to the center of your body, then cut them straight.";
    }

    private boolean mostlyStraight(int[] notes) {
        int[] upsAndDowns = IntStream.of(notes).filter(note -> {
            PlayNoteResponse cut = run.notes().get(note);
            return CutSides.isOuterLane(cut) && CutSides.isUpOrDown(cut);
        }).toArray();
        return run.hasSwings() && 2 * upsAndDowns.length >= notes.length
                && outwardTilt(upsAndDowns) < CHEESED_DEGREES;
    }

    private double outwardTilt(int[] notes) {
        return run.hasSwings() ? IntStream.of(notes).mapToDouble(note -> {
            PlayNoteResponse cut = run.notes().get(note);
            boolean outwardIsClockwise = cut.hand() == 1 == (cut.direction() == ChartSwing.UP);
            return outwardIsClockwise ? -cut.swing().angle() : cut.swing().angle();
        }).average().orElse(0) : 0;
    }

    private boolean losesPreSwing(int[] notes) {
        double preSwing = IntStream.of(notes).map(note -> NoteLosses.MAX_PRE - run.notes().get(note).pre()).sum();
        double all = IntStream.of(notes).mapToDouble(run::lost).sum() * NoteLosses.MAX_POINTS / 100;
        return preSwing > all / 2;
    }
}
