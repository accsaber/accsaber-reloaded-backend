package com.accsaber.backend.util.pattern;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.accsaber.backend.util.Chart;

public final class ChartFlow {

    private static final double SAME_SWING_SECONDS = 0.059;
    private static final double TOGETHER_SECONDS = 0.011;
    private static final double STREAM_SECONDS = 0.26;
    private static final int STREAM_NOTES = 3;
    private static final double[] EVEN_RHYTHMS = { 0.5, 1, 2 };
    private static final double RHYTHM_TOLERANCE = 0.08;
    private static final int[] DOWN_SWING_ROLLS = { 180, 0, 90, -90, 135, -135, 45, -45 };
    private static final int[] UP_SWING_ROLLS = { 0, 180, -90, 90, -45, 45, -135, 135 };
    private static final double SLOWEST_RESET_COST = 4;
    private static final double FASTEST_RESET_COST = 0.7;

    private record Wrist(boolean down, int roll, double cost, Wrist from) {

        private double strain() {
            return Math.pow(roll / 90.0, 2);
        }

        private Wrist after(Wrist previous, double resetCost) {
            double turn = 0.5 * Math.pow((roll - previous.roll) / 90.0, 2);
            return new Wrist(down, roll,
                    previous.cost + strain() + turn + (previous.down == down ? resetCost : 0), previous);
        }
    }

    private ChartFlow() {
    }

    public static List<SwingStep> read(Chart chart) {
        return read(chart.notes().stream()
                .map(note -> new TimedNote(chart.secondsAt(note), note.hand(), note.x(), note.y(), note.direction()))
                .toList());
    }

    public static List<SwingStep> read(List<TimedNote> notes) {
        List<List<ChartSwing>> hands = Stream.of(0, 1)
                .map(hand -> withWrists(swings(notes, hand)))
                .toList();
        ChartSwing[] together = new ChartSwing[notes.size()];
        boolean[] stream = new boolean[notes.size()];
        boolean[] oddRhythm = new boolean[notes.size()];
        readBeats(hands, together, stream, oddRhythm);
        return hands.stream()
                .flatMap(hand -> IntStream.range(0, hand.size()).mapToObj(i -> {
                    int note = hand.get(i).first().index();
                    return new SwingStep(hand.get(i), at(hand, i - 1), at(hand, i - 2), at(hand, i + 1),
                            together[note], stream[note], oddRhythm[note]);
                }))
                .toList();
    }

    private static ChartSwing at(List<ChartSwing> hand, int i) {
        return i < 0 || i >= hand.size() ? null : hand.get(i);
    }

    private static List<ChartSwing> swings(List<TimedNote> notes, int hand) {
        List<List<ChartSwing.Note>> groups = new ArrayList<>();
        for (int i = 0; i < notes.size(); i++) {
            TimedNote note = notes.get(i);
            if (note.hand() != hand) {
                continue;
            }
            if (groups.isEmpty() || note.time() - groups.getLast().getLast().time() > SAME_SWING_SECONDS) {
                groups.add(new ArrayList<>());
            }
            groups.getLast().add(ChartSwing.Note.of(i, note));
        }
        List<ChartSwing> swings = new ArrayList<>();
        for (List<ChartSwing.Note> group : groups) {
            swings.add(swing(hand, group, swings.isEmpty() ? null : swings.getLast()));
        }
        return swings;
    }

    private static ChartSwing swing(int hand, List<ChartSwing.Note> group, ChartSwing previous) {
        int arrow = group.stream().mapToInt(ChartSwing.Note::direction).filter(d -> d != ChartSwing.DOT)
                .findFirst().orElse(ChartSwing.DOT);
        boolean dot = arrow == ChartSwing.DOT;
        int direction = dot ? dotDirection(group, previous) : arrow;
        double[] cut = ChartSwing.cut(direction);
        double time = group.getFirst().time();
        List<ChartSwing.Note> inOrder = group.stream()
                .sorted(Comparator.comparingDouble((ChartSwing.Note note) -> note.x() * cut[0] + note.y() * cut[1])
                        .thenComparingDouble(ChartSwing.Note::time))
                .toList();
        return new ChartSwing(hand, time, inOrder, dot, direction, false, 0);
    }

    private static int dotDirection(List<ChartSwing.Note> group, ChartSwing previous) {
        double[] back = previous == null ? ChartSwing.cut(ChartSwing.DOWN)
                : opposite(ChartSwing.cut(previous.direction()));
        double[] line = { group.getLast().x() - group.getFirst().x(), group.getLast().y() - group.getFirst().y() };
        if (line[0] == 0 && line[1] == 0) {
            return ChartSwing.closestDirection(back);
        }
        return ChartSwing.closestDirection(line[0] * back[0] + line[1] * back[1] < 0 ? opposite(line) : line);
    }

    private static double[] opposite(double[] line) {
        return new double[] { -line[0], -line[1] };
    }

    private static List<ChartSwing> withWrists(List<ChartSwing> hand) {
        List<Wrist> reached = List.of();
        for (int i = 0; i < hand.size(); i++) {
            List<Wrist> before = reached;
            double resetCost = i == 0 ? 0 : resetCost(hand.get(i).time() - hand.get(i - 1).time());
            reached = wrists(hand.get(i).direction())
                    .map(wrist -> before.isEmpty() ? wrist
                            : cheapest(before.stream().map(previous -> wrist.after(previous, resetCost))))
                    .toList();
        }
        List<ChartSwing> swings = new ArrayList<>(hand);
        Wrist wrist = reached.isEmpty() ? null : cheapest(reached.stream());
        for (int i = hand.size() - 1; i >= 0; i--, wrist = wrist.from()) {
            swings.set(i, hand.get(i).withWrist(wrist.down(), wrist.roll()));
        }
        return swings;
    }

    private static double resetCost(double gap) {
        return Math.clamp(SLOWEST_RESET_COST - 3.3 * (gap - 0.5), FASTEST_RESET_COST, SLOWEST_RESET_COST);
    }

    private static Stream<Wrist> wrists(int direction) {
        return Stream.concat(wrists(true, DOWN_SWING_ROLLS[direction]), wrists(false, UP_SWING_ROLLS[direction]));
    }

    private static Stream<Wrist> wrists(boolean down, int roll) {
        return (roll == 180 ? IntStream.of(180, -180) : IntStream.of(roll))
                .mapToObj(turned -> new Wrist(down, turned, 0, null))
                .map(wrist -> new Wrist(down, wrist.roll(), wrist.strain() + (down ? 0 : 0.5), null));
    }

    private static Wrist cheapest(Stream<Wrist> wrists) {
        return wrists.reduce((best, wrist) -> wrist.cost() < best.cost() ? wrist : best).orElseThrow();
    }

    private static void readBeats(List<List<ChartSwing>> hands, ChartSwing[] together, boolean[] stream,
            boolean[] oddRhythm) {
        List<List<ChartSwing>> beats = beats(hands);
        int alternated = 0;
        for (int i = 0; i < beats.size(); i++) {
            List<ChartSwing> beat = beats.get(i);
            boolean both = beat.stream().map(ChartSwing::hand).distinct().count() == 2;
            double gap = i == 0 ? Double.MAX_VALUE : start(beat) - start(beats.get(i - 1));
            boolean alternates = i > 0 && !both && beats.get(i - 1).size() == 1
                    && beats.get(i - 1).getFirst().hand() != beat.getFirst().hand();
            alternated = alternates && gap < STREAM_SECONDS ? alternated + 1 : 0;
            boolean odd = i > 1 && isOdd(gap / (start(beats.get(i - 1)) - start(beats.get(i - 2))));
            for (ChartSwing swing : beat) {
                int note = swing.first().index();
                together[note] = both ? beat.stream().filter(other -> other.hand() != swing.hand()).findFirst()
                        .orElseThrow() : null;
                stream[note] = alternated >= STREAM_NOTES;
                oddRhythm[note] = odd;
            }
        }
    }

    private static List<List<ChartSwing>> beats(List<List<ChartSwing>> hands) {
        List<List<ChartSwing>> beats = new ArrayList<>();
        hands.stream().flatMap(List::stream).sorted(Comparator.comparingDouble(ChartSwing::time)).forEach(swing -> {
            if (beats.isEmpty() || swing.time() - start(beats.getLast()) >= TOGETHER_SECONDS) {
                beats.add(new ArrayList<>());
            }
            beats.getLast().add(swing);
        });
        return beats;
    }

    private static double start(List<ChartSwing> beat) {
        return beat.getFirst().time();
    }

    private static boolean isOdd(double ratio) {
        for (double even : EVEN_RHYTHMS) {
            if (Math.abs(ratio - even) < RHYTHM_TOLERANCE * even) {
                return false;
            }
        }
        return true;
    }
}
