package com.accsaber.backend.service.coach;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import com.accsaber.backend.model.dto.response.score.CoachingResponse;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Finding;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Kind;

final class CoachReport {

    private static final int TOP_PROBLEMS = 3;
    private static final int TOP_HABITS = 2;
    private static final List<String> PRAISE_ORDER = List.of("hardest-section", "better-than-last-time",
            "never-low", "best-section");

    private CoachReport() {
    }

    static CoachingResponse of(CoachRun run) {
        PatternNotes notes = PatternNotes.of(run);
        List<Ranked> patterns = CoachPatterns.find(run, notes);
        CoachSections sections = new CoachSections(run, patterns);
        List<Ranked> all = Stream.of(CoachHabits.find(run, patterns), CoachMovement.find(run), patterns,
                CoachPraise.find(run, notes), sections.findings())
                .flatMap(List::stream)
                .filter(ranked -> !ranked.habit() || ranked.weight() >= CoachHabits.MIN_COST)
                .toList();
        return new CoachingResponse(top(all), sections.toResponses(), all.stream()
                .map(Ranked::finding)
                .sorted(Comparator.comparingDouble(Finding::cost).reversed())
                .toList());
    }

    private static List<String> top(List<Ranked> all) {
        List<String> top = new ArrayList<>(problems(all));
        all.stream()
                .map(Ranked::finding)
                .filter(finding -> finding.kind() == Kind.praise)
                .map(Finding::id)
                .min(Comparator.comparingInt(PRAISE_ORDER::indexOf))
                .ifPresent(top::add);
        return top;
    }

    private static List<String> problems(List<Ranked> all) {
        List<Ranked> chosen = new ArrayList<>();
        Set<Integer> covered = new HashSet<>();
        all.stream()
                .filter(ranked -> ranked.finding().kind() == Kind.problem && ranked.weight() >= CoachHabits.MIN_COST)
                .sorted(Comparator.comparingDouble(Ranked::weight).reversed())
                .forEach(ranked -> {
                    boolean repeats = ranked.habit()
                            ? chosen.stream().filter(Ranked::habit).count() == TOP_HABITS
                            : mostlyIn(covered, ranked.finding());
                    if (chosen.size() < TOP_PROBLEMS && !repeats) {
                        chosen.add(ranked);
                        if (!ranked.habit()) {
                            covered.addAll(ranked.finding().notes());
                        }
                    }
                });
        return chosen.stream().map(ranked -> ranked.finding().id()).toList();
    }

    private static boolean mostlyIn(Set<Integer> covered, Finding finding) {
        return 2 * finding.notes().stream().filter(covered::contains).count() > finding.notes().size();
    }
}
