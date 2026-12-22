package com.accsaber.backend.service.map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.model.entity.map.Difficulty;
import com.accsaber.backend.model.entity.map.Map;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.repository.map.MapNoteLayoutRepository;

class NoteLayoutServiceTest {

    private final MapNoteLayoutRepository layoutRepository = mock(MapNoteLayoutRepository.class);
    private final MapZipCache zipCache = mock(MapZipCache.class);
    private final NoteLayoutService service = new NoteLayoutService(layoutRepository, zipCache);

    @Test
    void unreadableZipIsTriedOnceAndAMissingOneAgain() {
        MapDifficulty unreadable = difficulty("unreadable");
        MapDifficulty missing = difficulty("missing");
        when(layoutRepository.findSomeWithIncompleteLayout()).thenReturn(List.of(unreadable, missing));
        when(zipCache.getWithoutStoring("unreadable")).thenReturn(Optional.of(new byte[] { 1 }));
        when(zipCache.getWithoutStoring("missing")).thenReturn(Optional.empty());

        service.buildMissing();
        service.buildMissing();

        verify(zipCache, times(1)).getWithoutStoring("unreadable");
        verify(zipCache, times(2)).getWithoutStoring("missing");
        verify(layoutRepository, never()).save(any());
    }

    private static MapDifficulty difficulty(String hash) {
        return MapDifficulty.builder().id(UUID.randomUUID()).map(Map.builder().songHash(hash).build())
                .difficulty(Difficulty.HARD).characteristic("Standard").build();
    }
}
