package com.accsaber.backend.service.map;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.accsaber.backend.util.ChartNote;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

final class ChartReader {

    private static final ObjectMapper JSON = new ObjectMapper();

    private ChartReader() {
    }

    static Optional<List<ChartNote>> read(byte[] zip, String characteristic, String difficulty) throws IOException {
        Map<String, byte[]> files = dataFiles(zip);
        return Optional.ofNullable(files.get("info.dat"))
                .flatMap(info -> chartFile(JSON.readTree(info), characteristic, difficulty))
                .map(name -> files.get(name.toLowerCase(Locale.ROOT)))
                .map(chart -> notes(JSON.readTree(chart)).sorted(ChartNote.ORDER).toList())
                .filter(notes -> !notes.isEmpty());
    }

    private static Map<String, byte[]> dataFiles(byte[] bytes) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes),
                StandardCharsets.ISO_8859_1)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String name = entry.getName().toLowerCase(Locale.ROOT);
                if (name.endsWith(".dat") || name.endsWith(".json")) {
                    files.put(name, zip.readAllBytes());
                }
            }
        }
        return files;
    }

    private static Optional<String> chartFile(JsonNode info, String characteristic, String difficulty) {
        if (info.has("difficultyBeatmaps")) {
            return elements(info.path("difficultyBeatmaps"))
                    .filter(chart -> characteristic.equals(chart.path("characteristic").asString(""))
                            && difficulty.equals(chart.path("difficulty").asString("")))
                    .map(chart -> chart.path("beatmapDataFilename").asString(""))
                    .findFirst();
        }
        return elements(info.path("_difficultyBeatmapSets"))
                .filter(set -> characteristic.equals(set.path("_beatmapCharacteristicName").asString("")))
                .flatMap(set -> elements(set.path("_difficultyBeatmaps")))
                .filter(chart -> difficulty.equals(chart.path("_difficulty").asString("")))
                .map(chart -> chart.path("_beatmapFilename").asString(""))
                .findFirst();
    }

    private static Stream<ChartNote> notes(JsonNode chart) {
        if (chart.has("colorNotesData")) {
            JsonNode shapes = chart.path("colorNotesData");
            return elements(chart.path("colorNotes"))
                    .map(note -> colorNote(note, shapes.path(note.path("i").asInt(0))));
        }
        if (chart.has("colorNotes")) {
            return elements(chart.path("colorNotes")).map(note -> colorNote(note, note));
        }
        return elements(chart.path("_notes"))
                .filter(note -> note.path("_type").asInt(0) <= 1)
                .map(note -> new ChartNote((float) note.path("_time").asDouble(0), note.path("_lineIndex").asInt(0),
                        note.path("_lineLayer").asInt(0), note.path("_type").asInt(0),
                        note.path("_cutDirection").asInt(0)));
    }

    private static ChartNote colorNote(JsonNode note, JsonNode shape) {
        return new ChartNote((float) note.path("b").asDouble(0), shape.path("x").asInt(0), shape.path("y").asInt(0),
                shape.path("c").asInt(0), shape.path("d").asInt(0));
    }

    private static Stream<JsonNode> elements(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false);
    }
}
