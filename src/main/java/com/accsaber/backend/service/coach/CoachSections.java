package com.accsaber.backend.service.coach;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.accsaber.backend.model.dto.response.score.CoachingResponse.Finding;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Kind;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Peers;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Section;
import com.accsaber.backend.service.score.NoteLosses;
import com.accsaber.backend.service.score.NoteLosses.Gap;
import com.accsaber.backend.service.score.NoteLosses.Sample;
import com.accsaber.backend.util.Rounding;
import com.accsaber.backend.util.Texts;
import com.accsaber.backend.util.pattern.ChartPattern;

final class CoachSections {

    private static final double SECONDS = 8;
    private static final int MIN_NOTES = 8;
    private static final int MIN_CAUSE_NOTES = 3;
    private static final int HARD_SECTIONS = 3;
    private static final double SURE = 2;

    private record Part(double from, int[] notes, int[] hits, Gap gap, double unexpected, double difficulty) {

        private double to() {
            return from + SECONDS;
        }

        private int first() {
            return notes[0];
        }

        private int last() {
            return notes[notes.length - 1];
        }

        private boolean has(int note) {
            return note >= first() && note <= last();
        }
    }

    private final CoachRun run;
    private final List<Finding> patterns;
    private final List<Part> parts;
    private final double averageLost;

    CoachSections(CoachRun run, List<Ranked> patterns) {
        this.run = run;
        this.patterns = patterns.stream().map(Ranked::finding).toList();
        this.parts = parts();
        this.averageLost = run.sample(run.hits(note -> true)).mean();
    }

    private List<Part> parts() {
        double start = run.notes().getFirst().time();
        int count = (int) ((run.notes().getLast().time() - start) / SECONDS) + 1;
        List<Part> found = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double from = start + i * SECONDS;
            int[] notes = IntStream.range(0, run.size())
                    .filter(note -> run.notes().get(note).time() >= from
                            && run.notes().get(note).time() < from + SECONDS)
                    .toArray();
            if (notes.length > 0) {
                found.add(part(from, notes));
            }
        }
        return found;
    }

    private Part part(double from, int[] notes) {
        int first = notes[0];
        int last = notes[notes.length - 1];
        int[] hits = IntStream.of(notes).filter(run::isHit).toArray();
        int[] rest = run.hits(note -> note < first || note > last);
        Gap gap = NoteLosses.gap(run.sample(hits), run.sample(rest));
        double unexpected = gap.percent() - run.expectedGap(hits, rest);
        return new Part(from, notes, hits, gap, run.costOf(unexpected, hits.length),
                run.difficulties() == null ? 0 : run.difficulty(notes));
    }

    List<Section> toResponses() {
        return parts.stream().map(part -> new Section(Rounding.round(part.from(), 2), Rounding.round(part.to(), 2),
                part.first(), part.last(), run.accuracyOn(part.notes()),
                part.notes().length - part.hits().length,
                run.difficulties() == null ? null : Rounding.round(part.difficulty(), 2), run.peersOn(part.notes()),
                patterns.stream().filter(finding -> extraIn(part, finding) > 0).map(Finding::id).toList())).toList();
    }

    List<Ranked> findings() {
        return Stream.of(worst(), hardestBeaten(), best()).flatMap(Optional::stream).toList();
    }

    private Stream<Part> judged() {
        return parts.stream().filter(part -> part.hits().length >= MIN_NOTES)
                .filter(part -> part.hits().length <= run.hits(note -> true).length - MIN_NOTES);
    }

    private Optional<Ranked> worst() {
        return judged()
                .filter(part -> part.gap().certainty() >= SURE && run.costOf(part.gap()) >= CoachHabits.MIN_COST)
                .max(Comparator.comparingDouble(part -> run.costOf(part.gap())))
                .map(this::problem);
    }

    private Ranked problem(Part part) {
        Optional<Finding> cause = patterns.stream()
                .filter(finding -> extraIn(part, finding) > 0)
                .max(Comparator.comparingDouble(finding -> extraIn(part, finding)));
        String mostly = cause.map(finding -> ", mostly on " + ChartPattern.valueOf(finding.tip()).getPlural())
                .orElse("");
        String hard = isHard(part) ? " It's also one of the hardest parts of the map." : "";
        return new Ranked(run.finding("worst-section", Kind.problem, "SECTION", null,
                "You lost the most acc from " + Texts.clock(part.from()) + " to " + Texts.clock(part.to())
                        + mostly + "." + hard,
                cause.map(Finding::advice).orElse("Play this section on its own a few times to get the hang "
                        + "of the motion. You can slow it down if you want."),
                run.costOf(part.gap()), part.notes()), part.unexpected(), false);
    }

    private boolean isHard(Part part) {
        return run.difficulties() != null && part.difficulty() > 1
                && parts.stream().filter(other -> other.difficulty() > part.difficulty()).count() < HARD_SECTIONS;
    }

    private double extraIn(Part part, Finding finding) {
        int[] inside = finding.notes().stream().mapToInt(Integer::intValue)
                .filter(part::has)
                .toArray();
        return inside.length < MIN_CAUSE_NOTES ? 0
                : IntStream.of(inside).mapToDouble(note -> run.lost(note) - averageLost).sum();
    }

    private Optional<Ranked> hardestBeaten() {
        if (run.difficulties() == null) {
            return Optional.empty();
        }
        return judged().max(Comparator.comparingDouble(Part::difficulty)).flatMap(part -> {
            Peers peers = run.peersOn(part.notes());
            boolean beaten = peers != null && part.hits().length == part.notes().length
                    && 3 * peers.beaten() >= 2 * peers.players();
            return beaten ? Optional.of(praise("hardest-section", part, "This section was the hardest and you hit it "
                    + "better than " + peers.beaten() + " of " + peers.players()
                    + " players around your skill level. Good job!")) : Optional.empty();
        });
    }

    private Optional<Ranked> best() {
        return judged()
                .filter(part -> part.hits().length == part.notes().length && part.gap().certainty() <= -SURE)
                .min(Comparator.comparingDouble(part -> part.gap().certainty()))
                .map(part -> praise("best-section", part, "You hit " + Texts.clock(part.from()) + " to "
                        + Texts.clock(part.to()) + " way better than the rest of the map!"
                        + sharedWith(part)));
    }

    private String sharedWith(Part part) {
        int players = run.peers().size();
        long same = run.peers().stream().filter(points -> bestOf(points).filter(best -> best == part).isPresent())
                .count();
        return players < CoachRun.MIN_PEERS || same == 0 ? ""
                : " " + Math.round(100.0 * same / players) + "% of the players around you got this as their best "
                        + "section too.";
    }

    private Optional<Part> bestOf(int[] points) {
        return judged().filter(part -> IntStream.of(part.notes()).allMatch(note -> points[note] > 0))
                .min(Comparator.comparingDouble(part -> NoteLosses.gap(lost(points, part::has),
                        lost(points, note -> !part.has(note))).certainty()));
    }

    private static Sample lost(int[] points, IntPredicate wanted) {
        return NoteLosses.sampleOf(IntStream.range(0, points.length).filter(note -> points[note] > 0).filter(wanted)
                .mapToDouble(note -> NoteLosses.MAX_POINTS - points[note]).toArray());
    }

    private Ranked praise(String id, Part part, String text) {
        return new Ranked(run.finding(id, Kind.praise, "SECTION", null, text, null, run.costOf(part.gap()),
                part.notes()), 0, false);
    }
}
