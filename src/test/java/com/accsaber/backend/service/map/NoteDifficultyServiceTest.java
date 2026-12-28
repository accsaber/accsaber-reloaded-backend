package com.accsaber.backend.service.map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.accsaber.backend.client.ComplexityModelClient;
import com.accsaber.backend.client.ComplexityModelClient.Health;
import com.accsaber.backend.client.ComplexityModelClient.NoteAccuracies;
import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapNoteLayout;
import com.accsaber.backend.repository.map.MapNoteLayoutRepository;
import com.accsaber.backend.repository.map.MapNoteLayoutRepository.UnratedLayout;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.NoteLayouts;

class NoteDifficultyServiceTest {

    private static final byte[] ZIP = { 1 };
    private static final byte[] TEMPO = { 2 };
    private static final byte[] NOTES = NoteLayouts.encode(List.of(new ChartNote(1, 2, 0, 0, 1),
            new ChartNote(1, 1, 0, 1, 1), new ChartNote(2, 0, 0, 0, 1)));

    private final MapNoteLayoutRepository layoutRepository = mock(MapNoteLayoutRepository.class);
    private final MapZipCache zipCache = mock(MapZipCache.class);
    private final ComplexityModelClient modelClient = mock(ComplexityModelClient.class);
    private final NoteDifficultyService service = new NoteDifficultyService(layoutRepository, zipCache, modelClient);

    private record Unrated(MapNoteLayout getLayout, MapDifficulty getMapDifficulty) implements UnratedLayout {
    }

    @BeforeEach
    void setUp() {
        UUID id = UUID.randomUUID();
        MapDifficulty difficulty = MapDifficulty.builder().id(id).map(Map.builder().songHash("hash").build())
                .difficulty(Difficulty.HARD).characteristic("Standard").build();
        when(layoutRepository.findSomeWithoutDifficulties())
                .thenReturn(List.of(new Unrated(new MapNoteLayout(id, NOTES, TEMPO, null), difficulty)));
        when(zipCache.getWithoutStoring("hash")).thenReturn(Optional.of(ZIP));
        when(modelClient.health()).thenReturn(Optional.of(new Health()));
    }

    @Test
    void modelOrderIsPutBackIntoTheOrderOfTheLayout() {
        rates(0.98, 0.9, 0.2);

        service.rateMissing();

        ArgumentCaptor<MapNoteLayout> saved = ArgumentCaptor.forClass(MapNoteLayout.class);
        verify(layoutRepository).save(saved.capture());
        assertThat(saved.getValue().getDifficulties()).containsExactly(50, 10, 255);
        assertThat(saved.getValue().getNotes()).isEqualTo(NOTES);
        assertThat(saved.getValue().getTempo()).isEqualTo(TEMPO);
    }

    @Test
    void mapTheModelReadsDifferentlyIsTriedOnce() {
        rates(0.98, 0.9);

        service.rateMissing();
        service.rateMissing();

        verify(modelClient, times(1)).noteAccuracies(any(), any(), any());
        verify(layoutRepository, never()).save(any());
    }

    @Test
    void mapIsTriedAgainWhenTheModelWentDown() {
        when(modelClient.noteAccuracies(any(), any(), any())).thenReturn(Optional.empty());
        when(modelClient.health()).thenReturn(Optional.of(new Health()), Optional.empty(),
                Optional.of(new Health()), Optional.empty());

        service.rateMissing();
        service.rateMissing();

        verify(modelClient, times(2)).noteAccuracies(any(), any(), any());
    }

    private void rates(Double... accuracies) {
        NoteAccuracies rated = new NoteAccuracies();
        rated.setNoteAccuracies(List.of(accuracies));
        when(modelClient.noteAccuracies(any(), any(), any())).thenReturn(Optional.of(rated));
    }
}
