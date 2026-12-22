package com.accsaber.backend.service.score;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.ToIntFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.accsaber.backend.model.dto.request.score.PluginNote;
import com.accsaber.backend.model.dto.request.score.PluginNote.CutInfo;
import com.accsaber.backend.model.dto.request.score.PluginNote.Hand;
import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.request.score.PluginSubmitRequest;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Pause;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Swing;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.Deflate;
import com.accsaber.backend.util.NoteLayouts;
import com.accsaber.backend.util.Rounding;

final class PlayCuts {

    private static final int BOMB_MAX_SCORE = 0;
    private static final int CHAIN_LINK_MAX_SCORE = 20;
    private static final int MAX_HITS = 1000;
    private static final int COLUMNS = 4;
    private static final int MAX_PRE = 70;
    private static final int MAX_POST = 30;
    static final int MAX_ACC = 15;
    static final int MAX_POINTS = MAX_PRE + MAX_ACC + MAX_POST;
    private static final int MISS = 241;
    private static final int BAD_CUT = 242;
    private static final int SWING_BYTES = 11;
    private static final double OFFSET_STEPS_PER_MM = 10_000;
    private static final double ANGLE_STEPS_PER_DEGREE = 100;
    private static final int MAX_OFFSET = 8_000_000;
    private static final int MAX_ANGLE = 18_000;
    private static final int FULL_PRE_SWING = 10_000;
    private static final int FULL_POST_SWING = 6_000;
    private static final int TIMING_STEP = 2;
    private static final int SPEED_STEP = 50;

    record Packed(byte[] cuts, byte[] swings, byte[] bombHits, byte[] wallHits, Float[] pauseInfo) {
    }

    private record Cut(PluginNote note, ChartNote position) {
    }

    private record Alignment(List<PluginNote> notes, boolean mirrored) {
    }

    private PlayCuts() {
    }

    static List<PluginNote> counted(PluginSubmitRequest body) {
        return noteInfo(body).filter(PlayCuts::isCounted).toList();
    }

    static Optional<Packed> pack(PluginSubmitRequest body, List<ChartNote> layout) {
        List<PluginNote> notes = counted(body);
        if (notes.size() > layout.size() || !notes.stream().allMatch(PlayCuts::isComplete)) {
            return Optional.empty();
        }
        return Stream.of(false, true)
                .map(mirrored -> new Alignment(align(notes, layout, mirrored), mirrored))
                .max(Comparator.comparingInt(alignment -> alignment.notes().size()))
                .filter(alignment -> !alignment.notes().isEmpty())
                .map(alignment -> new Packed(packCuts(alignment.notes()),
                        packSwings(alignment.notes(), alignment.mirrored()),
                        packBombHits(body, alignment.mirrored()), packWallHits(body, alignment.mirrored()),
                        packPauses(body)));
    }

    static List<NoteCut> unpack(byte[] cuts, byte[] swings) {
        byte[] columns = Deflate.decompress(cuts);
        int notes = 0;
        int hits = 0;
        while (notes + 2 * hits < columns.length) {
            if (Byte.toUnsignedInt(columns[notes++]) <= MAX_ACC) {
                hits++;
            }
        }
        List<Swing> played = swings == null ? Collections.nCopies(hits, null) : unpackSwings(swings);
        List<NoteCut> unpacked = new ArrayList<>(notes);
        int hit = 0;
        for (int i = 0; i < notes; i++) {
            int center = Byte.toUnsignedInt(columns[i]);
            if (center <= MAX_ACC) {
                unpacked.add(new NoteCut(ScoreType.normal, MAX_PRE - columns[notes + hit], center,
                        MAX_POST - columns[notes + hits + hit], played.get(hit)));
                hit++;
            } else {
                unpacked.add(new NoteCut(center == MISS ? ScoreType.miss : ScoreType.badCut, 0, 0, 0, null));
            }
        }
        return unpacked;
    }

    static List<Pause> unpackPauses(Float[] pauseInfo) {
        return IntStream.range(0, pauseInfo.length / 2)
                .mapToObj(pause -> new Pause(Rounding.round(pauseInfo[2 * pause], 2),
                        Rounding.round(pauseInfo[2 * pause + 1], 2)))
                .toList();
    }

    private static List<Swing> unpackSwings(byte[] swings) {
        byte[] columns = Deflate.decompress(swings);
        int hits = columns.length / SWING_BYTES;
        return IntStream.range(0, hits)
                .mapToObj(hit -> new Swing(
                        unzigzag(read(columns, hit, hits, 3)) / OFFSET_STEPS_PER_MM,
                        unzigzag(read(columns, 3 * hits + hit, hits, 2)) / ANGLE_STEPS_PER_DEGREE,
                        (FULL_PRE_SWING - read(columns, 5 * hits + hit, hits, 2)) / ANGLE_STEPS_PER_DEGREE,
                        (FULL_POST_SWING - read(columns, 7 * hits + hit, hits, 2)) / ANGLE_STEPS_PER_DEGREE,
                        unzigzag(read(columns, 9 * hits + hit, hits, 1)) * TIMING_STEP,
                        read(columns, 10 * hits + hit, hits, 1) * SPEED_STEP))
                .toList();
    }

    private static int read(byte[] columns, int start, int hits, int bytes) {
        int value = 0;
        for (int i = 0; i < bytes; i++) {
            value |= Byte.toUnsignedInt(columns[start + i * hits]) << i * Byte.SIZE;
        }
        return value;
    }

    private static Stream<PluginNote> noteInfo(PluginSubmitRequest body) {
        return body.getNoteInfo() == null ? Stream.empty() : body.getNoteInfo().stream().filter(Objects::nonNull);
    }

    private static boolean isCounted(PluginNote note) {
        return note.scoreType() != ScoreType.bomb && (note.maxScore() == null
                || note.maxScore() != BOMB_MAX_SCORE && note.maxScore() != CHAIN_LINK_MAX_SCORE);
    }

    private static byte[] packBombHits(PluginSubmitRequest body, boolean mirrored) {
        return NoteLayouts.encode(noteInfo(body)
                .filter(note -> note.scoreType() == ScoreType.bomb)
                .filter(note -> note.beat() != null && note.posX() != null && note.posY() != null)
                .limit(MAX_HITS)
                .map(note -> new ChartNote(note.beat(), column(note.posX(), 1, mirrored), note.posY(), 0, 0))
                .toList());
    }

    private static byte[] packWallHits(PluginSubmitRequest body, boolean mirrored) {
        if (body.getWallInfo() == null) {
            return null;
        }
        return NoteLayouts.encode(body.getWallInfo().stream()
                .filter(wall -> wall != null && wall.beat() != null && wall.posX() != null && wall.posY() != null
                        && wall.width() != null)
                .limit(MAX_HITS)
                .map(wall -> new ChartNote(wall.beat(), column(wall.posX(), wall.width(), mirrored), wall.posY(), 0, 0))
                .toList());
    }

    private static Float[] packPauses(PluginSubmitRequest body) {
        if (body.getPauseInfo() == null) {
            return null;
        }
        return body.getPauseInfo().stream()
                .filter(pause -> pause != null && isSeconds(pause.time()) && isSeconds(pause.duration()))
                .limit(MAX_HITS)
                .flatMap(pause -> Stream.of(pause.time(), pause.duration()))
                .toArray(Float[]::new);
    }

    private static boolean isSeconds(Float value) {
        return value != null && value >= 0 && Float.isFinite(value);
    }

    private static boolean isComplete(PluginNote note) {
        return note.scoreType() != null && note.hand() != null && note.beat() != null && note.posX() != null
                && note.posY() != null
                && (note.scoreType() != ScoreType.normal || isPossible(note.cutInfo()));
    }

    private static boolean isPossible(CutInfo cut) {
        return cut != null
                && within(cut.preSwingMax(), MAX_PRE) && within(cut.preSwingValue(), cut.preSwingMax())
                && within(cut.postSwingMax(), MAX_POST) && within(cut.postSwingValue(), cut.postSwingMax())
                && within(cut.accValue(), MAX_ACC);
    }

    private static boolean within(Integer points, int max) {
        return points != null && points >= 0 && points <= max;
    }

    private static List<PluginNote> align(List<PluginNote> notes, List<ChartNote> layout, boolean mirrored) {
        List<Cut> cuts = notes.stream()
                .map(note -> new Cut(note, position(note, mirrored)))
                .sorted(Comparator.comparing(Cut::position, ChartNote.ORDER))
                .toList();
        int matched = 0;
        while (matched < cuts.size() && cuts.get(matched).position().samePlace(layout.get(matched))) {
            matched++;
        }
        if (matched < cuts.size() && !cuts.get(matched).position().sameMoment(cuts.getLast().position())) {
            return List.of();
        }
        return cuts.subList(0, matched).stream().map(Cut::note).toList();
    }

    private static ChartNote position(PluginNote note, boolean mirrored) {
        int hand = note.hand() == Hand.left ? 0 : 1;
        return new ChartNote(note.beat(), column(note.posX(), 1, mirrored), note.posY(), mirrored ? 1 - hand : hand, 0);
    }

    private static int column(int posX, int width, boolean mirrored) {
        return mirrored ? COLUMNS - width - posX : posX;
    }

    private static byte[] packCuts(List<PluginNote> notes) {
        List<CutInfo> hits = hits(notes);
        ByteArrayOutputStream columns = new ByteArrayOutputStream(notes.size() + 2 * hits.size());
        notes.forEach(note -> columns.write(switch (note.scoreType()) {
            case normal -> note.cutInfo().accValue();
            case miss -> MISS;
            case badCut, bomb -> BAD_CUT;
        }));
        hits.forEach(cut -> columns.write(cut.preSwingMax() - cut.preSwingValue()));
        hits.forEach(cut -> columns.write(cut.postSwingMax() - cut.postSwingValue()));
        return Deflate.compress(columns.toByteArray());
    }

    private static byte[] packSwings(List<PluginNote> notes, boolean mirrored) {
        List<CutInfo> hits = hits(notes);
        if (hits.isEmpty() || !hits.stream().allMatch(PlayCuts::hasSwing)) {
            return null;
        }
        int side = mirrored ? -1 : 1;
        ByteArrayOutputStream columns = new ByteArrayOutputStream(SWING_BYTES * hits.size());
        write(columns, hits, 3, cut -> zigzag(side * steps(cut.offset(), OFFSET_STEPS_PER_MM, MAX_OFFSET)));
        write(columns, hits, 2, cut -> zigzag(side * steps(cut.angle(), ANGLE_STEPS_PER_DEGREE, MAX_ANGLE)));
        write(columns, hits, 2,
                cut -> FULL_PRE_SWING - steps(cut.preSwingAngle(), ANGLE_STEPS_PER_DEGREE, FULL_PRE_SWING));
        write(columns, hits, 2,
                cut -> FULL_POST_SWING - steps(cut.postSwingAngle(), ANGLE_STEPS_PER_DEGREE, FULL_POST_SWING));
        write(columns, hits, 1, cut -> zigzag(steps(cut.timing(), 1.0 / TIMING_STEP, Byte.MAX_VALUE)));
        write(columns, hits, 1, cut -> Math.clamp(Math.round((float) cut.speed() / SPEED_STEP), 0, 255));
        return Deflate.compress(columns.toByteArray());
    }

    private static void write(ByteArrayOutputStream columns, List<CutInfo> hits, int bytes,
            ToIntFunction<CutInfo> value) {
        for (int i = 0; i < bytes; i++) {
            int shift = i * Byte.SIZE;
            hits.forEach(cut -> columns.write(value.applyAsInt(cut) >> shift));
        }
    }

    private static List<CutInfo> hits(List<PluginNote> notes) {
        return notes.stream()
                .filter(note -> note.scoreType() == ScoreType.normal)
                .map(PluginNote::cutInfo)
                .toList();
    }

    private static boolean hasSwing(CutInfo cut) {
        return cut.offset() != null && cut.angle() != null && cut.preSwingAngle() != null
                && cut.postSwingAngle() != null && cut.timing() != null && cut.speed() != null;
    }

    private static int steps(double value, double stepsPerUnit, int max) {
        return Math.clamp(Math.round(value * stepsPerUnit), -max, max);
    }

    private static int zigzag(int value) {
        return value << 1 ^ value >> 31;
    }

    private static int unzigzag(int value) {
        return value >>> 1 ^ -(value & 1);
    }
}
