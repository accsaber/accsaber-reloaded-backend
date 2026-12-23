package com.accsaber.backend.service.score;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.tukaani.xz.LZMA2Options;
import org.tukaani.xz.LZMAOutputStream;

import com.accsaber.backend.service.score.PlayRecording.Cut;
import com.accsaber.backend.service.score.PlayRecording.NoteEvent;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.LittleEndianWriter;

final class ScoreSaberFormat {

    private static final byte[] HEADER = "ScoreSaber Replay \uD83D\uDC4C\uD83E\uDD20\r\n".getBytes(StandardCharsets.UTF_8);
    private static final String VERSION = "2.0.0";
    private static final int SECTIONS = 9;
    private static final int EXTENSIONS_MAGIC = 0x31585353;
    private static final int EXTENSIONS_VERSION = 1;

    private ScoreSaberFormat() {
    }

    static byte[] write(PlayRecording play) {
        LittleEndianWriter file = new LittleEndianWriter();
        file.putBytes(new byte[SECTIONS * Integer.BYTES]);
        List<Runnable> sections = List.of(
                () -> writeInfo(file, play),
                () -> writeFrames(file, play.motion()),
                () -> file.putAll(play.motion().heights(),
                        height -> file.putFloats(height.height(), height.time())),
                () -> file.putAll(play.notes(), note -> putNote(file, note)),
                () -> file.putAll(play.steps(), step -> file.putInt(step.score()).putFloats(step.time())),
                () -> file.putAll(play.steps(), step -> file.putInt(step.combo()).putFloats(step.time())),
                () -> file.putAll(play.steps(),
                        step -> file.putInt(step.multiplier()).putFloats(step.multiplierProgress(), step.time())),
                () -> file.putAll(play.steps(), step -> file.putFloats(step.energy(), step.time())),
                () -> writeExtensions(file, play));
        for (int i = 0; i < SECTIONS; i++) {
            file.setInt(i * Integer.BYTES, file.size());
            sections.get(i).run();
        }
        return compress(file.toByteArray());
    }

    private static byte[] compress(byte[] replay) {
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.writeBytes(HEADER);
        try (LZMAOutputStream lzma = new LZMAOutputStream(file, new LZMA2Options(LZMA2Options.PRESET_MIN),
                replay.length)) {
            lzma.write(replay);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return file.toByteArray();
    }

    private static void writeInfo(LittleEndianWriter file, PlayRecording play) {
        ReplayMotion motion = play.motion();
        file.putText(VERSION).putText("custom_level_" + play.map().getSongHash())
                .putInt(play.difficulty().getDifficulty().getNumericValue())
                .putText(play.difficulty().getCharacteristic()).putText("")
                .putAll(play.modifiers(), file::putText)
                .putFloats(0).putFlag(motion.leftHanded())
                .putFloats(motion.playerHeight(0), 0, 0, 0, 0, play.failTime());
    }

    private static void writeFrames(LittleEndianWriter file, ReplayMotion motion) {
        float[] times = motion.times();
        file.putInt(times.length);
        for (int frame = 0; frame < times.length; frame++) {
            file.putFloats(motion.poses(frame)).putInt(motion.fps(frame)).putFloats(times[frame]);
        }
    }

    private static void putNote(LittleEndianWriter file, NoteEvent event) {
        ChartNote note = event.note();
        file.putFloats(event.spawnTime())
                .putInt(note.y()).putInt(note.x()).putInt(note.hand()).putInt(note.direction()).putInt(event.kind());
        putCut(file, event);
        file.putFloats(event.time(), 1, 1);
    }

    private static void putCut(LittleEndianWriter file, NoteEvent event) {
        Cut cut = event.cut();
        if (cut == null) {
            file.putFloats(new float[9]).putInt(event.note().hand()).putFlag(false).putFloats(new float[6]);
            return;
        }
        file.putFloats(cut.saber().point()).putFloats(cut.saber().normal()).putFloats(cut.saber().direction())
                .putInt(event.note().hand()).putFlag(event.isHit())
                .putFloats(cut.speed(), 0, cut.distance(), cut.angle(), cut.preRating(), cut.postRating());
    }

    private static void writeExtensions(LittleEndianWriter file, PlayRecording play) {
        Map<String, byte[]> extensions = new LinkedHashMap<>();
        extensions.put("scoresaber.play-settings", settings(play.motion()));
        extensions.put("scoresaber.pause-events", pauses(play));
        extensions.put("scoresaber.wall-events", walls(play));
        if (play.motion().hsv() != null) {
            ScoreSaberHsv.pack(play.motion().hsv())
                    .ifPresent(config -> extensions.put("scoresaber.hsv-config", config));
        }
        file.putInt(EXTENSIONS_MAGIC).putInt(EXTENSIONS_VERSION).putInt(extensions.size());
        extensions.forEach((id, payload) -> file.putText(id).putInt(1).putInt(payload.length).putBytes(payload));
    }

    private static byte[] settings(ReplayMotion motion) {
        LittleEndianWriter settings = new LittleEndianWriter().putFloats(1, motion.jumpDistance());
        for (float[] color : motion.colors()) {
            settings.putFlag(true).putFloats(color);
        }
        return settings.putFlag(motion.boostColors()).putText("")
                .putInt(0).putInt(0).putInt(0)
                .putFlag(false).putFloats(1).putFlag(false).putFlag(false).putInt(0)
                .toByteArray();
    }

    private static byte[] pauses(PlayRecording play) {
        LittleEndianWriter pauses = new LittleEndianWriter();
        return pauses.putAll(play.pauses(), pause -> pauses.putFloats((float) pause.time())
                .putLong(Math.round(pause.duration() * 1000)).putLong(0).putLong(0)).toByteArray();
    }

    private static byte[] walls(PlayRecording play) {
        LittleEndianWriter walls = new LittleEndianWriter();
        return walls.putAll(play.walls(), hit -> walls.putFloats(hit.time(), hit.time(), hit.energy(), hit.time(), 0)
                .putInt(hit.wall().x()).putInt(hit.wall().y()).putInt(1).putInt(0)).toByteArray();
    }
}
