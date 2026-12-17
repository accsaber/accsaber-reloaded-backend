package com.accsaber.backend.service.score;

import java.io.ByteArrayOutputStream;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

import com.accsaber.backend.model.dto.request.score.PluginNote;
import com.accsaber.backend.model.dto.request.score.PluginNote.CutInfo;
import com.accsaber.backend.model.dto.request.score.PluginNote.Hand;
import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.request.score.PluginSubmitRequest;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.Deflate;
import com.accsaber.backend.util.NoteLayouts;

final class PlayCuts {

    private static final int BOMB_MAX_SCORE = 0;
    private static final int CHAIN_LINK_MAX_SCORE = 20;
    private static final int MAX_HITS = 1000;
    private static final int COLUMNS = 4;
    private static final int MAX_PRE = 70;
    private static final int MAX_POST = 30;
    private static final int MAX_ACC = 15;
    private static final int MISS = 241;
    private static final int BAD_CUT = 242;

    record Packed(byte[] cuts, byte[] bombHits, byte[] wallHits) {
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
                .map(alignment -> new Packed(packCuts(alignment.notes()), packBombHits(body, alignment.mirrored()),
                        packWallHits(body, alignment.mirrored())));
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
        List<CutInfo> hits = notes.stream()
                .filter(note -> note.scoreType() == ScoreType.normal)
                .map(PluginNote::cutInfo)
                .toList();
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
}
