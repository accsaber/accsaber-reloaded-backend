package com.accsaber.backend.service.score;

import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;

import com.accsaber.backend.service.score.ReplayMotion.HsvConfig;
import com.accsaber.backend.util.Deflate;

final class ReplayFormat {

    private static final byte[] HEADER = { 'R', 'A', 'C', 'C', 1 };
    private static final int MAX_UNPACKED_BYTES = 8 * 1024 * 1024;
    private static final int COLORS = 9;
    private static final int CHANNELS_START = 150;
    private static final int CHANNELS = 24;
    private static final double STEPS_PER_UNIT = 10_000;
    private static final byte OVERFLOWED = (byte) 255;
    private static final int OVERFLOW_BYTES = 3;
    private static final byte NO_HSV_CONFIG = 0;
    private static final byte PC_HSV_CONFIG = 1;
    private static final byte QUEST_HSV_CONFIG = 2;
    private static final int MAX_HSV_CONFIG_BYTES = 256 * 1024;

    private ReplayFormat() {
    }

    static boolean isValid(byte[] replay) {
        return unpack(replay).isPresent();
    }

    static Optional<ReplayMotion> read(byte[] replay) {
        return unpack(replay).map(ReplayFormat::readMotion);
    }

    private static ReplayMotion readMotion(byte[] unpacked) {
        ByteBuffer motion = ByteBuffer.wrap(unpacked).order(ByteOrder.LITTLE_ENDIAN);
        int frames = motion.getInt();
        boolean leftHanded = motion.get() == 1;
        boolean boostColors = motion.get() == 1;
        float[][] colors = new float[COLORS][4];
        for (float[] color : colors) {
            for (int i = 0; i < color.length; i++) {
                color[i] = motion.getFloat();
            }
        }
        ByteBuffer overflow = motion.duplicate().position(CHANNELS_START + CHANNELS * frames);
        float[][] channels = new float[CHANNELS][frames];
        for (float[] channel : channels) {
            readChannel(channel, motion, overflow);
        }
        return new ReplayMotion(leftHanded, colors, boostColors, channels, readHsvConfig(overflow));
    }

    private static HsvConfig readHsvConfig(ByteBuffer end) {
        byte platform = end.get();
        return platform == NO_HSV_CONFIG ? null
                : new HsvConfig(platform == QUEST_HSV_CONFIG, StandardCharsets.UTF_8.decode(end).toString());
    }

    private static void readChannel(float[] channel, ByteBuffer motion, ByteBuffer overflow) {
        int previous = 0;
        int beforePrevious = 0;
        for (int i = 0; i < channel.length; i++) {
            byte small = motion.get();
            int residual = PlayCuts.unzigzag(small == OVERFLOWED ? readOverflow(overflow) : Byte.toUnsignedInt(small));
            int value = residual + (i < 2 ? previous : 2 * previous - beforePrevious);
            channel[i] = (float) (value / STEPS_PER_UNIT);
            beforePrevious = previous;
            previous = value;
        }
    }

    private static int readOverflow(ByteBuffer overflow) {
        return Byte.toUnsignedInt(overflow.get()) | Byte.toUnsignedInt(overflow.get()) << 8
                | Byte.toUnsignedInt(overflow.get()) << 16;
    }

    private static Optional<byte[]> unpack(byte[] replay) {
        if (replay.length <= HEADER.length || !Arrays.equals(replay, 0, HEADER.length, HEADER, 0, HEADER.length)) {
            return Optional.empty();
        }
        try {
            return Optional.of(Deflate.decompress(Arrays.copyOfRange(replay, HEADER.length, replay.length),
                    MAX_UNPACKED_BYTES)).filter(ReplayFormat::isComplete);
        } catch (UncheckedIOException e) {
            return Optional.empty();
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
