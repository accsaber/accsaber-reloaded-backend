package com.accsaber.backend.service.score;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;

public record NoteMotion(double[] reach, double[] lean, double[] width, double[] roll, boolean leftHanded) {

    private static final int NO_CUT = -1;
    private static final double TIMING_ROUNDING = 0.002;
    private static final double NOTE_AHEAD_OF_HEAD = 0.9;
    private static final double MAX_SWING_SECONDS = 1.2;
    private static final double CENTIMETRES = 100;
    private static final int MIDDLE = 2;

    static NoteMotion of(List<PlayNoteResponse> played, ReplayMotion motion, Double noteSpeed) {
        List<PlayNoteResponse> notes = motion.leftHanded() ? PlayMapper.mirrored(played) : played;
        int[] frames = notes.stream().mapToInt(note -> cutFrame(note, motion)).toArray();
        double home = usualPlace(motion, frames);
        NoteMotion measured = new NoteMotion(unknown(notes), unknown(notes), unknown(notes), unknown(notes),
                motion.leftHanded());
        int[] previous = { NO_CUT, NO_CUT };
        for (int i = 0; i < frames.length; i++) {
            PlayNoteResponse note = notes.get(i);
            if (frames[i] != NO_CUT) {
                measured.reach[i] = noteSpeed == null ? Double.NaN : reach(note, motion, frames[i], noteSpeed);
                measured.lean[i] = CENTIMETRES * (note.x() < MIDDLE ? -1 : 1) * (motion.head(frames[i])[0] - home);
                measured.width[i] = width(motion, note.hand(), previous[note.hand()], frames[i]);
                measured.roll[i] = (note.hand() == 0 ? 1 : -1) * motion.roll(note.hand(), frames[i]);
            }
            previous[note.hand()] = frames[i];
        }
        return measured;
    }

    private static int cutFrame(PlayNoteResponse note, ReplayMotion motion) {
        return note.swing() == null ? NO_CUT
                : motion.frameAt(note.time() - note.swing().timing() / 1000.0 + TIMING_ROUNDING);
    }

    private static double usualPlace(ReplayMotion motion, int[] frames) {
        double[] heads = IntStream.of(frames).filter(frame -> frame != NO_CUT)
                .mapToDouble(frame -> motion.head(frame)[0]).sorted().toArray();
        return heads.length == 0 ? 0 : heads[heads.length / 2];
    }

    private static double[] unknown(List<PlayNoteResponse> notes) {
        double[] values = new double[notes.size()];
        Arrays.fill(values, Double.NaN);
        return values;
    }

    private static double reach(PlayNoteResponse note, ReplayMotion motion, int frame, double noteSpeed) {
        float[] hilt = motion.hand(note.hand(), frame);
        float[] blade = motion.blade(note.hand(), frame);
        double ahead = motion.head(frame)[2] + NOTE_AHEAD_OF_HEAD + note.swing().timing() / 1000.0 * noteSpeed;
        return CENTIMETRES * ((SaberCut.across(note.x()) - hilt[0]) * blade[0]
                + (SaberCut.height(note.y(), motion.playerHeight(frame)) - hilt[1]) * blade[1]
                + (ahead - hilt[2]) * blade[2]);
    }

    private static double width(ReplayMotion motion, int hand, int from, int to) {
        if (from == NO_CUT || to <= from || motion.times()[to] - motion.times()[from] > MAX_SWING_SECONDS) {
            return Double.NaN;
        }
        double widest = IntStream.rangeClosed(from, to).mapToDouble(frame -> outward(motion, hand, frame)).max()
                .orElseThrow();
        return CENTIMETRES * (widest - Math.max(outward(motion, hand, from), outward(motion, hand, to)));
    }

    private static double outward(ReplayMotion motion, int hand, int frame) {
        return (hand == 0 ? -1 : 1) * (motion.hand(hand, frame)[0] - motion.head(frame)[0]);
    }
}
