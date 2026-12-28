package com.accsaber.backend.service.score;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.response.ModifierResponse;
import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Cell;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.CutCount;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Pause;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Point;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Swing;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Timeline;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.repository.score.PlayRepository.PlayView;
import com.accsaber.backend.util.Chart;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.NoteLayouts;
import com.accsaber.backend.util.Rounding;

final class PlayMapper {

    private static final int LEFT = 0;
    private static final int DOT = 8;

    private record Place(int hand, int x, int y, int direction) {

        private static Place of(ChartNote note) {
            return new Place(note.hand(), note.x(), note.y(), note.direction());
        }
    }

    private static final class HandTotals {

        private final int[] cuts = new int[PlayCuts.MAX_POINTS + 1];
        private int notes;
        private int hits;
        private int misses;
        private int points;
        private int swings;
        private double distance;

        private void add(NoteCut cut) {
            notes++;
            if (!cut.isHit()) {
                misses += cut.type() == ScoreType.miss ? 1 : 0;
                return;
            }
            hits++;
            points += cut.points();
            cuts[cut.points()]++;
            if (cut.swing() != null) {
                swings++;
                distance += Math.abs(cut.swing().offset());
            }
        }

        private int badCuts() {
            return notes - hits - misses;
        }

        private Double accuracy() {
            return average(points, notes * PlayCuts.MAX_POINTS, 5);
        }

        private Double cut() {
            return average(points, hits, 2);
        }

        private Double offset() {
            return average(distance, swings, 2);
        }

        private static Double average(double sum, int count, int scale) {
            return count == 0 ? null : Rounding.round(sum / count, scale);
        }
    }

    private record Unpacked(List<NoteCut> cuts, HandTotals left, HandTotals right, List<ChartNote> bombHits,
            List<ChartNote> wallHits, List<Pause> pauses, RunningAccuracy running) {
    }

    private PlayMapper() {
    }

    static PlayResponse toResponse(PlayView view, Chart chart, List<ModifierResponse> modifiers) {
        return toResponse(view, chart, modifiers, unpack(view, chart));
    }

    static PlayDetailResponse toDetail(PlayView view, Chart chart, List<ModifierResponse> modifiers) {
        Unpacked play = unpack(view, chart);
        return new PlayDetailResponse(toResponse(view, chart, modifiers, play), cells(play.cuts(), chart),
                cutCounts(play), chart.tempo().isKnown() ? timeline(play, chart) : null);
    }

    static List<PlayNoteResponse> toNotes(Play play, Chart chart) {
        List<NoteCut> cuts = PlayCuts.unpack(play.getCuts(), play.getSwings());
        return IntStream.range(0, cuts.size())
                .mapToObj(i -> toNote(chart.notes().get(i), cuts.get(i), chart))
                .toList();
    }

    static List<PlayNoteResponse> mirrored(List<PlayNoteResponse> notes) {
        return notes.stream().map(PlayMapper::mirrored).toList();
    }

    private static PlayNoteResponse mirrored(PlayNoteResponse note) {
        ChartNote other = new ChartNote((float) note.beat(), note.x(), note.y(), note.hand(), note.direction())
                .mirrored();
        Swing swing = note.swing();
        return new PlayNoteResponse(note.beat(), note.time(), other.hand(), other.x(), other.y(), other.direction(),
                note.type(), note.pre(), note.center(), note.post(),
                swing == null ? null : new Swing(-swing.offset(), swing.angle() == null ? null : -swing.angle(),
                        swing.preSwingAngle(), swing.postSwingAngle(), swing.timing(), swing.speed()));
    }

    private static PlayNoteResponse toNote(ChartNote note, NoteCut cut, Chart chart) {
        boolean hit = cut.isHit();
        return new PlayNoteResponse(Rounding.round(note.beat(), 3),
                chart.tempo().isKnown() ? chart.secondsAt(note) : null,
                note.hand(), note.x(), note.y(), note.direction(), cut.type(), hit ? cut.pre() : null,
                hit ? cut.center() : null, hit ? cut.post() : null,
                cut.swing() == null ? null : rounded(cut.swing(), note.direction() != DOT));
    }

    private static Unpacked unpack(PlayView view, Chart chart) {
        Play play = view.getPlay();
        List<NoteCut> cuts = PlayCuts.unpack(play.getCuts(), play.getSwings());
        HandTotals left = new HandTotals();
        HandTotals right = new HandTotals();
        for (int i = 0; i < cuts.size(); i++) {
            (chart.notes().get(i).hand() == LEFT ? left : right).add(cuts.get(i));
        }
        List<ChartNote> bombHits = NoteLayouts.decode(play.getBombHits());
        List<ChartNote> wallHits = play.getWallHits() == null ? null : NoteLayouts.decode(play.getWallHits());
        return new Unpacked(cuts, left, right, bombHits, wallHits,
                play.getPauseInfo() == null ? null : PlayCuts.unpackPauses(play.getPauseInfo()),
                running(chart, cuts, comboBreaks(bombHits, wallHits), view.getMapDifficulty().getMaxScore()));
    }

    static RunningAccuracy running(Chart chart, List<NoteCut> cuts, List<ChartNote> comboBreaks,
            Integer mapMaxScore) {
        int[] maxScores = RunningAccuracy.maxScores(chart.notes().size());
        boolean hasChains = !Objects.equals(mapMaxScore, maxScores[maxScores.length - 1]);
        return hasChains ? null : RunningAccuracy.of(chart.notes(), cuts, comboBreaks, maxScores);
    }

    static List<ChartNote> comboBreaks(List<ChartNote> bombHits, List<ChartNote> wallHits) {
        return Stream.of(bombHits, wallHits)
                .filter(Objects::nonNull)
                .flatMap(Collection::stream)
                .sorted(Comparator.comparingDouble(ChartNote::beat))
                .toList();
    }

    private static PlayResponse toResponse(PlayView view, Chart chart, List<ModifierResponse> modifiers,
            Unpacked unpacked) {
        Play play = view.getPlay();
        List<UUID> modifierIds = List.of(play.getModifierIds());
        HandTotals left = unpacked.left();
        HandTotals right = unpacked.right();
        RunningAccuracy running = unpacked.running();
        return PlayResponse.builder()
                .endedAt(play.getEndedAt())
                .map(MapDifficultyRef.of(view.getMapDifficulty()))
                .endType(play.getEndType())
                .scored(view.getScored())
                .accuracy(accuracyAt(unpacked, unpacked.cuts().size() - 1))
                .scoreNoMods(running == null ? null : running.score())
                .maxCombo(running == null ? null : running.maxCombo())
                .streak115(running == null ? null : running.streak115())
                .notesPlayed(unpacked.cuts().size())
                .mapNotes(chart.notes().size())
                .misses(left.misses + right.misses)
                .badCuts(left.badCuts() + right.badCuts())
                .bombHits(unpacked.bombHits().size())
                .wallHits(unpacked.wallHits() == null ? null : unpacked.wallHits().size())
                .pauses(play.getPauses())
                .finishedTime(play.getFinishedTime() == null ? null : Rounding.round(play.getFinishedTime(), 2))
                .leftCut(left.cut())
                .rightCut(right.cut())
                .leftOffset(left.offset())
                .rightOffset(right.offset())
                .modifiers(modifiers.stream().filter(modifier -> modifierIds.contains(modifier.getId())).toList())
                .hasReplay(play.getReplayId() != null)
                .build();
    }

    private static Double accuracyAt(Unpacked play, int note) {
        return play.running() == null ? null : Rounding.round(play.running().accuracies()[note], 5);
    }

    private static List<CutCount> cutCounts(Unpacked play) {
        return IntStream.rangeClosed(0, PlayCuts.MAX_ACC)
                .map(lost -> PlayCuts.MAX_POINTS - lost)
                .mapToObj(points -> new CutCount(points, play.left().cuts[points], play.right().cuts[points],
                        play.running() == null ? null : play.running().streaks()[points]))
                .toList();
    }

    private static List<Cell> cells(List<NoteCut> cuts, Chart chart) {
        return IntStream.range(0, cuts.size()).boxed()
                .collect(Collectors.groupingBy(i -> Place.of(chart.notes().get(i)), LinkedHashMap::new,
                        Collectors.mapping(cuts::get, Collectors.toList())))
                .entrySet().stream()
                .map(cell -> toCell(cell.getKey(), cell.getValue()))
                .toList();
    }

    private static Cell toCell(Place place, List<NoteCut> cuts) {
        return new Cell(place.hand(), place.x(), place.y(), place.direction(), count(cuts, ScoreType.normal),
                count(cuts, ScoreType.miss), count(cuts, ScoreType.badCut), sum(cuts, NoteCut::pre),
                sum(cuts, NoteCut::center), sum(cuts, NoteCut::post),
                cuts.stream().map(NoteCut::swing).filter(Objects::nonNull).reduce(PlayMapper::add)
                        .map(sum -> rounded(sum, place.direction() != DOT)).orElse(null));
    }

    private static int count(List<NoteCut> cuts, ScoreType type) {
        return (int) cuts.stream().filter(cut -> cut.type() == type).count();
    }

    private static int sum(List<NoteCut> cuts, ToIntFunction<NoteCut> points) {
        return cuts.stream().mapToInt(points).sum();
    }

    private static Swing add(Swing total, Swing swing) {
        return new Swing(total.offset() + swing.offset(), total.angle() + swing.angle(),
                total.preSwingAngle() + swing.preSwingAngle(), total.postSwingAngle() + swing.postSwingAngle(),
                total.timing() + swing.timing(), total.speed() + swing.speed());
    }

    private static Swing rounded(Swing sum, boolean hasArrow) {
        return new Swing(Rounding.round(sum.offset(), 4), hasArrow ? Rounding.round(sum.angle(), 2) : null,
                Rounding.round(sum.preSwingAngle(), 2), Rounding.round(sum.postSwingAngle(), 2), sum.timing(),
                sum.speed());
    }

    private static Timeline timeline(Unpacked play, Chart chart) {
        return new Timeline(points(play, chart),
                secondsOf(notesWith(ScoreType.miss, play, chart), chart),
                secondsOf(notesWith(ScoreType.badCut, play, chart), chart),
                secondsOf(play.bombHits(), chart),
                play.wallHits() == null ? null : secondsOf(play.wallHits(), chart), play.pauses());
    }

    private static List<Point> points(Unpacked play, Chart chart) {
        HandTotals left = new HandTotals();
        HandTotals right = new HandTotals();
        Map<Integer, Point> bySecond = new LinkedHashMap<>();
        for (int i = 0; i < play.cuts().size(); i++) {
            ChartNote note = chart.notes().get(i);
            (note.hand() == LEFT ? left : right).add(play.cuts().get(i));
            int second = (int) chart.tempo().secondsAt(note.beat());
            bySecond.put(second, new Point(second, accuracyAt(play, i), left.accuracy(), right.accuracy()));
        }
        return List.copyOf(bySecond.values());
    }

    private static List<ChartNote> notesWith(ScoreType type, Unpacked play, Chart chart) {
        return IntStream.range(0, play.cuts().size())
                .filter(i -> play.cuts().get(i).type() == type)
                .mapToObj(chart.notes()::get)
                .toList();
    }

    private static List<Double> secondsOf(List<ChartNote> notes, Chart chart) {
        return notes.stream().map(note -> Rounding.round(chart.tempo().secondsAt(note.beat()), 2)).toList();
    }
}
