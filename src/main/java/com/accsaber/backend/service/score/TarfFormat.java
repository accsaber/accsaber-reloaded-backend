package com.accsaber.backend.service.score;

import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.zip.CRC32;

import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Pause;
import com.accsaber.backend.service.score.PlayRecording.Cut;
import com.accsaber.backend.service.score.PlayRecording.NoteEvent;
import com.accsaber.backend.service.score.PlayRecording.Step;
import com.accsaber.backend.service.score.ReplayMotion.Height;
import com.accsaber.backend.util.Deflate;
import com.accsaber.backend.util.LittleEndianWriter;
import com.accsaber.backend.util.ProtoWriter;

final class TarfFormat {

    private static final int MAGIC = 0x46524154;
    private static final int HEADER = 1;
    private static final int MOTION = 2;
    private static final int EVENTS = 3;
    private static final int FOOTER = 4;
    private static final int DEFLATED = 1;
    private static final int FRAMES_PER_BLOCK = 240;
    private static final int EVENTS_PER_BATCH = 1000;
    private static final int STEPS_PER_UNIT = 10_000;
    private static final int STEP_BILLIONTHS = 100_000;
    private static final int MICROS_PER_STEP = 100;
    private static final int FRAME_VALUES = 2 + ReplayMotion.POSE_VALUES;

    private record Event(long micros, int field, ProtoWriter payload) {
    }

    private TarfFormat() {
    }

    static byte[] write(PlayRecording play) {
        int frames = play.motion().times().length;
        LittleEndianWriter file = new LittleEndianWriter().putInt(MAGIC).putShort(1).putShort(0);
        writeRecord(file, HEADER, header(play));
        for (int first = 0; first < frames; first += FRAMES_PER_BLOCK) {
            writeRecord(file, MOTION, block(play.motion(), first, Math.min(FRAMES_PER_BLOCK, frames - first)));
        }
        List<Event> events = events(play);
        for (int first = 0; first < events.size(); first += EVENTS_PER_BATCH) {
            writeRecord(file, EVENTS, batch(events.subList(first, Math.min(events.size(), first + EVENTS_PER_BATCH))));
        }
        writeRecord(file, FOOTER, footer(play, frames, events.size()));
        return file.toByteArray();
    }

    private static void writeRecord(LittleEndianWriter file, int type, ProtoWriter message) {
        byte[] payload = message.toByteArray();
        byte[] stored = Deflate.compress(payload);
        CRC32 checksum = new CRC32();
        checksum.update(payload);
        file.putByte(type).putByte(DEFLATED).putShort(0).putInt(stored.length).putInt(payload.length)
                .putInt((int) checksum.getValue()).putBytes(stored);
    }

    private static ProtoWriter header(PlayRecording play) {
        ReplayMotion motion = play.motion();
        ProtoWriter header = new ProtoWriter()
                .putMessage(1, new ProtoWriter().putText(2, "AccSaber").putText(3, "AccSaber"))
                .putInt(2, play.summary().endedAt().toEpochMilli())
                .putMessage(3, new ProtoWriter().putText(1, play.playerId()).putText(2, play.playerName()))
                .putMessage(4, map(play))
                .putMessage(5, settings(play))
                .putMessage(6, colors(motion));
        if (motion.hsv() != null) {
            header.putMessage(7, new ProtoWriter().putText(1, motion.hsv().json())
                    .putInt(2, motion.hsv().quest() ? 2 : 1));
        }
        return header.putMessage(10, new ProtoWriter().putInt(1, STEP_BILLIONTHS).putInt(2, STEP_BILLIONTHS)
                .putInt(3, FRAMES_PER_BLOCK));
    }

    private static ProtoWriter map(PlayRecording play) {
        return new ProtoWriter()
                .putText(1, play.map().getSongHash())
                .putText(3, play.difficulty().getCharacteristic())
                .putInt(4, play.difficulty().getDifficulty().ordinal() + 1)
                .putText(5, play.map().getSongName())
                .putText(8, play.map().getMapAuthor());
    }

    private static ProtoWriter settings(PlayRecording play) {
        ProtoWriter settings = new ProtoWriter();
        play.modifiers().forEach(modifier -> settings.putText(1, modifier));
        return settings.putFlag(2, play.motion().leftHanded())
                .putFloat(3, play.motion().playerHeight(0))
                .putFloat(4, play.motion().jumpDistance());
    }

    private static ProtoWriter colors(ReplayMotion motion) {
        ProtoWriter colors = new ProtoWriter();
        for (int i = 0; i < motion.colors().length; i++) {
            colors.putFloats(i + 1, motion.colors()[i]);
        }
        return colors.putFlag(10, motion.boostColors());
    }

    private static ProtoWriter block(ReplayMotion motion, int first, int count) {
        ProtoWriter frames = new ProtoWriter();
        long[] previous = new long[FRAME_VALUES];
        long[] beforePrevious = previous;
        for (int i = 0; i < count; i++) {
            long[] values = frameValues(motion, first + i);
            for (int k = 0; k < FRAME_VALUES; k++) {
                frames.putZigzag(values[k] - (i < 2 ? previous[k] : 2 * previous[k] - beforePrevious[k]));
            }
            beforePrevious = previous;
            previous = values;
        }
        return new ProtoWriter().putInt(1, first).putInt(2, count).putBytes(3, frames.toByteArray());
    }

    private static long[] frameValues(ReplayMotion motion, int frame) {
        long[] values = new long[FRAME_VALUES];
        values[0] = steps(motion.times()[frame]) * MICROS_PER_STEP;
        values[1] = motion.fps(frame);
        float[] poses = motion.poses(frame);
        for (int i = 0; i < poses.length; i++) {
            values[2 + i] = steps(poses[i]);
        }
        return values;
    }

    private static long steps(float value) {
        return Math.round((double) value * STEPS_PER_UNIT);
    }

    private static List<Event> events(PlayRecording play) {
        return Stream.of(
                play.motion().heights().stream().map(TarfFormat::height),
                play.notes().stream().map(TarfFormat::note),
                play.walls().stream().map(TarfFormat::wall),
                play.pauses().stream().map(TarfFormat::pause))
                .flatMap(Function.identity())
                .sorted(Comparator.comparingLong(Event::micros))
                .toList();
    }

    private static long micros(double seconds) {
        return Math.round(seconds * 1_000_000);
    }

    private static ProtoWriter batch(List<Event> events) {
        ProtoWriter batch = new ProtoWriter();
        for (Event event : events) {
            batch.putMessage(1, new ProtoWriter().putSigned(1, event.micros())
                    .putMessage(event.field(), event.payload()));
        }
        return batch;
    }

    private static Event height(Height height) {
        return new Event(micros(height.time()), 4, new ProtoWriter().putFloat(1, height.height()));
    }

    private static Event note(NoteEvent event) {
        ProtoWriter note = new ProtoWriter()
                .putMessage(1, new ProtoWriter().putFloat(1, event.spawnTime()).putInt(2, event.note().x())
                        .putInt(3, event.note().y()).putInt(4, event.note().hand()).putInt(5, event.note().direction()))
                .putInt(2, event.kind());
        if (event.cut() != null) {
            note.putMessage(3, cut(event));
        }
        return new Event(micros(event.time()), 2, note);
    }

    private static ProtoWriter cut(NoteEvent event) {
        Cut cut = event.cut();
        return new ProtoWriter().putFlag(1, true).putFlag(2, event.isHit()).putFlag(3, true).putFlag(4, false)
                .putFloat(5, cut.speed()).putFloats(6, cut.saber().direction())
                .putInt(7, event.note().hand())
                .putFloat(8, cut.timing()).putFloat(9, cut.angle())
                .putFloats(10, cut.saber().point()).putFloats(11, cut.saber().normal())
                .putFloat(12, cut.distance()).putFloat(14, cut.preRating()).putFloat(15, cut.postRating());
    }

    private static Event wall(Step hit) {
        return new Event(micros(hit.time()), 3, new ProtoWriter()
                .putMessage(1, new ProtoWriter().putFloat(1, hit.time()).putInt(3, hit.wall().x())
                        .putInt(4, hit.wall().y()).putInt(5, 1))
                .putFloat(2, hit.energy()));
    }

    private static Event pause(Pause pause) {
        return new Event(micros(pause.time()), 5,
                new ProtoWriter().putInt(1, Math.round(pause.duration() * 1000)));
    }

    private static ProtoWriter footer(PlayRecording play, int frames, int events) {
        ProtoWriter footer = new ProtoWriter().putInt(1, switch (play.summary().endType()) {
            case completed -> 1;
            case failed -> 2;
            case quit, restarted -> 3;
        });
        if (play.summary().finishedTime() != null) {
            footer.putSigned(2, micros(play.summary().finishedTime()));
        }
        return footer.putInt(3, play.score()).putInt(4, frames).putInt(5, events);
    }
}
