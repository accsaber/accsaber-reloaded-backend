package com.accsaber.backend.service.coach;

import java.util.List;
import java.util.Optional;
import java.util.function.IntToDoubleFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;

final class CoachMovement {

    private static final double FAR_CM = 75;
    private static final double GOOD_REACH_CM = 65;
    private static final double CENTER_KEPT_PER_10_CM = 0.95;
    private static final double EARLY_MS = 20;
    private static final double GOOD_EARLY_MS = 10;
    private static final double CENTER_KEPT_PER_10_MS = 0.93;
    private static final double UNSTEADY_MS = 20;
    private static final double GOOD_SPREAD_MS = 15;
    private static final double CENTER_KEPT_PER_10_MS_OF_SPREAD = 0.87;
    private static final double STILL_CM = 2.5;
    private static final double GOOD_LEAN_CM = 8;
    private static final double CENTER_KEPT_PER_10_CM_OF_LEAN = 0.92;
    private static final double WIDE_CM = 6;
    private static final double GOOD_WIDTH_CM = 4;
    private static final double CENTER_KEPT_PER_10_CM_OF_WIDTH = 0.976;
    private static final double SHAKY_CENTER_PERCENT = 2.2;
    private static final int OUTER_COLUMN = 3;
    private static final String HILT_ADVICE = "Let the notes come closer and hit them with the hilt. The closer they "
            + "are to your body, the easier it is to hit them accurately.";

    private final CoachRun run;

    private CoachMovement(CoachRun run) {
        this.run = run;
    }

    static List<Ranked> find(CoachRun run) {
        if (!run.hasSwings()) {
            return List.of();
        }
        CoachMovement movement = new CoachMovement(run);
        return Stream.of(movement.hilt(), movement.timing(), movement.body(), movement.wideArm(0),
                movement.wideArm(1)).flatMap(Optional::stream).toList();
    }

    private Optional<Ranked> hilt() {
        int[] notes = measured(run.hits(note -> true), run.motion() == null ? note -> Double.NaN
                : note -> run.motion().reach()[note]);
        if (notes.length == 0) {
            return early();
        }
        double reach = average(notes, note -> run.motion().reach()[note]);
        return notes.length < CoachHabits.MIN_NOTES || reach < FAR_CM ? Optional.empty()
                : Optional.of(run.habit("HILT", null, "You're hitting your notes " + Math.round(reach)
                        + " cm away from your hands on average. The best players are around "
                        + Math.round(GOOD_REACH_CM) + " cm.",
                        HILT_ADVICE, saved(notes, CENTER_KEPT_PER_10_CM, reach - GOOD_REACH_CM), notes));
    }

    private Optional<Ranked> early() {
        int[] notes = run.hits(note -> true);
        double early = run.timing(notes).mean();
        return notes.length < CoachHabits.MIN_NOTES || early < EARLY_MS ? Optional.empty()
                : Optional.of(run.habit("HILT", null, "You're hitting your notes " + Math.round(early) + " ms early on "
                        + "average, with the tip of your saber.", HILT_ADVICE,
                        saved(notes, CENTER_KEPT_PER_10_MS, early - GOOD_EARLY_MS), notes));
    }

    private Optional<Ranked> timing() {
        int[] notes = run.hits(note -> true);
        double spread = Math.sqrt(run.timing(notes).variance());
        return notes.length < CoachHabits.MIN_NOTES || spread < UNSTEADY_MS ? Optional.empty()
                : Optional.of(run.habit("TIMING", null, "Your timing is all over the place, it moves around by "
                        + Math.round(spread) + " ms. The best players stay around " + Math.round(GOOD_SPREAD_MS)
                        + " ms.", "Raise the volume of the music. Almost all maps in AccSaber are timed to it and it "
                                + "helps a lot with this.",
                        saved(notes, CENTER_KEPT_PER_10_MS_OF_SPREAD, spread - GOOD_SPREAD_MS), notes));
    }

    private Optional<Ranked> body() {
        if (run.motion() == null) {
            return Optional.empty();
        }
        int[] notes = measured(run.hits(note -> run.notes().get(note).x() % OUTER_COLUMN == 0),
                note -> run.motion().lean()[note]);
        double lean = average(notes, note -> run.motion().lean()[note]);
        if (notes.length < CoachHabits.MIN_NOTES || lean >= STILL_CM) {
            return Optional.empty();
        }
        String moved = lean < 1 ? "Your body stays still on the outer lane notes."
                : "Your body only moved " + Math.round(lean) + " cm towards the outer lane notes.";
        return Optional.of(run.habit("BODY", null, moved, "Move your body a little towards the note, you have the time "
                + "for it! It's way easier to hit when it's close to you.",
                saved(notes, CENTER_KEPT_PER_10_CM_OF_LEAN, GOOD_LEAN_CM - lean), notes));
    }

    private Optional<Ranked> wideArm(int hand) {
        if (run.motion() == null) {
            return Optional.empty();
        }
        int[] notes = measured(run.hitsOf(hand), note -> run.motion().width()[note]);
        double width = average(notes, note -> run.motion().width()[note]);
        boolean shaky = run.centerLost(run.hits(note -> true)) >= SHAKY_CENTER_PERCENT;
        return notes.length < CoachHabits.MIN_NOTES || width < WIDE_CM || !shaky ? Optional.empty()
                : Optional.of(run.habit("ARM", hand, "Your " + CoachTexts.hand(hand) + " hand swings out "
                        + Math.round(width) + " cm further than it needs to.",
                        "Keep your arm in, wide circles cost you precision.",
                        saved(notes, CENTER_KEPT_PER_10_CM_OF_WIDTH, width - GOOD_WIDTH_CM), notes));
    }

    private double saved(int[] notes, double keptPerTen, double off) {
        return run.centerLost(notes) * (1 - Math.pow(keptPerTen, off / 10));
    }

    private static int[] measured(int[] notes, IntToDoubleFunction value) {
        return IntStream.of(notes).filter(note -> !Double.isNaN(value.applyAsDouble(note))).toArray();
    }

    private static double average(int[] notes, IntToDoubleFunction value) {
        return IntStream.of(notes).mapToDouble(value).average().orElse(0);
    }
}
