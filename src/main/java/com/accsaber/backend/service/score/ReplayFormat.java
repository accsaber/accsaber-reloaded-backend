package com.accsaber.backend.service.score;

import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import com.accsaber.backend.util.Deflate;

final class ReplayFormat {

    private static final byte[] HEADER = { 'R', 'A', 'C', 'C', 1 };
    private static final int MAX_UNPACKED_BYTES = 8 * 1024 * 1024;
    private static final int CHANNELS_START = 150;
    private static final int CHANNELS = 24;
    private static final byte OVERFLOWED = (byte) 255;
    private static final int OVERFLOW_BYTES = 3;
    private static final byte NO_HSV_CONFIG = 0;
    private static final byte PC_HSV_CONFIG = 1;
    private static final byte QUEST_HSV_CONFIG = 2;
    private static final int MAX_HSV_CONFIG_BYTES = 256 * 1024;

    private ReplayFormat() {
    }

    static boolean isValid(byte[] replay) {
        if (replay.length <= HEADER.length || !Arrays.equals(replay, 0, HEADER.length, HEADER, 0, HEADER.length)) {
            return false;
        }
        try {
            return isComplete(Deflate.decompress(Arrays.copyOfRange(replay, HEADER.length, replay.length),
                    MAX_UNPACKED_BYTES));
        } catch (UncheckedIOException e) {
            return false;
        }
    }

    private static boolean isComplete(byte[] unpacked) {
        if (unpacked.length < CHANNELS_START + CHANNELS) {
            return false;
        }
        ByteBuffer start = ByteBuffer.wrap(unpacked).order(ByteOrder.LITTLE_ENDIAN);
        int frames = start.getInt();
        byte leftHanded = start.get();
        byte hasBoostColors = start.get();
        if (frames < 1 || frames > (unpacked.length - CHANNELS_START) / CHANNELS || !isFlag(leftHanded)
                || !isFlag(hasBoostColors)) {
            return false;
        }
        int channelsEnd = CHANNELS_START + CHANNELS * frames;
        int overflowed = 0;
        for (int i = CHANNELS_START; i < channelsEnd; i++) {
            overflowed += unpacked[i] == OVERFLOWED ? 1 : 0;
        }
        int motionEnd = channelsEnd + OVERFLOW_BYTES * overflowed;
        return unpacked.length > motionEnd && isHsvConfig(unpacked[motionEnd], unpacked.length - motionEnd - 1);
    }

    private static boolean isFlag(byte value) {
        return value == 0 || value == 1;
    }

    private static boolean isHsvConfig(byte platform, int bytes) {
        return switch (platform) {
            case NO_HSV_CONFIG -> bytes == 0;
            case PC_HSV_CONFIG, QUEST_HSV_CONFIG -> bytes > 0 && bytes <= MAX_HSV_CONFIG_BYTES;
            default -> false;
        };
    }
}
