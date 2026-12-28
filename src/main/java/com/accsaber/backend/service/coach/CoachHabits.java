package com.accsaber.backend.service.coach;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;

import com.accsaber.backend.model.dto.response.score.CoachingResponse.Finding;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.service.score.NoteLosses;
import com.accsaber.backend.service.score.NoteLosses.Gap;
import com.accsaber.backend.service.score.NoteLosses.Sample;
import com.accsaber.backend.util.pattern.ChartPattern;
import com.accsaber.backend.util.pattern.ChartSwing;

final class CoachHabits {

    static final double MIN_COST = 0.02;
    static final int MIN_NOTES = 15;

    private static final int MIN_SHORT_SWINGS = 5;
    private static final int MOST_MAPS = 7;
    private static final double MIN_HAND_GAP = 0.25;
    private static final double SURE = 3;
    private static final double MM_PER_POINT = 20;

    private final CoachRun run;
    private final List<Ranked> found = new ArrayList<>();

    private CoachHabits(CoachRun run) {
        this.run = run;
    }

    static List<Ranked> find(CoachRun run, List<Ranked> patterns) {
        CoachHabits habits = new CoachHabits(run);
        habits.misses();
        habits.weakHand(patterns);
        for (int hand = 0; hand < 2; hand++) {
            habits.shortSwing("PRE_SWING", hand, note -> NoteLosses.MAX_PRE - note.pre(), "before");
            habits.shortSwing("POST_SWING", hand, note -> NoteLosses.MAX_POST - note.post(), "after");
            if (run.hasSwings()) {
                habits.leftOrRight(hand);
                habits.highOrLow(hand);
            }
        }
        return habits.found;
    }

    private void misses() {
        int[] missed = IntStream.range(0, run.size()).filter(note -> !run.isHit(note)).toArray();
        if (missed.length == 0) {
            return;
        }
        double onHits = 100 - run.sample(run.hits(note -> true)).mean();
        double cost = run.played().play().accuracy() == null ? run.costOf(onHits, missed.length)
                : Math.max(0, onHits - 100 * run.played().play().accuracy());
        add("MISSES", null, "You missed or bad cut " + count(missed.length) + ".",
                "Take a look at what your saber was doing right before.", cost, missed);
    }

    private void weakHand(List<Ranked> patterns) {
        Sample left = run.sample(run.hitsOf(0));
        Sample right = run.sample(run.hitsOf(1));
        if (left.count() < MIN_NOTES || right.count() < MIN_NOTES) {
            return;
        }
        Gap gap = NoteLosses.gap(left, right);
        double extra = gap.percent() - run.expectedGap(run.hitsOf(0), run.hitsOf(1));
        double certainty = gap.percent() == 0 ? 0 : gap.certainty() * extra / gap.percent();
        if (Math.abs(extra) < MIN_HAND_GAP || Math.abs(certainty) < SURE) {
            return;
        }
        int weak = extra > 0 ? 0 : 1;
        int[] notes = run.hitsOf(weak);
        add("WEAK_HAND", weak, "Your " + CoachTexts.hand(weak) + " hand is losing "
                + CoachTexts.percent(Math.abs(extra)) + " more than your " + CoachTexts.hand(1 - weak) + ".",
                "Focus on your " + CoachTexts.hand(weak) + " hand while playing the map" + hardestFor(weak, patterns)
                        + ". You can also adjust your grip or your positioning to make it more comfortable.",
                run.costOf(Math.abs(extra), notes.length), notes);
    }

    private static String hardestFor(int hand, List<Ranked> patterns) {
        return patterns.stream().map(Ranked::finding)
                .filter(finding -> finding.hand() != null && finding.hand() == hand)
                .max(Comparator.comparingDouble(Finding::cost))
                .map(finding -> ", mostly on " + ChartPattern.valueOf(finding.tip()).getPlural())
                .orElse("");
    }

    private void shortSwing(String tip, int hand, ToIntFunction<PlayNoteResponse> lost, String side) {
        int[] notes = run.hits(note -> run.notes().get(note).hand() == hand
                && lost.applyAsInt(run.notes().get(note)) > 0);
        if (notes.length < MIN_SHORT_SWINGS) {
            return;
        }
        add(tip, hand, "Your " + CoachTexts.hand(hand) + " hand didn't get a full swing in " + side + " the cut on "
                + count(notes.length) + ".",
                "Use more wrist! You have time to make your swings bigger, not necessarily faster.",
                run.percentOfRun(IntStream.of(notes).map(note -> lost.applyAsInt(run.notes().get(note))).sum()), notes);
    }

    private void leftOrRight(int hand) {
        int[] upsAndDowns = along(hand, ChartSwing.UP, ChartSwing.DOWN);
        int[] outer = IntStream.of(upsAndDowns).filter(note -> CutSides.isOuterLane(run.notes().get(note))).toArray();
        boolean onlyOuter = isOnlyIn(outer, NoteLosses.without(upsAndDowns, outer));
        int[] notes = onlyOuter ? outer : upsAndDowns;
        double bias = bias(notes);
        long maps = run.played().otherMaps().stream().filter(cuts -> bias * biasOf(hand, cuts) > 0).count();
        String side = bias < 0 ? "far left" : "far right";
        addBias("SIDE", hand, notes, bias, side + (onlyOuter ? " on outer lane ups and downs" : " on ups and downs")
                + (maps < MOST_MAPS ? "" : ". It was also too " + side + " in " + maps + " of your last "
                        + run.played().otherMaps().size() + " maps"), sideAdvice(maps, onlyOuter));
    }

    private boolean isOnlyIn(int[] outer, int[] rest) {
        return rest.length >= MIN_NOTES && bias(outer) != 0 && bias(rest) == 0;
    }

    private static String sideAdvice(long maps, boolean onlyOuter) {
        if (onlyOuter) {
            return "Bring your saber back to the center after hitting each one, so your swings draw a figure 8.";
        }
        return maps >= MOST_MAPS ? "Adjust your controller settings or your positioning, but only one at a time."
                : "Adjust your grip and use your controllers like magnets that reset to the center. A slower swing "
                        + "can help too.";
    }

    private static double biasOf(int hand, List<PlayNoteResponse> cuts) {
        return CutSides.bias(cuts.stream().filter(cut -> cut.hand() == hand && cut.swing() != null)
                .filter(CutSides::isUpOrDown), MIN_NOTES);
    }

    private void highOrLow(int hand) {
        int[] notes = along(hand, CutSides.LEFT, CutSides.RIGHT);
        double bias = bias(notes);
        addBias("HEIGHT", hand, notes, bias, bias < 0 ? "low on sideways notes" : "high on sideways notes",
                (bias > 0 ? "Lower your swing a bit. " : "")
                        + "Swing directly from the center of your body to the note instead of circling.");
    }

    private double bias(int[] notes) {
        return CutSides.bias(IntStream.of(notes).mapToObj(run.notes()::get), MIN_NOTES);
    }

    private void addBias(String tip, int hand, int[] notes, double bias, String where, String advice) {
        double points = IntStream.of(notes).mapToDouble(note -> CutSides.side(run.notes().get(note)))
                .map(side -> centerLost(side) - centerLost(side - bias))
                .sum();
        add(tip, hand, "Your " + CoachTexts.hand(hand) + " hand is cutting " + Math.round(Math.abs(bias)) + " mm too "
                + where + ".", advice, run.percentOfRun(points), notes);
    }

    private int[] along(int hand, int first, int second) {
        return run.hits(note -> {
            PlayNoteResponse cut = run.notes().get(note);
            return cut.hand() == hand && (cut.direction() == first || cut.direction() == second);
        });
    }

    private static double centerLost(double millimetres) {
        return Math.min(NoteLosses.MAX_CENTER, Math.abs(millimetres) / MM_PER_POINT);
    }

    private static String count(int notes) {
        return notes == 1 ? "1 note" : notes + " notes";
    }

    private void add(String tip, Integer hand, String text, String advice, double cost, int[] notes) {
        found.add(run.habit(tip, hand, text, advice, cost, notes));
    }
}
