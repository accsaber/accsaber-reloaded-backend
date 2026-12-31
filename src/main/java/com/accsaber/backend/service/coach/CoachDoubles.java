package com.accsaber.backend.service.coach;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.accsaber.backend.util.pattern.ChartPattern;
import com.accsaber.backend.util.pattern.ChartSwing;
import com.accsaber.backend.util.pattern.SwingStep;

final class CoachDoubles {

    private record Harder(String name, int[] notes) {

        private boolean isOneOfTwo(SwingStep step) {
            return isIn(step.swing()) != isIn(step.other());
        }

        private boolean isIn(ChartSwing swing) {
            return Arrays.binarySearch(notes, swing.first().index()) >= 0;
        }
    }

    private final CoachRun run;
    private final PatternNotes patterns;
    private final List<Harder> hardestFirst;

    CoachDoubles(CoachRun run, PatternNotes patterns) {
        this.run = run;
        this.patterns = patterns;
        this.hardestFirst = List.of(harder("inner lane note", ChartPattern.INNER_LANE_IN),
                harder("inner lane note", ChartPattern.INNER_LANE_OUT),
                harder("outer lane note", ChartPattern.OUTER_LANE),
                harder("wristroll", ChartPattern.WRISTROLL),
                harder("palm up", ChartPattern.PALM_UP),
                harder("stack", ChartPattern.STACK),
                harder("tower", ChartPattern.TOWER),
                harder("window", ChartPattern.WINDOW));
    }

    private Harder harder(String name, ChartPattern pattern) {
        return new Harder(name, pattern.notesIn(patterns.steps()));
    }

    String advice(int[] notes) {
        Map<Boolean, List<SwingStep>> mirrored = patterns.stepsOn(notes).stream()
                .collect(Collectors.partitioningBy(CoachDoubles::isMirrored));
        if (lost(mirrored.get(true)) >= lost(mirrored.get(false))) {
            return "Most of it comes from mirrored doubles. Coordinate your hands to do the same motion.";
        }
        return mirrored.get(false).stream()
                .collect(Collectors.groupingBy(this::harderSide, Collectors.summingDouble(this::lost)))
                .entrySet().stream().max(Map.Entry.comparingByValue()).flatMap(Map.Entry::getKey)
                .map(name -> "Most of it comes from doubles that aren't mirrored. Focus on the hand that has the "
                        + name + ".")
                .orElse(CoachTips.of(ChartPattern.DOUBLE));
    }

    private static boolean isMirrored(SwingStep step) {
        ChartSwing.Note note = step.swing().first();
        ChartSwing.Note other = step.other().first();
        return step.swing().direction() == step.other().direction() && note.x() == other.x() && note.y() == other.y();
    }

    private Optional<String> harderSide(SwingStep step) {
        return hardestFirst.stream().filter(harder -> harder.isOneOfTwo(step)).map(Harder::name).findFirst();
    }

    private double lost(List<SwingStep> steps) {
        return steps.stream().mapToDouble(this::lost).sum();
    }

    private double lost(SwingStep step) {
        return step.swing().notes().stream().mapToInt(ChartSwing.Note::index).filter(run::isHit)
                .mapToDouble(run::lost).sum();
    }
}
