package com.accsaber.backend.service.mission;

import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;
import java.util.stream.IntStream;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import com.accsaber.backend.model.dto.MissionNoteTarget;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionSection;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.repository.map.MapDifficultyRepository;
import com.accsaber.backend.repository.score.PlayRepository;
import com.accsaber.backend.service.infra.ModifierCacheService;
import com.accsaber.backend.service.map.NoteDifficultyService;
import com.accsaber.backend.service.map.NoteLayoutService;
import com.accsaber.backend.service.score.NoteLosses;
import com.accsaber.backend.service.score.PlayNotes;
import com.accsaber.backend.service.score.ScoreService;
import com.accsaber.backend.util.Chart;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.Rounding;
import com.accsaber.backend.util.pattern.ChartFlow;
import com.accsaber.backend.util.pattern.ChartPattern;
import com.accsaber.backend.util.pattern.SwingStep;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class MissionPlayTargets {

    private static final Duration RECENT = Duration.ofDays(14);
    private static final Pageable RECENT_PLAYS = PageRequest.of(0, 20);
    private static final Pageable PB_PLAYS = PageRequest.of(0, 50);
    private static final int MIN_RECENT_PLAYS = 3;
    private static final int MIN_NOTES = 60;
    private static final int OPENING_NOTES = 10;
    private static final int WORST_SECTION_NOTES = 20;
    private static final int WORST_SECTION_PLAYERS = 100;
    private static final int WORST_SECTION_MIN_PLAYERS = 5;
    private static final Set<ChartPattern> WEAK_SPOT_PATTERNS = EnumSet.of(ChartPattern.OUTER_LANE,
            ChartPattern.INNER_CROSSOVER, ChartPattern.OUTER_CROSSOVER, ChartPattern.INNER_LANE_IN,
            ChartPattern.INNER_LANE_OUT, ChartPattern.FACE_NOTE, ChartPattern.PALM_UP, ChartPattern.WRISTROLL,
            ChartPattern.DIAGONAL, ChartPattern.HORIZONTAL, ChartPattern.BOTTOM_ROW_UPCUT, ChartPattern.STACK,
            ChartPattern.TOWER, ChartPattern.WINDOW);
    private static final int MIN_PATTERN_NOTES = 15;
    private static final int WEAKEST_PATTERNS = 3;
    private static final int LOWEST_CUT_ASKED = 100;
    private static final int HIGHEST_CUT_ASKED = 114;
    private static final int PERFECT_CUT = 115;

    private final PlayRepository playRepository;
    private final MapDifficultyRepository mapDifficultyRepository;
    private final NoteLayoutService noteLayoutService;
    private final NoteDifficultyService noteDifficultyService;
    private final ModifierCacheService modifierCacheService;
    private final MissionPace pace;

    private record PbPlay(MapDifficulty difficulty, PlayNotes notes) {

        int size() {
            return notes.points().length;
        }

        List<ChartNote> chart() {
            return notes.chart().notes();
        }
    }

    private record WeakSpot(ChartPattern pattern, double average, double lost) {
    }

    private record PbLosses(int[] points, byte[] difficulties) implements NoteLosses {

        @Override
        public int size() {
            return points.length;
        }

        @Override
        public int points(int note) {
            return points[note];
        }
    }

    MissionTarget cuts115(MissionRequest request) {
        UUID categoryId = request.category() == null ? null : request.category().getId();
        int[] perPlay = playRepository.findRecentCuts(request.userId(), categoryId, recently(), RECENT_PLAYS).stream()
                .mapToInt(PlayNotes::count115)
                .sorted()
                .toArray();
        if (perPlay.length < MIN_RECENT_PLAYS)
            return MissionBuilderService.failBuild("too-few-recorded-plays");
        int cuts = Math.max(10, roundTo(10, perPlay[perPlay.length / 2] * pace.completedPlays(request)));
        return MissionTarget.of(request.band(), mission -> mission.targetCount(cuts));
    }

    MissionTarget playtime(MissionRequest request) {
        return countOnceRecorded(request, () -> 60 * roundTo(5, pace.minutes(request)));
    }

    MissionTarget noRestartStreak(MissionRequest request) {
        return countOnceRecorded(request, () -> pace.playsInARow(request));
    }

    MissionTarget minCut(MissionRequest request) {
        PbPlay pb = pickPb(request);
        if (pb == null)
            return null;
        MissionSection section = request.settings().section();
        MissionNoteTarget target = switch (section) {
            case first -> lowestCutBetween(pb, 0, OPENING_NOTES, request.band().ordinal()).build();
            case last -> {
                int notes = 10 * (1 + request.rng().nextInt(3));
                yield lowestCutBetween(pb, pb.size() - notes, pb.size(), switch (request.band()) {
                    case easy -> 0;
                    case medium -> 1;
                    case hard -> 3;
                    case extreme -> 4;
                }).build();
            }
            case worst -> worstSection(pb, request.band());
            case whole -> lowestCutBetween(pb, 0, pb.size(), switch (request.band()) {
                case easy -> 1;
                case medium -> 2;
                case hard -> 3;
                case extreme -> 5;
            }).build();
        };
        return target == null ? null : onMap(request.band(), pb, target);
    }

    MissionTarget accFloor(MissionRequest request) {
        PbPlay pb = pickPb(request);
        if (pb == null)
            return null;
        double share = switch (request.band()) {
            case easy -> 0.12;
            case medium -> 0.05;
            case hard -> 0;
            case extreme -> -0.08;
        };
        double acc = pb.notes().accuracy();
        return MissionTarget.of(request.band(), mission -> mission
                .targetMapDifficulty(pb.difficulty())
                .targetAcc(Rounding.round(acc - share * (1 - acc), 4)));
    }

    MissionTarget halfPb(MissionRequest request) {
        PbPlay pb = pickPb(request);
        if (pb == null)
            return null;
        int middle = pb.size() / 2;
        double first = average(pb, i -> i < middle);
        double second = average(pb, i -> i >= middle);
        boolean wantsWeaker = request.band() == MissionBand.easy || request.band() == MissionBand.medium;
        boolean onFirst = first < second == wantsWeaker;
        return onMap(request.band(), pb, MissionNoteTarget.builder()
                .from(onFirst ? 0 : middle)
                .to(onFirst ? middle : pb.size())
                .average(justAbove(onFirst ? first : second))
                .build());
    }

    MissionTarget trailingPb(MissionRequest request) {
        if (request.band() != MissionBand.extreme)
            return MissionBuilderService.failBuild("only-extreme");
        PbPlay pb = pickPb(request);
        if (pb == null)
            return null;
        if (pb.notes().halftimeAccuracy() >= pb.notes().accuracy())
            return MissionBuilderService.failBuild("pb-was-ahead-at-halftime");
        return MissionTarget.of(request.band(), mission -> mission
                .targetMapDifficulty(pb.difficulty())
                .targetAcc(Rounding.round(pb.notes().accuracy(), 4)));
    }

    MissionTarget weakSpot(MissionRequest request) {
        PbPlay pb = pickPb(request);
        if (pb == null)
            return null;
        if (!pb.notes().chart().tempo().isKnown())
            return MissionBuilderService.failBuild("map-without-a-tempo");
        List<WeakSpot> weakest = weakSpots(pb, request.category().getCode());
        if (weakest.isEmpty())
            return MissionBuilderService.failBuild("no-weak-spot");
        WeakSpot picked = weakest.get(request.rng().nextInt(weakest.size()));
        double share = switch (request.band()) {
            case easy -> 0;
            case medium -> 0.03;
            case hard -> 0.06;
            case extreme -> 0.10;
        };
        return onMap(request.band(), pb, MissionNoteTarget.builder()
                .to(pb.size())
                .pattern(picked.pattern())
                .pbAverage(Rounding.round(picked.average(), 2))
                .average(justAbove(picked.average() + share * (PERFECT_CUT - picked.average())))
                .build());
    }

    private List<WeakSpot> weakSpots(PbPlay pb, String categoryCode) {
        PbLosses losses = new PbLosses(pb.notes().points(),
                noteDifficultyService.find(pb.difficulty().getId()).orElse(null));
        List<SwingStep> steps = ChartFlow.read(pb.notes().chart());
        return WEAK_SPOT_PATTERNS.stream()
                .filter(pattern -> pattern.canBeOn(categoryCode))
                .flatMap(pattern -> weakSpot(pattern, pattern.notesIn(steps), losses).stream())
                .sorted(Comparator.comparingDouble(WeakSpot::lost).reversed())
                .limit(WEAKEST_PATTERNS)
                .toList();
    }

    private static Optional<WeakSpot> weakSpot(ChartPattern pattern, int[] notes, PbLosses losses) {
        int[] hits = IntStream.of(notes).filter(losses::isHit).toArray();
        int[] rest = NoteLosses.without(losses.hits(note -> true), hits);
        if (hits.length < MIN_PATTERN_NOTES || rest.length < MIN_PATTERN_NOTES)
            return Optional.empty();
        double unexpected = losses.sample(hits).mean() - losses.sample(rest).mean() - losses.expectedGap(hits, rest);
        return unexpected <= 0 ? Optional.empty()
                : Optional.of(new WeakSpot(pattern, IntStream.of(notes).map(losses::points).average().orElseThrow(),
                        unexpected * hits.length));
    }

    public int countPlayersRecording(List<Long> userIds) {
        return playRepository.countPlayersSince(userIds, recently());
    }

    private MissionNoteTarget worstSection(PbPlay pb, MissionBand band) {
        Chart chart = pb.notes().chart();
        List<int[]> players = playRepository
                .findLatestCutsPerPlayer(pb.difficulty().getId(), WORST_SECTION_PLAYERS).stream()
                .map(PlayNotes::points)
                .filter(points -> points.length == pb.size())
                .toList();
        if (players.size() < WORST_SECTION_MIN_PLAYERS || !chart.tempo().isKnown())
            return MissionBuilderService.failBuild("too-few-players-to-find-the-worst-section");
        int from = lowestStretch(IntStream.range(0, pb.size())
                .mapToLong(i -> players.stream().mapToLong(points -> points[i]).sum())
                .toArray());
        int to = from + WORST_SECTION_NOTES;
        return lowestCutBetween(pb, from, to, band.ordinal())
                .startsAt(chart.tempo().secondsAt(pb.chart().get(from).beat()))
                .endsAt(chart.tempo().secondsAt(pb.chart().get(to - 1).beat()))
                .build();
    }

    private static int lowestStretch(long[] totals) {
        long stretch = Arrays.stream(totals, 0, WORST_SECTION_NOTES).sum();
        long lowest = stretch;
        int from = 0;
        for (int next = WORST_SECTION_NOTES; next < totals.length; next++) {
            stretch += totals[next] - totals[next - WORST_SECTION_NOTES];
            if (stretch < lowest) {
                lowest = stretch;
                from = next - WORST_SECTION_NOTES + 1;
            }
        }
        return from;
    }

    private static MissionNoteTarget.MissionNoteTargetBuilder lowestCutBetween(PbPlay pb, int from, int to,
            int skipped) {
        int[] cuts = Arrays.stream(pb.notes().points(), from, to).sorted().toArray();
        return MissionNoteTarget.builder().from(from).to(to)
                .cut(Math.clamp(cuts[skipped], LOWEST_CUT_ASKED, HIGHEST_CUT_ASKED));
    }

    private static double average(PbPlay pb, IntPredicate counts) {
        return IntStream.range(0, pb.size()).filter(counts).map(i -> pb.notes().points()[i]).average().orElseThrow();
    }

    private static double justAbove(double average) {
        return Rounding.round(average + 0.01, 2);
    }

    private static int roundTo(int step, int value) {
        return step * Math.round((float) value / step);
    }

    private static MissionTarget onMap(MissionBand band, PbPlay pb, MissionNoteTarget target) {
        return MissionTarget.of(band, mission -> mission.targetMapDifficulty(pb.difficulty()).noteTarget(target));
    }

    private PbPlay pickPb(MissionRequest request) {
        List<Instant> pbs = playRepository.findNormalSpeedPbTimes(request.userId(), request.category().getId(),
                modifierCacheService.getSpeedUpIds().toArray(UUID[]::new),
                ScoreService.PLAY_MATCH_WINDOW.toSeconds(), PB_PLAYS);
        if (pbs.isEmpty())
            return MissionBuilderService.failBuild("no-recorded-pb");
        Play play = playRepository
                .findById(new Play.Key(request.userId(), pbs.get(request.rng().nextInt(pbs.size())))).orElseThrow();
        MapDifficulty difficulty = mapDifficultyRepository.findById(play.getMapDifficultyId()).orElseThrow();
        Chart chart = noteLayoutService.findChart(difficulty.getId()).orElseThrow();
        PlayNotes notes = PlayNotes.of(play, chart, difficulty.getMaxScore());
        if (!notes.reachedTheEnd() || !notes.hasAccuracy() || notes.points().length < MIN_NOTES)
            return MissionBuilderService.failBuild("pb-notes-not-usable");
        return new PbPlay(difficulty, notes);
    }

    private MissionTarget countOnceRecorded(MissionRequest request, IntSupplier pacedCount) {
        if (countPlayersRecording(List.of(request.userId())) == 0)
            return MissionBuilderService.failBuild("no-recorded-plays");
        int count = pacedCount.getAsInt();
        return MissionTarget.of(request.band(), mission -> mission.targetCount(count));
    }

    private static Instant recently() {
        return Instant.now().minus(RECENT);
    }
}
