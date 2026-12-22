package com.accsaber.backend.service.map;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.Tempo;

class ChartReaderTest {

    private static final String OLD_INFO = """
            {"_difficultyBeatmapSets": [
              {"_beatmapCharacteristicName": "OneSaber", "_difficultyBeatmaps": [
                {"_difficulty": "Hard", "_beatmapFilename": "other.dat"}]},
              {"_beatmapCharacteristicName": "Standard", "_difficultyBeatmaps": [
                {"_difficulty": "Expert", "_beatmapFilename": "other.dat"},
                {"_difficulty": "Hard", "_beatmapFilename": "Chart.dat"}]}]}
            """;

    private static final ChartNote[] NOTES = {
            new ChartNote(1.5f, 1, 0, 0, 1), new ChartNote(1.5f, 2, 0, 1, 1), new ChartNote(4, 0, 2, 0, 8) };

    @Test
    void readsVersion2AndLeavesBombsOut() throws IOException {
        assertThat(ChartReader.read(zip(Map.of("info.dat", OLD_INFO, "Chart.dat", """
                {"_version": "2.6.0", "_notes": [
                  {"_time": 4, "_lineIndex": 0, "_lineLayer": 2, "_type": 0, "_cutDirection": 8},
                  {"_time": 3, "_lineIndex": 0, "_lineLayer": 0, "_type": 3, "_cutDirection": 0},
                  {"_time": 1.5, "_lineIndex": 2, "_lineLayer": 0, "_type": 1, "_cutDirection": 1},
                  {"_time": 1.5, "_lineIndex": 1, "_lineLayer": 0, "_type": 0, "_cutDirection": 1}]}
                """)), "Standard", "Hard").orElseThrow().notes()).containsExactly(NOTES);
    }

    @Test
    void readsVersion3WithZerosLeftOut() throws IOException {
        assertThat(ChartReader.read(zip(Map.of("Info.dat", OLD_INFO, "Chart.dat", """
                {"version": "3.3.0", "bombNotes": [{"b": 3}], "colorNotes": [
                  {"b": 1.5, "x": 1, "d": 1}, {"b": 1.5, "x": 2, "c": 1, "d": 1}, {"b": 4, "y": 2, "d": 8}]}
                """)), "Standard", "Hard").orElseThrow().notes()).containsExactly(NOTES);
    }

    @Test
    void readsVersion4ThroughItsSharedNoteShapes() throws IOException {
        assertThat(ChartReader.read(zip(Map.of("Info.dat", """
                {"version": "4.0.0", "difficultyBeatmaps": [
                  {"characteristic": "Standard", "difficulty": "Hard", "beatmapDataFilename": "Chart.dat"}]}
                """, "Chart.dat", """
                {"version": "4.0.0", "colorNotes": [{"b": 1.5, "i": 1}, {"b": 1.5}, {"b": 4, "i": 2}],
                 "colorNotesData": [{"x": 2, "c": 1, "d": 1}, {"x": 1, "d": 1}, {"y": 2, "d": 8}]}
                """)), "Standard", "Hard").orElseThrow().notes()).containsExactly(NOTES);
    }

    @Test
    void difficultyThatIsNotInTheZipIsEmpty() throws IOException {
        assertThat(ChartReader.read(zip(Map.of("Info.dat", OLD_INFO)), "Standard", "Easy")).isEmpty();
    }

    @Test
    void fileNameThatIsNotUtf8DoesNotHideTheChart() throws IOException {
        assertThat(ChartReader.read(zip(Map.of("é.ogg", "", "Info.dat", OLD_INFO, "Chart.dat", """
                {"version": "3.3.0", "colorNotes": [{"b": 4, "y": 2, "d": 8}]}
                """)), "Standard", "Hard").orElseThrow().notes()).containsExactly(NOTES[2]);
    }

    @Test
    void everyVersionGivesItsBpmChanges() throws IOException {
        String oldInfo = OLD_INFO.replaceFirst("\\{", "{\"_beatsPerMinute\": 120,");

        assertThat(tempo(Map.of("Info.dat", oldInfo, "Chart.dat", """
                {"_notes": [{"_time": 1}], "_events": [
                  {"_type": 1, "_time": 2, "_floatValue": 1}, {"_type": 100, "_time": 4, "_floatValue": 60}]}
                """))).containsExactly(new Tempo.Change(0, 120), new Tempo.Change(4, 60));
        assertThat(tempo(Map.of("Info.dat", oldInfo, "Chart.dat", """
                {"version": "3.3.0", "colorNotes": [{"b": 1}], "bpmEvents": [{"m": 120}, {"b": 4, "m": 60}]}
                """))).containsExactly(new Tempo.Change(0, 120), new Tempo.Change(4, 60));
        assertThat(tempo(Map.of("Info.dat", """
                {"version": "4.0.0", "audio": {"bpm": 120, "audioDataFilename": "AudioData.dat"},
                 "difficultyBeatmaps": [
                  {"characteristic": "Standard", "difficulty": "Hard", "beatmapDataFilename": "Chart.dat"}]}
                """, "AudioData.dat", """
                {"songFrequency": 100, "bpmData": [
                  {"si": 0, "ei": 200, "sb": 0, "eb": 4}, {"si": 200, "ei": 500, "sb": 4, "eb": 7}]}
                """, "Chart.dat", """
                {"version": "4.0.0", "colorNotes": [{"b": 1}], "colorNotesData": [{}]}
                """))).containsExactly(new Tempo.Change(0, 120), new Tempo.Change(4, 60));
    }

    private static List<Tempo.Change> tempo(Map<String, String> files) throws IOException {
        return ChartReader.read(zip(files), "Standard", "Hard").orElseThrow().tempo().changes();
    }

    private static byte[] zip(Map<String, String> files) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.ISO_8859_1)) {
            for (Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
            }
        }
        return bytes.toByteArray();
    }
}
