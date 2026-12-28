package com.accsaber.backend.service.coach;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.accsaber.backend.model.dto.response.score.CoachingResponse.Kind;
import com.accsaber.backend.service.score.NoteLosses;
import com.accsaber.backend.service.score.NoteLosses.Sample;
import com.accsaber.backend.util.pattern.ChartPattern;

final class CoachPraise {

    private static final int MIN_NOTES = 8;
    private static final int MIN_OTHER_NOTES = 10;
    private static final int MIN_FLOOR = 110;
    private static final double UNDER_AVERAGE = 2;
    private static final double LUCK = 0.05;
    private static final double MIN_GAIN = 0.3;
    private static final double SURE = 3;

    private record Floor(ChartPattern pattern, int[] notes, int points, double luck) {
    }

    private record Gain(ChartPattern pattern, int[] notes, Sample percent) {

        private double total() {
            return percent.mean() * percent.count();
        }

        private boolean isReal() {
            return percent.count() >= MIN_NOTES && percent.mean() >= MIN_GAIN
                    && percent.mean() >= SURE * Math.sqrt(percent.variance() / percent.count());
        }
    }

    private final CoachRun run;
    private final PatternNotes patterns;

    private CoachPraise(CoachRun run, PatternNotes patterns) {
        this.run = run;
        this.patterns = patterns;
    }

    static List<Ranked> find(CoachRun run, PatternNotes patterns) {
        CoachPraise praise = new CoachPraise(run, patterns);
        return Stream.of(praise.neverLow(), praise.betterThanLastTime()).flatMap(Optional::stream).toList();
    }

    private Optional<Ranked> neverLow() {
        return patterns.usable().flatMap(pattern -> floor(pattern).stream())
                .min(Comparator.comparingDouble(Floor::luck))
                .map(floor -> praise("never-low", floor.pattern(), "You hit no lower than " + floor.points() + " on "
                        + floor.pattern().getPlural() + "! Keep it up.",
                        run.costOf(NoteLosses.gap(run.sample(floor.notes()), run.sample(rest(floor.notes())))),
                        floor.notes()));
    }

    private Optional<Floor> floor(ChartPattern pattern) {
        int[] notes = pattern.notesIn(patterns.steps());
        int[] rest = rest(notes);
        if (notes.length < MIN_NOTES || rest.length < MIN_OTHER_NOTES) {
            return Optional.empty();
        }
        int lowest = IntStream.of(notes).map(run::points).min().orElseThrow();
        double average = IntStream.of(run.hits(note -> true)).map(run::points).average().orElseThrow();
        double share = IntStream.of(rest).filter(note -> run.points(note) >= lowest).count() / (double) rest.length;
        double luck = Math.pow(share, notes.length);
        return lowest >= Math.max(MIN_FLOOR, average - UNDER_AVERAGE) && luck < LUCK
                ? Optional.of(new Floor(pattern, notes, lowest, luck))
                : Optional.empty();
    }

    private int[] rest(int[] notes) {
        return NoteLosses.without(run.hits(note -> true), notes);
    }

    private Optional<Ranked> betterThanLastTime() {
        if (run.played().lastTime() == null) {
            return Optional.empty();
        }
        return patterns.usable().map(this::gain).filter(Gain::isReal)
                .max(Comparator.comparingDouble(Gain::total))
                .map(gain -> praise("better-than-last-time", gain.pattern(), "This time, you did "
                        + CoachTexts.percent(gain.percent().mean()) + " better on " + gain.pattern().getPlural()
                        + " than the last time you played this map. Remember how it felt!",
                        -run.costOf(gain.percent().mean(), gain.percent().count()), gain.notes()));
    }

    private Gain gain(ChartPattern pattern) {
        int[] lastTime = run.played().lastTime();
        int[] notes = patterns.hitsOf(pattern, note -> lastTime[note] > 0);
        return new Gain(pattern, notes, NoteLosses.sampleOf(IntStream.of(notes)
                .mapToDouble(note -> 100.0 * (run.points(note) - lastTime[note]) / NoteLosses.MAX_POINTS).toArray()));
    }

    private Ranked praise(String id, ChartPattern pattern, String text, double cost, int[] notes) {
        return new Ranked(run.finding(id, Kind.praise, pattern.name(), null, text, null, cost, notes), 0, false);
    }
}
