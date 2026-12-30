package com.accsaber.backend.service.coach;

import java.util.Arrays;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.accsaber.backend.util.pattern.ChartFlow;
import com.accsaber.backend.util.pattern.ChartPattern;
import com.accsaber.backend.util.pattern.SwingStep;
import com.accsaber.backend.util.pattern.TimedNote;

record PatternNotes(CoachRun run, List<SwingStep> steps) {

    static PatternNotes of(CoachRun run) {
        return new PatternNotes(run, ChartFlow.read(run.notes().stream()
                .map(note -> new TimedNote(note.time(), note.hand(), note.x(), note.y(), note.direction()))
                .toList()));
    }

    Stream<ChartPattern> usable() {
        return Arrays.stream(ChartPattern.values())
                .filter(pattern -> pattern != ChartPattern.CROSSOVER && pattern.canBeOn(run.played().categoryCode()));
    }

    List<SwingStep> stepsOn(int[] notes) {
        return steps.stream().filter(step -> Arrays.binarySearch(notes, step.swing().first().index()) >= 0).toList();
    }

    int[] hitsOf(ChartPattern pattern, IntPredicate wanted) {
        return IntStream.of(pattern.notesIn(steps)).filter(run::isHit).filter(wanted).toArray();
    }
}
