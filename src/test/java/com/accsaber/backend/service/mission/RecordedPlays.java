package com.accsaber.backend.service.mission;

import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.function.IntUnaryOperator;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapDifficultyMetadata;
import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.model.entity.score.PlayEndType;
import com.accsaber.backend.util.Chart;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.Deflate;
import com.accsaber.backend.util.NoteLayouts;
import com.accsaber.backend.util.Tempo;

final class RecordedPlays {

    static final int NOTES = 80;
    static final Instant ENDED = Instant.parse("2026-12-17T15:40:02.120Z");
    static final Chart CHART = new Chart(IntStream.range(0, NOTES)
            .mapToObj(i -> i % 2 == 0 ? new ChartNote(i, 0, 0, 0, 1) : new ChartNote(i, 3, 2, 1, 0)).toList(),
            Tempo.of(60, Stream.of()));
    private static final int MAX_SCORE = 115 * (1 + 4 * 2 + 8 * 4 + (NOTES - 13) * 8);

    private RecordedPlays() {
    }

    static MapDifficulty difficulty() {
        return MapDifficulty.builder().id(UUID.randomUUID()).maxScore(MAX_SCORE)
                .metadata(MapDifficultyMetadata.builder().duration(100).build()).build();
    }

    static Play.PlayBuilder play(MapDifficulty difficulty, PlayEndType endType, IntUnaryOperator points) {
        return Play.builder().userId(42L).endedAt(ENDED).mapDifficultyId(difficulty.getId()).endType(endType)
                .modifierIds(new UUID[0]).cuts(cuts(NOTES, points)).bombHits(NoteLayouts.encode(List.of()));
    }

    static byte[] cuts(int notes, IntUnaryOperator points) {
        ByteArrayOutputStream columns = new ByteArrayOutputStream();
        byte[] centers = new byte[notes];
        Arrays.fill(centers, (byte) 15);
        columns.writeBytes(centers);
        IntStream.range(0, notes).forEach(i -> columns.write(115 - points.applyAsInt(i)));
        columns.writeBytes(new byte[notes]);
        return Deflate.compress(columns.toByteArray());
    }
}
