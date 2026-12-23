package com.accsaber.backend.service.score;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.accsaber.backend.model.dto.request.score.PluginNote;
import com.accsaber.backend.model.dto.request.score.PluginNote.CutInfo;
import com.accsaber.backend.model.dto.request.score.PluginNote.Hand;
import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.request.score.PluginSubmitRequest;
import com.accsaber.backend.model.dto.response.ModifierResponse;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.repository.score.PlayRepository.PlayView;
import com.accsaber.backend.service.score.PlayQueryService.PlayedChart;
import com.accsaber.backend.util.Chart;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.NoteLayouts;
import com.accsaber.backend.util.Tempo;
import com.accsaber.backend.service.score.ReplayMotion.HsvConfig;

final class PlayRecordings {

    static final int FRAMES = 40;
    static final String HSV_CONFIG = "{\"judgments\":[{\"text\":\"ok\"},{\"threshold\":115,\"text\":\"%s\",\"color\":[1,0,0.2,1]},],}";
    private static final ModifierResponse FASTER_SONG = ModifierResponse.builder().id(UUID.randomUUID()).code("FS").build();
    private static final Chart CHART = new Chart(List.of(
            new ChartNote(2, 1, 0, 0, 1),
            new ChartNote(4, 2, 0, 1, 2),
            new ChartNote(6, 3, 2, 1, 8)), Tempo.of(120, Stream.empty()));

    private PlayRecordings() {
    }

    static PlayRecording recording(boolean leftHanded) {
        Map map = Map.builder().songHash("HASH").songName("Song").mapAuthor("Mapper").build();
        PlayView view = new PlayMapperTest.View(play(leftHanded), MapDifficulty.builder().map(map)
                .difficulty(Difficulty.EXPERT_PLUS).characteristic("Standard").maxScore(115 * 5).build(), true);
        PlayedChart played = new PlayedChart(view, PlayMapper.toResponse(view, CHART, List.of(FASTER_SONG)), CHART);
        return PlayRecording.of(played, "Näme", motion(leftHanded));
    }

    private static Play play(boolean leftHanded) {
        PluginSubmitRequest body = new PluginSubmitRequest();
        CutInfo cut = new CutInfo(70, 70, 13, 30, 30, 40.0, 0.0, 100.0, 60.0, 10, 1200);
        body.setNoteInfo(leftHanded
                ? List.of(note(ScoreType.normal, Hand.right, cut, 2, 2, 0), note(ScoreType.miss, Hand.left, null, 4, 1, 0),
                        note(ScoreType.badCut, Hand.left, null, 6, 0, 2))
                : List.of(note(ScoreType.normal, Hand.left, cut, 2, 1, 0), note(ScoreType.miss, Hand.right, null, 4, 2, 0),
                        note(ScoreType.badCut, Hand.right, null, 6, 3, 2)));
        PlayCuts.Packed packed = PlayCuts.pack(body, CHART.notes()).orElseThrow();
        return Play.builder().userId(76561198000000001L).endedAt(Instant.ofEpochSecond(1797000000))
                .endType(PlayEndType.failed).finishedTime(3.5f).modifierIds(new UUID[] { FASTER_SONG.getId() })
                .cuts(packed.cuts()).swings(packed.swings())
                .bombHits(NoteLayouts.encode(List.of(new ChartNote(3, 2, 0, 0, 0))))
                .wallHits(NoteLayouts.encode(List.of(new ChartNote(5, 3, 0, 0, 0))))
                .pauseInfo(new Float[] { 1.25f, 3.2f }).build();
    }

    private static PluginNote note(ScoreType type, Hand hand, CutInfo cut, float beat, int x, int y) {
        return new PluginNote(type, hand, 115, cut, beat, x, y);
    }

    private static ReplayMotion motion(boolean leftHanded) {
        float[][] channels = new float[24][FRAMES];
        for (int channel = 0; channel < 24; channel++) {
            for (int frame = 0; frame < FRAMES; frame++) {
                channels[channel][frame] = switch (channel) {
                    case 0 -> frame / 10f;
                    case 1, 8, 15 -> channel + frame / 10f;
                    case 7, 14, 21 -> 1;
                    case 22 -> 17.5f;
                    case 23 -> frame < 35 ? 1.8f : 1.7f;
                    default -> 0;
                };
            }
        }
        float[][] colors = new float[9][];
        for (int color = 0; color < colors.length; color++) {
            colors[color] = new float[] { color / 10f, 0.25f, 0.5f, 1 };
        }
        return new ReplayMotion(leftHanded, colors, true, channels, new HsvConfig(true, HSV_CONFIG));
    }
}
