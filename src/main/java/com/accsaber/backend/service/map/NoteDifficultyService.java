package com.accsaber.backend.service.map;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;

import org.springframework.stereotype.Service;

import com.accsaber.backend.client.ComplexityModelClient;
import com.accsaber.backend.client.ComplexityModelClient.NoteAccuracies;
import com.accsaber.backend.model.entity.map.MapDifficulty;
import com.accsaber.backend.model.entity.map.MapNoteLayout;
import com.accsaber.backend.repository.map.MapNoteLayoutRepository;
import com.accsaber.backend.repository.map.MapNoteLayoutRepository.UnratedLayout;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.NoteLayouts;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class NoteDifficultyService {

    private static final double STEPS = 500;
    private static final int MAX_STEP = 255;
    private static final Comparator<ChartNote> MODEL_ORDER = Comparator.comparingDouble(ChartNote::beat)
            .thenComparingInt(ChartNote::x)
            .thenComparingInt(ChartNote::y)
            .thenComparingInt(ChartNote::direction)
            .thenComparingInt(ChartNote::hand);

    private final MapNoteLayoutRepository layoutRepository;
    private final MapZipCache zipCache;
    private final ComplexityModelClient modelClient;
    private final Set<UUID> unrateable = ConcurrentHashMap.newKeySet();

    public Optional<byte[]> find(UUID mapDifficultyId) {
        return layoutRepository.findById(mapDifficultyId).map(MapNoteLayout::getDifficulties);
    }

    public void rateMissing() {
        if (modelClient.health().isEmpty()) {
            return;
        }
        layoutRepository.findSomeWithoutDifficulties().stream()
                .filter(unrated -> !unrateable.contains(unrated.getLayout().getMapDifficultyId()))
                .forEach(this::rate);
    }

    private void rate(UnratedLayout unrated) {
        MapDifficulty difficulty = unrated.getMapDifficulty();
        Optional<byte[]> zip = zipCache.getWithoutStoring(difficulty.getMap().getSongHash());
        if (zip.isEmpty()) {
            return;
        }
        MapNoteLayout layout = unrated.getLayout();
        List<ChartNote> notes = NoteLayouts.decode(layout.getNotes());
        Optional<List<Double>> accuracies = modelClient.noteAccuracies(zip.get(),
                difficulty.getDifficulty().getDbValue(), difficulty.getCharacteristic())
                .map(NoteAccuracies::getNoteAccuracies);
        if (accuracies.isPresent() && accuracies.get().size() == notes.size()) {
            layoutRepository.save(new MapNoteLayout(layout.getMapDifficultyId(), layout.getNotes(),
                    layout.getTempo(), inLayoutOrder(notes, accuracies.get())));
        } else if (modelClient.health().isPresent()) {
            unrateable.add(layout.getMapDifficultyId());
            log.warn("The model could not rate the {} notes of difficulty {}", notes.size(), difficulty.getId());
        }
    }

    private static byte[] inLayoutOrder(List<ChartNote> notes, List<Double> accuracies) {
        List<Integer> order = IntStream.range(0, notes.size()).boxed()
                .sorted(Comparator.comparing(notes::get, MODEL_ORDER))
                .toList();
        byte[] difficulties = new byte[notes.size()];
        for (int i = 0; i < difficulties.length; i++) {
            difficulties[order.get(i)] = (byte) Math.clamp(Math.round((1 - accuracies.get(i)) * STEPS), 0, MAX_STEP);
        }
        return difficulties;
    }
}
