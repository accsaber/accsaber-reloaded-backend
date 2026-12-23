package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.model.dto.request.score.PluginNote;
import com.accsaber.backend.model.dto.request.score.PluginNote.CutInfo;
import com.accsaber.backend.model.dto.request.score.PluginNote.Hand;
import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.request.score.PluginPause;
import com.accsaber.backend.model.dto.request.score.PluginSubmitRequest;
import com.accsaber.backend.model.dto.request.score.PluginWallHit;
import com.accsaber.backend.model.dto.response.ModifierResponse;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Cell;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.CutCount;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Pause;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Point;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Swing;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.repository.score.PlayRepository.PlayView;
import com.accsaber.backend.util.Chart;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.Tempo;

class PlayMapperTest {

    private static final int MAX_SCORE = 115 * (1 + 4 * 2);
    private static final Chart CHART = new Chart(List.of(
            new ChartNote(2, 1, 0, 0, 1),
            new ChartNote(2, 2, 0, 1, 1),
            new ChartNote(3, 1, 0, 0, 1),
            new ChartNote(8, 3, 2, 1, 8),
            new ChartNote(20, 0, 0, 0, 0)), Tempo.of(120, Stream.empty()));

    private static final ModifierResponse FASTER_SONG = ModifierResponse.builder().id(UUID.randomUUID()).code("FS").build();
    private static final List<ModifierResponse> MODIFIERS = List.of(
            ModifierResponse.builder().id(UUID.randomUUID()).code("NF").build(), FASTER_SONG);

    record View(Play getPlay, MapDifficulty getMapDifficulty, boolean getScored) implements PlayView {
    }

    @Test
    void quitIsRatedOnTheNotesItReached() {
        PlayResponse play = PlayMapper.toResponse(quit(MAX_SCORE), CHART, MODIFIERS);

        assertThat(play.notesPlayed()).isEqualTo(4);
        assertThat(play.mapNotes()).isEqualTo(5);
        assertThat(play.misses()).isEqualTo(1);
        assertThat(play.wallHits()).isEqualTo(1);
        assertThat(play.finishedTime()).isEqualTo(4.12);
        assertThat(play.leftCut()).isEqualTo(112);
        assertThat(play.rightCut()).isEqualTo(105);
        assertThat(play.leftOffset()).isEqualTo(25.15);
        assertThat(play.rightOffset()).isEqualTo(12);
        assertThat(play.accuracy()).isEqualTo(0.68199);
        assertThat(play.scoreNoMods()).isEqualTo(549);
        assertThat(play.maxCombo()).isEqualTo(3);
        assertThat(play.streak115()).isEqualTo(1);
        assertThat(play.modifiers()).containsExactly(FASTER_SONG);
    }

    @Test
    void detailSplitsTheSamePlayByPlaceAndTime() {
        PlayDetailResponse detail = PlayMapper.toDetail(quit(MAX_SCORE), CHART, MODIFIERS);

        assertThat(detail.cells()).containsExactly(
                new Cell(0, 1, 0, 1, 2, 0, 0, 136, 28, 60, new Swing(-9.9, 8.25, 190.1, 119.91, -6, 2000)),
                new Cell(1, 2, 0, 1, 1, 0, 0, 65, 10, 30, new Swing(12, 4.0, 100, 60, 2, 1000)),
                new Cell(1, 3, 2, 8, 0, 1, 0, 0, 0, 0, null));
        assertThat(detail.cuts()).hasSize(16).startsWith(new CutCount(115, 1, 0, 1), new CutCount(114, 0, 0, 0))
                .contains(new CutCount(109, 1, 0, 1), new CutCount(105, 0, 1, 1));
        assertThat(detail.timeline().points()).containsExactly(
                new Point(1, 0.95478, 0.97391, 0.91304),
                new Point(4, 0.68199, 0.97391, 0.45652));
        assertThat(detail.timeline().misses()).containsExactly(4.0);
        assertThat(detail.timeline().wallHits()).containsExactly(3.0);
        assertThat(detail.timeline().bombHits()).isEmpty();
        assertThat(detail.timeline().pauses()).containsExactly(new Pause(2.5, 10.0));
    }

    @Test
    void notesKeepTheirExactSwingAndAMissHasNone() {
        List<PlayNoteResponse> notes = PlayMapper.toNotes(quit(MAX_SCORE).getPlay(), CHART);

        assertThat(notes).hasSize(4).startsWith(new PlayNoteResponse(2, 1.0, 0, 1, 0, 1, ScoreType.normal, 66, 13, 30,
                new Swing(-30.1, 2.1, 90.1, 60, -8, 900)));
        assertThat(notes).last().isEqualTo(
                new PlayNoteResponse(8, 4.0, 1, 3, 2, 8, ScoreType.miss, null, null, null, null));
    }

    @Test
    void dotsHaveNoArrowToBeOffFrom() {
        Chart dots = new Chart(List.of(new ChartNote(2, 1, 0, 0, 8), new ChartNote(3, 1, 0, 0, 8)), CHART.tempo());
        PluginSubmitRequest body = new PluginSubmitRequest();
        body.setNoteInfo(List.of(hit(Hand.left, 70, 15, 2, 1, new Swing(4, 180.0, 100, 60, 6, 1000)),
                hit(Hand.left, 70, 15, 3, 1, new Swing(-6, -178.0, 100, 60, 2, 1000))));

        assertThat(PlayMapper.toDetail(played(body, dots, MAX_SCORE), dots, MODIFIERS).cells()).extracting(Cell::swing)
                .containsExactly(new Swing(-2, null, 200, 120, 8, 2000));
    }

    @Test
    void mapWithChainsKeepsItsCutsAndHasNoAccuracy() {
        PlayDetailResponse detail = PlayMapper.toDetail(quit(MAX_SCORE + 20), CHART, MODIFIERS);

        assertThat(detail.play().accuracy()).isNull();
        assertThat(detail.play().scoreNoMods()).isNull();
        assertThat(detail.play().maxCombo()).isNull();
        assertThat(detail.play().streak115()).isNull();
        assertThat(detail.cuts()).startsWith(new CutCount(115, 1, 0, null));
        assertThat(detail.play().leftCut()).isEqualTo(112);
        assertThat(detail.timeline().points()).extracting(Point::left).containsExactly(0.97391, 0.97391);
    }

    @Test
    void mapWithoutATempoHasNoTimeline() {
        assertThat(PlayMapper.toDetail(quit(MAX_SCORE), new Chart(CHART.notes(), new Tempo(List.of())), MODIFIERS)
                .timeline()).isNull();
    }

    private static PlayView quit(int maxScore) {
        PluginSubmitRequest body = new PluginSubmitRequest();
        body.setNoteInfo(List.of(hit(Hand.left, 66, 13, 2, 1, new Swing(-30.1, 2.1, 90.1, 60, -8, 900)),
                hit(Hand.right, 65, 10, 2, 2, new Swing(12, 4.0, 100, 60, 2, 1000)),
                hit(Hand.left, 70, 15, 3, 1, new Swing(20.2, 6.15, 100, 59.91, 2, 1100)),
                new PluginNote(ScoreType.miss, Hand.right, 115, null, 8f, 3, 2)));
        body.setWallInfo(List.of(new PluginWallHit(6f, 0, 0, 1)));
        body.setPauseInfo(List.of(new PluginPause(2.5f, 10f)));
        return played(body, CHART, maxScore);
    }

    private static PlayView played(PluginSubmitRequest body, Chart chart, int maxScore) {
        PlayCuts.Packed packed = PlayCuts.pack(body, chart.notes()).orElseThrow();
        return new View(Play.builder().userId(1L).endedAt(Instant.EPOCH).endType(PlayEndType.quit).finishedTime(4.123f)
                .modifierIds(new UUID[] { FASTER_SONG.getId() }).cuts(packed.cuts()).swings(packed.swings())
                .bombHits(packed.bombHits()).wallHits(packed.wallHits())
                .pauseInfo(packed.pauseInfo()).build(),
                MapDifficulty.builder().map(new Map()).maxScore(maxScore).build(), false);
    }

    private static PluginNote hit(Hand hand, int pre, int center, float beat, int posX, Swing swing) {
        return new PluginNote(ScoreType.normal, hand, 115, new CutInfo(pre, 70, center, 30, 30, swing.offset(),
                swing.angle(), swing.preSwingAngle(), swing.postSwingAngle(), swing.timing(), swing.speed()), beat, posX, 0);
    }
}
