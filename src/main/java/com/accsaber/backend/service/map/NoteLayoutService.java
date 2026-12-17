package com.accsaber.backend.service.map;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;

import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapNoteLayout;
import com.accsaber.backend.repository.map.MapNoteLayoutRepository;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.NoteLayouts;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.JacksonException;

@Slf4j
@Service
@RequiredArgsConstructor
public class NoteLayoutService {

    private final MapNoteLayoutRepository layoutRepository;
    private final MapZipCache zipCache;
    private final Set<UUID> unreadable = ConcurrentHashMap.newKeySet();

    public Optional<List<ChartNote>> find(UUID mapDifficultyId) {
        return layoutRepository.findById(mapDifficultyId).map(layout -> NoteLayouts.decode(layout.getNotes()));
    }

    public void buildMissing() {
        layoutRepository.findSomeWithoutLayout().stream()
                .filter(difficulty -> !unreadable.contains(difficulty.getId()))
                .forEach(this::build);
    }

    private void build(MapDifficulty difficulty) {
        Optional<byte[]> zip = zipCache.getWithoutStoring(difficulty.getMap().getSongHash());
        if (zip.isEmpty()) {
            return;
        }
        try {
            ChartReader.read(zip.get(), difficulty.getCharacteristic(), difficulty.getDifficulty().getDbValue())
                    .ifPresentOrElse(
                            notes -> layoutRepository.save(
                                    new MapNoteLayout(difficulty.getId(), NoteLayouts.encode(notes))),
                            () -> skip(difficulty, "its chart is not in the zip"));
        } catch (IOException | JacksonException e) {
            skip(difficulty, e.getMessage());
        }
    }

    private void skip(MapDifficulty difficulty, String reason) {
        unreadable.add(difficulty.getId());
        log.warn("Could not read the notes of difficulty {}: {}", difficulty.getId(), reason);
    }
}
