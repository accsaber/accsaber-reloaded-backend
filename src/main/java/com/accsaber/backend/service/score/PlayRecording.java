package com.accsaber.backend.service.score;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.response.ModifierResponse;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Pause;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Swing;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.service.score.PlayQueryService.PlayedChart;
import com.accsaber.backend.util.Chart;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.NoteLayouts;
import com.accsaber.backend.util.Tempo;

record PlayRecording(PlayResponse summary, MapDifficulty difficulty, String playerId, String playerName,
        ReplayMotion motion, List<NoteEvent> notes, List<Pause> pauses, List<Step> steps) {

    private static final double MISSED_AFTER_SECONDS = 0.15;
    private static final double OFF_CENTER_MM_PER_POINT = 20;
    private static final int BOMB_COLOR = 3;
    private static final int BOMB_DIRECTION = 8;
    private static final float START_ENERGY = 0.5f;
    private static final float HIT_ENERGY = 0.01f;
    private static final float MISTAKE_ENERGY = 0.15f;

    record Cut(SaberCut saber, float speed, float timing, float angle, float distance, float preRating,
            float postRating, int points) {
    }

    record NoteEvent(ChartNote note, ScoreType type, float spawnTime, float time, Cut cut) {

        boolean isHit() {
            return type == ScoreType.normal;
        }

        int kind() {
            return switch (type) {
                case normal -> 1;
                case badCut -> 2;
                case miss -> 3;
                case bomb -> 4;
            };
        }
    }

    record Step(float time, ChartNote wall, int score, int combo, int multiplier, float multiplierProgress,
            float energy) {
    }

    private record Moment(float time, NoteEvent note, ChartNote wall) {
    }

    static PlayRecording of(PlayedChart played, String playerName, ReplayMotion motion) {
        Play play = played.view().getPlay();
        Chart chart = played.chart();
        List<NoteEvent> notes = chart.tempo().isKnown() ? noteEvents(play, chart, motion) : List.of();
        List<ChartNote> walls = play.getWallHits() == null || !chart.tempo().isKnown() ? List.of()
                : asPlayed(NoteLayouts.decode(play.getWallHits()), motion);
        return new PlayRecording(played.summary(), played.view().getMapDifficulty(), String.valueOf(play.getUserId()),
                playerName, motion, notes,
                play.getPauseInfo() == null ? List.of() : PlayCuts.unpackPauses(play.getPauseInfo()),
                steps(notes, walls, chart.tempo()));
    }

    List<Step> walls() {
        return steps.stream().filter(step -> step.wall() != null).toList();
    }

    Map map() {
        return difficulty.getMap();
    }

    List<String> modifiers() {
        return summary.modifiers().stream().map(ModifierResponse::getCode).toList();
    }

    int score() {
        return summary.scoreNoMods() == null ? 0 : summary.scoreNoMods();
    }

    float failTime() {
        return summary.endType() == PlayEndType.failed && summary.finishedTime() != null
                ? summary.finishedTime().floatValue()
                : 0;
    }

    private static List<NoteEvent> noteEvents(Play play, Chart chart, ReplayMotion motion) {
        List<NoteCut> cuts = PlayCuts.unpack(play.getCuts(), play.getSwings());
        List<ChartNote> notes = asPlayed(chart.notes(), motion);
        return Stream.concat(
                IntStream.range(0, cuts.size())
                        .mapToObj(i -> noteEvent(notes.get(i), cuts.get(i), chart.tempo(), motion)),
                asPlayed(NoteLayouts.decode(play.getBombHits()), motion).stream()
                        .map(bomb -> bombEvent(bomb, chart.tempo())))
                .sorted(Comparator.comparingDouble(NoteEvent::time))
                .toList();
    }

    private static NoteEvent noteEvent(ChartNote note, NoteCut cut, Tempo tempo, ReplayMotion motion) {
        double spawnTime = tempo.secondsAt(note.beat());
        if (cut.type() == ScoreType.miss) {
            return new NoteEvent(note, cut.type(), (float) spawnTime, (float) (spawnTime + MISSED_AFTER_SECONDS),
                    null);
        }
        Swing swing = cut.swing() != null ? cut.swing()
                : new Swing(OFF_CENTER_MM_PER_POINT * (PlayCuts.MAX_ACC - cut.center()), 0.0, 0, 0, 0, 0);
        double time = spawnTime - swing.timing() / 1000.0;
        return new NoteEvent(note, cut.type(), (float) spawnTime, (float) time, cutOf(note, cut, swing, time, motion));
    }

    private static Cut cutOf(ChartNote note, NoteCut cut, Swing swing, double time, ReplayMotion motion) {
        int side = motion.leftHanded() ? -1 : 1;
        double offset = side * swing.offset() / 1000;
        double angle = side * swing.angle();
        int frame = motion.frameAt(time);
        SaberCut saber = SaberCut.of(note, offset, angle, motion.blade(note.hand(), frame),
                motion.playerHeight(frame));
        return new Cut(saber, swing.speed() / 100f, swing.timing() / 1000f, (float) angle, (float) Math.abs(offset),
                (float) cut.pre() / PlayCuts.MAX_PRE, (float) cut.post() / PlayCuts.MAX_POST, cut.points());
    }

    private static NoteEvent bombEvent(ChartNote bomb, Tempo tempo) {
        float time = (float) tempo.secondsAt(bomb.beat());
        return new NoteEvent(new ChartNote(bomb.beat(), bomb.x(), bomb.y(), BOMB_COLOR, BOMB_DIRECTION),
                ScoreType.bomb, time, time, null);
    }

    private static List<ChartNote> asPlayed(List<ChartNote> notes, ReplayMotion motion) {
        return motion.leftHanded() ? notes.stream().map(ChartNote::mirrored).toList() : notes;
    }

    private static List<Step> steps(List<NoteEvent> notes, List<ChartNote> walls, Tempo tempo) {
        List<Moment> moments = Stream.concat(
                notes.stream().map(note -> new Moment(note.time(), note, null)),
                walls.stream().map(wall -> new Moment((float) tempo.secondsAt(wall.beat()), null, wall)))
                .sorted(Comparator.comparingDouble(Moment::time))
                .toList();
        ScoreMultiplier multiplier = new ScoreMultiplier();
        List<Step> steps = new ArrayList<>(moments.size());
        int score = 0;
        int combo = 0;
        float energy = START_ENERGY;
        for (Moment moment : moments) {
            if (moment.wall() == null && moment.note().isHit()) {
                score += moment.note().cut().points() * multiplier.next();
                combo++;
                energy = Math.min(1, energy + HIT_ENERGY);
            } else {
                multiplier.drop();
                combo = 0;
                energy = moment.wall() == null ? Math.max(0, energy - MISTAKE_ENERGY) : energy;
            }
            steps.add(new Step(moment.time(), moment.wall(), score, combo, multiplier.value(), multiplier.progress(),
                    energy));
        }
        return steps;
    }
}
