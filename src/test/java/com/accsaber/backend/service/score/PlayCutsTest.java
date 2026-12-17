package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.model.dto.request.score.PluginNote;
import com.accsaber.backend.model.dto.request.score.PluginNote.CutInfo;
import com.accsaber.backend.model.dto.request.score.PluginNote.Hand;
import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.request.score.PluginSubmitRequest;
import com.accsaber.backend.model.dto.request.score.PluginWallHit;
import com.accsaber.backend.service.score.PlayCuts.Packed;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.Deflate;
import com.accsaber.backend.util.NoteLayouts;

class PlayCutsTest {

    private static final List<ChartNote> LAYOUT = List.of(
            new ChartNote(1, 1, 0, 0, 1),
            new ChartNote(1, 2, 0, 1, 1),
            new ChartNote(2, 0, 1, 0, 2),
            new ChartNote(3, 3, 2, 1, 8));

    private static final PluginNote FIRST = hit(Hand.left, 70, 30, 15, 1, 1, 0);
    private static final PluginNote SECOND = hit(Hand.right, 68, 30, 12, 1, 2, 0);
    private static final PluginNote THIRD = mistake(ScoreType.miss, Hand.left, 2, 0, 1);
    private static final PluginNote FOURTH = mistake(ScoreType.badCut, Hand.right, 3, 3, 2);

    private static PluginNote hit(Hand hand, int pre, int post, int acc, float beat, int posX, int posY) {
        return new PluginNote(ScoreType.normal, hand, 115, new CutInfo(pre, 70, acc, post, 30), beat, posX, posY);
    }

    private static PluginNote bomb(ScoreType type, float beat, int posX, int posY) {
        return new PluginNote(type, Hand.right, 0, new CutInfo(0, 0, 0, 0, 0), beat, posX, posY);
    }

    private static PluginNote mistake(ScoreType type, Hand hand, float beat, int posX, int posY) {
        return new PluginNote(type, hand, 115, new CutInfo(0, 70, 0, 0, 30), beat, posX, posY);
    }

    private static PluginSubmitRequest play(List<PluginNote> notes) {
        PluginSubmitRequest body = new PluginSubmitRequest();
        body.setNoteInfo(notes);
        return body;
    }

    private static int[] stored(List<PluginNote> notes) {
        return PlayCuts.pack(play(notes), LAYOUT).map(Packed::cuts).map(Deflate::decompress)
                .map(PlayCutsTest::unsigned).orElse(null);
    }

    private static int[] unsigned(byte[] bytes) {
        int[] values = new int[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            values[i] = Byte.toUnsignedInt(bytes[i]);
        }
        return values;
    }

    @Test
    void storesMapOrderWhateverOrderTheNotesArriveIn() {
        assertThat(stored(List.of(FOURTH, SECOND, THIRD, FIRST)))
                .containsExactly(15, 12, 241, 242, 0, 2, 0, 0);
    }

    @Test
    void leftHandedPlayIsStoredAgainstTheUnmirroredMap() {
        List<PluginNote> mirrored = List.of(
                hit(Hand.right, 70, 30, 15, 1, 2, 0),
                hit(Hand.left, 68, 30, 12, 1, 1, 0),
                mistake(ScoreType.miss, Hand.right, 2, 3, 1),
                mistake(ScoreType.badCut, Hand.left, 3, 0, 2));

        assertThat(stored(mirrored)).containsExactly(15, 12, 241, 242, 0, 2, 0, 0);
    }

    @Test
    void hitBombsAndWallsKeepTheirPlaceAndDodgedBombsAreIgnored() {
        PluginSubmitRequest body = play(List.of(FIRST, bomb(ScoreType.bomb, 1.5f, 0, 2),
                bomb(ScoreType.miss, 1.6f, 1, 1), SECOND));
        body.setWallInfo(List.of(new PluginWallHit(1.75f, 0, 2, 3)));

        Packed packed = PlayCuts.pack(body, LAYOUT).orElseThrow();

        assertThat(NoteLayouts.decode(packed.bombHits())).containsExactly(new ChartNote(1.5f, 0, 2, 0, 0));
        assertThat(NoteLayouts.decode(packed.wallHits())).containsExactly(new ChartNote(1.75f, 0, 2, 0, 0));
    }

    @Test
    void leftHandedHitsAreStoredWhereTheMapHasThem() {
        PluginSubmitRequest body = play(List.of(hit(Hand.right, 70, 30, 15, 1, 2, 0),
                hit(Hand.left, 68, 30, 12, 1, 1, 0), mistake(ScoreType.miss, Hand.right, 2, 3, 1),
                bomb(ScoreType.bomb, 1.5f, 0, 2)));
        body.setWallInfo(List.of(new PluginWallHit(1.75f, 0, 0, 2)));

        Packed packed = PlayCuts.pack(body, LAYOUT).orElseThrow();

        assertThat(NoteLayouts.decode(packed.bombHits())).containsExactly(new ChartNote(1.5f, 3, 2, 0, 0));
        assertThat(NoteLayouts.decode(packed.wallHits())).containsExactly(new ChartNote(1.75f, 2, 0, 0, 0));
    }

    @Test
    void brokenHitsAreDroppedAndThePlayIsKept() {
        PluginSubmitRequest body = play(List.of(FIRST, SECOND,
                new PluginNote(ScoreType.bomb, null, 0, null, null, 1, 1)));
        body.setWallInfo(Arrays.asList(null, new PluginWallHit(2f, null, 0, 1)));

        Packed packed = PlayCuts.pack(body, LAYOUT).orElseThrow();

        assertThat(NoteLayouts.decode(packed.bombHits())).isEmpty();
        assertThat(NoteLayouts.decode(packed.wallHits())).isEmpty();
    }

    @Test
    void quitInTheMiddleOfADoubleKeepsEverythingBeforeIt() {
        List<ChartNote> layout = List.of(LAYOUT.get(0), LAYOUT.get(2), new ChartNote(2, 3, 2, 1, 8));

        assertThat(PlayCuts.pack(play(List.of(FIRST, hit(Hand.right, 70, 30, 15, 2, 3, 2))), layout)
                .map(Packed::cuts).map(Deflate::decompress)).hasValue(new byte[] { 15, 0, 0 });
    }

    @Test
    void chainHeadLosesNothingForThePostSwingItCannotHave() {
        PluginNote head = new PluginNote(ScoreType.normal, Hand.left, 85, new CutInfo(70, 70, 15, 0, 0), 1f, 1, 0);

        assertThat(stored(List.of(head))).containsExactly(15, 0, 0);
    }

    @Test
    void noteMissingBeforeTheLastBeatIsRefused() {
        assertThat(stored(List.of(FIRST, THIRD, FOURTH))).isNull();
    }

    @Test
    void cutPartsOutOfRangeAreRefused() {
        assertThat(stored(List.of(hit(Hand.left, 71, 30, 15, 1, 1, 0)))).isNull();
    }
}
