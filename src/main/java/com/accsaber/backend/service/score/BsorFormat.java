package com.accsaber.backend.service.score;

import com.accsaber.backend.service.score.PlayRecording.Cut;
import com.accsaber.backend.service.score.PlayRecording.NoteEvent;
import com.accsaber.backend.util.ChartNote;
import com.accsaber.backend.util.LittleEndianWriter;

final class BsorFormat {

    private static final int MAGIC = 0x442d3d69;
    private static final int VERSION = 1;
    private static final int INFO = 0;
    private static final int FRAMES = 1;
    private static final int NOTES = 2;
    private static final int WALLS = 3;
    private static final int HEIGHTS = 4;
    private static final int PAUSES = 5;

    private BsorFormat() {
    }

    static byte[] write(PlayRecording play) {
        LittleEndianWriter file = new LittleEndianWriter();
        file.putInt(MAGIC).putByte(VERSION);
        writeInfo(file, play);
        writeFrames(file, play.motion());
        file.putByte(NOTES).putAll(play.notes(), note -> putNote(file, note));
        file.putByte(WALLS).putAll(play.walls(), hit -> file.putInt(hit.wall().x() * 100 + hit.wall().y() * 10 + 1)
                .putFloats(hit.energy(), hit.time(), hit.time()));
        file.putByte(HEIGHTS).putAll(play.motion().heights(),
                height -> file.putFloats(height.height(), height.time()));
        file.putByte(PAUSES).putAll(play.pauses(),
                pause -> file.putLong(Math.round(pause.duration())).putFloats((float) pause.time()));
        return file.toByteArray();
    }

    private static void writeInfo(LittleEndianWriter file, PlayRecording play) {
        ReplayMotion motion = play.motion();
        file.putByte(INFO);
        putTexts(file, "AccSaber", "", String.valueOf(play.summary().endedAt().getEpochSecond()), play.playerId(),
                play.playerName(), "", "", "", "", play.map().getSongHash(), play.map().getSongName(),
                play.map().getMapAuthor(), play.difficulty().getDifficulty().getDbValue());
        file.putInt(play.score());
        putTexts(file, play.difficulty().getCharacteristic(), "", String.join(",", play.modifiers()));
        file.putFloats(motion.jumpDistance()).putFlag(motion.leftHanded())
                .putFloats(motion.playerHeight(0), 0, play.failTime(), 0);
    }

    private static void putTexts(LittleEndianWriter file, String... texts) {
        for (String text : texts) {
            file.putText(text);
        }
    }

    private static void writeFrames(LittleEndianWriter file, ReplayMotion motion) {
        float[] times = motion.times();
        file.putByte(FRAMES).putInt(times.length);
        for (int frame = 0; frame < times.length; frame++) {
            file.putFloats(times[frame]).putInt(motion.fps(frame)).putFloats(motion.poses(frame));
        }
    }

    private static void putNote(LittleEndianWriter file, NoteEvent event) {
        ChartNote note = event.note();
        file.putInt(note.x() * 1000 + note.y() * 100 + note.hand() * 10 + note.direction())
                .putFloats(event.time(), event.spawnTime()).putInt(event.kind() - 1);
        if (event.cut() != null) {
            putCut(file, event);
        }
    }

    private static void putCut(LittleEndianWriter file, NoteEvent event) {
        Cut cut = event.cut();
        file.putFlag(true).putFlag(event.isHit()).putFlag(true).putFlag(false)
                .putFloats(cut.speed()).putFloats(cut.saber().direction())
                .putInt(event.note().hand())
                .putFloats(cut.timing(), cut.angle())
                .putFloats(cut.saber().point()).putFloats(cut.saber().normal())
                .putFloats(cut.distance(), 0, cut.preRating(), cut.postRating());
    }
}
