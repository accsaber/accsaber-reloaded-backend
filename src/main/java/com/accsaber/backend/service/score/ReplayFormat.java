package com.accsaber.backend.service.score;

import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import com.accsaber.backend.util.Deflate;

final class ReplayFormat {

    private static final byte[] HEADER = { 'A', 'C', 'R', 1 };
    private static final int MAX_UNPACKED_BYTES = 4 * 1024 * 1024;
    private static final int CHANNELS_START = 9;
    private static final int CHANNELS = 17;
    private static final byte OVERFLOWED = (byte) 255;
    private static final int OVERFLOW_BYTES = 3;

    private ReplayFormat() {
    }

    static boolean isValid(byte[] replay) {
        if (replay.length <= HEADER.length || !Arrays.equals(replay, 0, HEADER.length, HEADER, 0, HEADER.length)) {
            return false;
        }
        try {
            return isMotion(Deflate.decompress(Arrays.copyOfRange(replay, HEADER.length, replay.length),
                    MAX_UNPACKED_BYTES));
        } catch (UncheckedIOException e) {
            return false;
        }
    }

    private static boolean isMotion(byte[] unpacked) {
        if (unpacked.length < CHANNELS_START + CHANNELS) {
            return false;
        }
        ByteBuffer start = ByteBuffer.wrap(unpacked).order(ByteOrder.LITTLE_ENDIAN);
        int frames = start.getInt();
        float startTime = start.getFloat();
        byte leftHanded = start.get();
        if (frames < 1 || frames > (unpacked.length - CHANNELS_START) / CHANNELS || !Float.isFinite(startTime)
                || leftHanded != 0 && leftHanded != 1) {
            return false;
        }
        int channelsEnd = CHANNELS_START + CHANNELS * frames;
        int overflowed = 0;
        for (int i = CHANNELS_START; i < channelsEnd; i++) {
            overflowed += unpacked[i] == OVERFLOWED ? 1 : 0;
        }
        return unpacked.length == channelsEnd + OVERFLOW_BYTES * overflowed;
    }
}
