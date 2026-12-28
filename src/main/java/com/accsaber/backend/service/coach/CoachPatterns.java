package com.accsaber.backend.service.coach;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.accsaber.backend.model.dto.response.score.CoachingResponse.Kind;
import com.accsaber.backend.service.score.NoteLosses;
import com.accsaber.backend.service.score.NoteLosses.Gap;
import com.accsaber.backend.service.score.NoteLosses.Sample;
import com.accsaber.backend.util.pattern.ChartPattern;

final class CoachPatterns {

    private static final int MIN_NOTES = 5;
    private static final int MIN_OTHER_NOTES = 10;
    private static final double SURE = 2;
    private static final Set<ChartPattern> RUSHED = EnumSet.of(ChartPattern.FLICK, ChartPattern.BURST);
    private static final int MIN_RUSHED_NOTES = 8;
    private static final double MIN_RUSH_GAP = 0.3;
    private static final double UNSTEADY = 1.1;

    private record Spot(ChartPattern pattern, Integer hand, int[] notes, double cost, double percent, double weight) {
    }

    private final CoachRun run;
    private final PatternNotes patterns;
    private final CoachAdvice advice;

    private CoachPatterns(CoachRun run, PatternNotes patterns) {
        this.run = run;
        this.patterns = patterns;
        this.advice = new CoachAdvice(run, patterns);
    }

    static List<Ranked> find(CoachRun run, PatternNotes patterns) {
        return new CoachPatterns(run, patterns).problems().toList();
    }

    private Stream<Ranked> problems() {
        return patterns.usable().flatMap(pattern -> {
            List<Spot> hands = Stream.of(0, 1).flatMap(hand -> spot(pattern, hand).stream()).toList();
            return hands.stream().reduce(CoachPatterns::both).stream();
        }).filter(spot -> spot.cost() >= CoachHabits.MIN_COST).map(this::problem);
    }

    private Optional<Spot> spot(ChartPattern pattern, int hand) {
        int[] notes = patterns.hitsOf(pattern, note -> run.notes().get(note).hand() == hand);
        int[] rest = NoteLosses.without(run.hitsOf(hand), notes);
        if (notes.length < MIN_NOTES || rest.length < MIN_OTHER_NOTES) {
            return Optional.empty();
        }
        Gap gap = NoteLosses.gap(run.sample(notes), run.sample(rest));
        if (gap.percent() <= 0 || gap.certainty() < SURE || RUSHED.contains(pattern) && !rushes(gap, notes, rest)) {
            return Optional.empty();
        }
        double unexpected = gap.percent() - run.expectedGap(notes, rest);
        return Optional.of(new Spot(pattern, hand, notes, run.costOf(gap), gap.percent(),
                run.costOf(unexpected, notes.length)));
    }

    private boolean rushes(Gap gap, int[] notes, int[] rest) {
        if (!run.hasSwings() || notes.length < MIN_RUSHED_NOTES || gap.percent() <= MIN_RUSH_GAP) {
            return false;
        }
        Sample timing = run.timing(notes);
        Sample usual = run.timing(rest);
        return timing.mean() > usual.mean()
                || Math.sqrt(timing.variance()) > UNSTEADY * Math.sqrt(usual.variance());
    }

    private static Spot both(Spot left, Spot right) {
        int[] notes = IntStream.concat(IntStream.of(left.notes()), IntStream.of(right.notes())).sorted().toArray();
        double percent = (left.percent() * left.notes().length + right.percent() * right.notes().length)
                / notes.length;
        return new Spot(left.pattern(), null, notes, left.cost() + right.cost(), percent,
                left.weight() + right.weight());
    }

    private Ranked problem(Spot spot) {
        ChartPattern pattern = spot.pattern();
        String who = spot.hand() == null ? "You're losing" : "Your " + CoachTexts.hand(spot.hand()) + " hand is losing";
        String text = who + " " + CoachTexts.percent(spot.percent()) + " more on " + pattern.getPlural() + " than on "
                + (spot.hand() == null ? "your" : "its") + " other notes.";
        return new Ranked(run.finding(CoachTexts.id(pattern.name(), spot.hand()), Kind.problem, pattern.name(),
                spot.hand(), text, advice.on(pattern, spot.hand(), spot.notes()), spot.cost(), spot.notes()),
                spot.weight(), false);
    }
}
