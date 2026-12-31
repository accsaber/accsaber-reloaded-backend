package com.accsaber.backend.service.coach;

import static com.accsaber.backend.service.coach.CoachNotes.hit;
import static com.accsaber.backend.service.coach.CoachNotes.miss;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.model.dto.response.score.CoachingResponse;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Finding;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Kind;
import com.accsaber.backend.model.dto.response.score.CoachingResponse.Peers;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.service.score.NoteMotion;
import com.accsaber.backend.service.score.PlayQueryService.PlayedNotes;
import com.accsaber.backend.util.pattern.ChartPattern;

class CoachReportTest {

    private static final int RIGHT = 1;
    private static final int UP = 0;
    private static final int DOWN = 1;
    private static final int SWINGS = 60;

    @Test
    void offCenterCutsNameTheSideThePlayerSees() {
        List<PlayNoteResponse> notes = swings(i -> hit(i, RIGHT, 2, 1, i % 2, 13, i % 2 == UP ? -30 : 30, 0, 0));

        Finding side = byId(coach(notes)).get("side-right");

        assertThat(side.text()).isEqualTo("Your right hand is cutting 30 mm too far left on ups and downs.");
        assertThat(side.cost()).isEqualTo(1.3);
    }

    @Test
    void sameSideOnMostOfTheLastMapsIsAboutTheControllers() {
        List<List<PlayNoteResponse>> otherMaps = new ArrayList<>(Collections.nCopies(7, offBy(-20)));
        otherMaps.addAll(Collections.nCopies(3, offBy(20)));

        Finding often = byId(coachAfter(offBy(-30), otherMaps)).get("side-right");
        Finding sometimes = byId(coachAfter(offBy(-30), otherMaps.subList(1, 10))).get("side-right");

        assertThat(often.text()).endsWith("on ups and downs. It was also too far left in 7 of your last 10 maps.");
        assertThat(often.advice()).startsWith("Adjust your controller settings");
        assertThat(sometimes.text()).endsWith("on ups and downs.");
        assertThat(sometimes.advice()).startsWith("Adjust your grip");
    }

    @Test
    void offCenterOnlyOnTheOuterLanesGetsTheFigureEight() {
        List<PlayNoteResponse> notes = swings(i -> hit(i, RIGHT, i % 4 < 2 ? 3 : 2, 1, i % 2, 13,
                i % 4 < 2 ? i % 2 == UP ? 40 : -40 : 0, 0, 0));

        Finding side = byId(coach(notes)).get("side-right");

        assertThat(side.text())
                .isEqualTo("Your right hand is cutting 40 mm too far right on outer lane ups and downs.");
        assertThat(side.advice()).endsWith("so your swings draw a figure 8.");
        assertThat(side.notes()).hasSize(30);
    }

    @Test
    void unsteadyTimingIsAProblemAndSteadyTimingIsNot() {
        assertThat(byId(coach(offTimeBy(25))).get("timing").text())
                .startsWith("Your timing is all over the place, it moves around by 25 ms.");
        assertThat(byId(coach(offTimeBy(18)))).doesNotContainKey("timing");
    }

    @Test
    void doublesNameTheHarderHandUnlessTheyAreMirrored() {
        assertThat(doublesAdvice(1, DOWN)).contains("from mirrored doubles");
        assertThat(doublesAdvice(0, 2)).endsWith("Focus on the hand that has the inner lane note.");
    }

    @Test
    void crossoverTipDependsOnTheTimeThereIs() {
        assertThat(crossovers(0.3)).contains("ample, relaxed swing");
        assertThat(crossovers(0.6)).isEqualTo(CoachTips.of(ChartPattern.OUTER_CROSSOVER));
    }

    @Test
    void weakHandIsToldWhatItStrugglesWith() {
        List<PlayNoteResponse> notes = swings(i -> i % 2 == RIGHT
                ? hit(i, RIGHT, i % 6 == 1 ? 3 : 2, 1, i / 2 % 2, i % 6 == 1 ? 3 + i % 3 : 13 + i % 4 / 2)
                : hit(i, 0, 1, 1, i / 2 % 2, 14 + i % 4 / 2));

        assertThat(byId(coach(notes)).get("weak-hand-right").advice()).contains("mostly on outer lane");
    }

    @Test
    void bestSectionSaysHowManyPlayersShareIt() {
        List<PlayNoteResponse> notes = swings(i -> hit(i, RIGHT, 2, 1, i % 2, i / 8 == 3 ? 15 : 8 + i % 3));
        int[] same = IntStream.range(0, SWINGS).map(i -> i / 8 == 3 ? 115 : 105 + i % 3).toArray();
        int[] other = IntStream.range(0, SWINGS).map(i -> i / 8 == 5 ? 115 : 105 + i % 3).toArray();

        CoachingResponse coaching = coachAmong(List.of(same, same, other, other, other), notes, null);

        assertThat(byId(coaching).get("best-section").text())
                .endsWith("40% of the players around you got this as their best section too.");
    }

    @Test
    void outerLaneUpsGetTheAngleCheeseOnlyWhenTheyAreCutStraight() {
        assertThat(outerLaneUps(0).advice()).startsWith("Cheese the angle here!");
        assertThat(outerLaneUps(-40).advice()).isEqualTo(CoachTips.of(ChartPattern.OUTER_LANE));
        assertThat(byId(coach(outerLaneNotes(0))).get("outer-lane-right").advice()).startsWith("Cheese the angle");
        assertThat(byId(coach(outerLaneNotes(-40))).get("outer-lane-right").advice())
                .isEqualTo(CoachTips.of(ChartPattern.OUTER_LANE));
    }

    @Test
    void problemPointsToTheWorstCutsAndToAGoodOne() {
        Finding ups = outerLaneUps(0);

        assertThat(ups.kind()).isEqualTo(Kind.problem);
        assertThat(ups.notes()).hasSize(15).allMatch(note -> note % 4 == 0);
        assertThat(ups.worst()).hasSize(3).allSatisfy(clip -> {
            assertThat(ups.notes()).contains(clip.note());
            assertThat(clip.from()).isLessThan(clip.to());
        });
        assertThat(ups.best().note()).isEqualTo(56);
    }

    @Test
    void whatTheMapMakesHardForEveryoneDropsOutOfTheTop() {
        List<PlayNoteResponse> notes = outerLaneNotes(0);
        byte[] difficulties = new byte[SWINGS];
        Arrays.fill(difficulties, (byte) 10);
        IntStream.range(0, SWINGS).filter(i -> i % 4 == 0).forEach(i -> difficulties[i] = (byte) 200);

        CoachingResponse easyForOthers = coach(notes);
        CoachingResponse hardForOthers = coachAmong(List.of(), notes, difficulties);

        assertThat(easyForOthers.top()).contains("outer-lane-right");
        assertThat(hardForOthers.top()).doesNotContain("outer-lane-right", "outer-lane-up-right");
        assertThat(byId(hardForOthers)).containsKey("outer-lane-right");
    }

    @Test
    void sameNotesNeverFillTheTopTwice() {
        assertThat(coach(outerLaneNotes(0)).top().stream().filter(id -> id.startsWith("outer-lane"))).hasSize(1);
    }

    @Test
    void playersAroundYouNeedFiveOfThem() {
        List<PlayNoteResponse> notes = swings(i -> hit(i, RIGHT, 2, 1, i % 2, 10));
        int[] better = new int[SWINGS];
        int[] worse = new int[SWINGS];
        Arrays.fill(better, 115);
        Arrays.fill(worse, 92);
        List<int[]> four = List.of(better, worse, worse, worse);
        List<int[]> five = new ArrayList<>(four);
        five.add(worse);

        assertThat(coachAmong(four, notes, null).sections().getFirst().peers()).isNull();
        assertThat(coachAmong(five, notes, null).sections().getFirst().peers())
                .isEqualTo(new Peers(84, 5, 4));
    }

    @Test
    void missCostsWhatItTookFromTheRun() {
        List<PlayNoteResponse> notes = new ArrayList<>(swings(i -> hit(i, RIGHT, 2, 1, i % 2, 15)));
        notes.set(30, miss(30, RIGHT, 2, 1, UP));

        CoachRun run = new CoachRun(played(notes, 0.93, null), null, List.of(), null);
        Finding misses = byId(CoachReport.of(run)).get("misses");

        assertThat(misses.cost()).isEqualTo(7);
        assertThat(misses.accuracy()).isNull();
        assertThat(misses.worst()).singleElement().satisfies(clip -> assertThat(clip.note()).isEqualTo(30));
    }

    @Test
    void sectionsCoverEveryNoteOnce() {
        CoachingResponse coaching = coach(swings(i -> hit(i, RIGHT, 2, 1, i % 2, 12)));

        assertThat(coaching.sections()).hasSize(8);
        assertThat(coaching.sections().stream()
                .flatMapToInt(section -> IntStream.rangeClosed(section.firstNote(), section.lastNote())))
                .containsExactlyElementsOf(IntStream.range(0, SWINGS).boxed().toList());
    }

    @Test
    void neverLowIsPraisedInPointsAndOnlyWhenItIsGoodForThisRun() {
        List<PlayNoteResponse> clean = swings(i -> hit(i, RIGHT, i % 4 == 0 ? 1 : 2, i % 4 == 0 ? 2 : 1, i % 2,
                i % 4 == 0 ? 11 : i % 3 == 0 ? 2 : 15));
        List<PlayNoteResponse> low = swings(i -> hit(i, RIGHT, i % 4 == 0 ? 1 : 2, i % 4 == 0 ? 2 : 1, i % 2,
                i % 4 == 0 ? 8 : i % 3 == 0 ? 2 : 15));

        Finding praise = byId(coach(clean)).get("never-low");

        assertThat(praise.text()).isEqualTo("You hit no lower than 111 on inner crossovers! Keep it up.");
        assertThat(byId(coach(low))).doesNotContainKey("never-low");
    }

    @Test
    void replayGivesTheHiltDistanceAndTheBody() {
        List<PlayNoteResponse> notes = swings(i -> hit(i, RIGHT, i % 2 == 0 ? 3 : 2, 1, i % 2, 12, 0, 0, 60));

        Map<String, Finding> measured = byId(coach(notes, null,
                new NoteMotion(everywhere(95), everywhere(0.4), everywhere(9), everywhere(0), false)));
        Map<String, Finding> good = byId(coach(notes, null,
                new NoteMotion(everywhere(60), everywhere(6), everywhere(3), everywhere(0), false)));

        assertThat(measured.get("hilt").text()).startsWith("You're hitting your notes 95 cm away from your hands");
        assertThat(measured.get("body").text()).isEqualTo("Your body stays still on the outer lane notes.");
        assertThat(measured.get("arm-right").text())
                .isEqualTo("Your right hand swings out 9 cm further than it needs to.");
        assertThat(good).doesNotContainKeys("hilt", "body", "arm-right");
        assertThat(byId(coach(notes)).get("hilt").text()).startsWith("You're hitting your notes 60 ms early");
    }

    @Test
    void whatWentBetterThanLastTimeIsPraised() {
        List<PlayNoteResponse> notes = outerLaneNotes(0);
        int[] lastTime = notes.stream().mapToInt(note -> note.pre() + note.center() + note.post()
                - (note.x() == 3 ? note.beat() % 8 == 0 ? 3 : 2 : 0)).toArray();

        CoachingResponse coaching = coach(notes, lastTime, null);

        assertThat(coaching.top()).endsWith("better-than-last-time");
        assertThat(byId(coaching).get("better-than-last-time").text())
                .startsWith("This time, you did 2.2% better on outer lane notes than the last time you played");
    }

    @Test
    void palmUpTipFollowsHowTheyAreHit() {
        List<PlayNoteResponse> notes = swings(i -> i % 6 == 4 ? hit(i, RIGHT, 1, 2, 4, i % 4)
                : hit(i, RIGHT, 2, i % 2 == 0 ? 0 : 1, i % 2 == 0 ? DOWN : UP, 14 + i % 2));

        assertThat(palmUps(notes, 130)).startsWith("You're already turning your palm up, nice!");
        assertThat(palmUps(notes, -30)).startsWith("You're hitting these horizontally.");
    }

    @Test
    void restartOnTheFirstNoteHasNothingToSay() {
        CoachingResponse coaching = coach(Collections.singletonList(hit(1, RIGHT, 2, 1, DOWN, 3)));

        assertThat(coaching.top()).isEmpty();
        assertThat(coaching.sections()).hasSize(1);
    }

    private static String doublesAdvice(int leftX, int rightDirection) {
        List<PlayNoteResponse> notes = new ArrayList<>(IntStream.range(0, 20)
                .mapToObj(i -> hit(i, i % 2, 1 + i % 2, 1, i / 2 % 2, 14 + i % 4 / 2)).toList());
        IntStream.range(0, 20).mapToObj(i -> hit(20 + i / 2, i % 2, i % 2 == RIGHT ? 2 : leftX, 1,
                i % 2 == RIGHT ? rightDirection : DOWN, 5 + i % 4 / 2)).forEach(notes::add);
        CoachRun run = new CoachRun(played(notes, null, null), null, List.of(), null);
        return new CoachAdvice(run, PatternNotes.of(run)).on(ChartPattern.DOUBLE, null,
                IntStream.range(20, 40).toArray());
    }

    private static String crossovers(double seconds) {
        List<PlayNoteResponse> notes = swings(i -> hit(i * seconds, RIGHT, i % 4 == 3 ? 0 : 2, 1, i % 2, 12));
        CoachRun run = new CoachRun(played(notes, null, null), null, List.of(), null);
        PatternNotes patterns = PatternNotes.of(run);
        return new CoachAdvice(run, patterns).on(ChartPattern.OUTER_CROSSOVER, RIGHT,
                ChartPattern.OUTER_CROSSOVER.notesIn(patterns.steps()));
    }

    private static String palmUps(List<PlayNoteResponse> notes, double turned) {
        double[] roll = IntStream.range(0, SWINGS).mapToDouble(i -> i % 6 == 4 ? turned : 0).toArray();
        return byId(coach(notes, null, new NoteMotion(everywhere(60), everywhere(6), everywhere(3), roll, false)))
                .get("palm-up-right").advice();
    }

    private static Finding outerLaneUps(double angle) {
        return byId(coach(outerLaneNotes(angle))).get("outer-lane-up-right");
    }

    private static List<PlayNoteResponse> outerLaneNotes(double angle) {
        return swings(i -> i % 4 == 0 ? hit(i, RIGHT, 3, 1, UP, i == 56 ? 15 : i % 3 + 3, 0, angle, 0)
                : hit(i, RIGHT, 2, 1, i % 2, 13 + i % 3));
    }

    private static List<PlayNoteResponse> swings(Function<Integer, PlayNoteResponse> note) {
        return IntStream.range(0, SWINGS).boxed().map(note).toList();
    }

    private static CoachingResponse coach(List<PlayNoteResponse> notes) {
        return coach(notes, null, null);
    }

    private static CoachingResponse coach(List<PlayNoteResponse> notes, int[] lastTime, NoteMotion motion) {
        return CoachReport.of(new CoachRun(played(notes, null, lastTime), null, List.of(), motion));
    }

    private static PlayedNotes played(List<PlayNoteResponse> notes, Double accuracy, int[] lastTime) {
        return new PlayedNotes(PlayResponse.builder().accuracy(accuracy).build(), "tech_acc", notes, null, lastTime,
                List.of());
    }

    private static CoachingResponse coachAmong(List<int[]> peers, List<PlayNoteResponse> notes, byte[] difficulties) {
        return CoachReport.of(new CoachRun(played(notes, null, null), difficulties, peers, null));
    }

    private static CoachingResponse coachAfter(List<PlayNoteResponse> notes, List<List<PlayNoteResponse>> otherMaps) {
        return CoachReport.of(new CoachRun(new PlayedNotes(PlayResponse.builder().build(), "tech_acc", notes, null,
                null, otherMaps), null, List.of(), null));
    }

    private static List<PlayNoteResponse> offTimeBy(int ms) {
        return swings(i -> hit(i, RIGHT, 2, 1, i % 2, 12, 0, 0, i % 4 < 2 ? ms : -ms));
    }

    private static List<PlayNoteResponse> offBy(double millimetres) {
        return swings(i -> hit(i, RIGHT, 2, 1, i % 2, 13, i % 2 == UP ? millimetres : -millimetres, 0, 0));
    }

    private static double[] everywhere(double value) {
        return IntStream.range(0, SWINGS).mapToDouble(i -> value).toArray();
    }

    private static Map<String, Finding> byId(CoachingResponse coaching) {
        return coaching.findings().stream().collect(Collectors.toMap(Finding::id, Function.identity()));
    }
}
