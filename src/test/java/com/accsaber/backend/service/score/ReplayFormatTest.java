package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.util.Deflate;

class ReplayFormatTest {

    private static final int CHANNEL_BYTES = 17 * 60;

    @Test
    void motionWithItsOverflowIsAReplay() {
        assertThat(ReplayFormat.isValid(replay(60, 1.5f, 0, CHANNEL_BYTES))).isTrue();

        byte[] unpacked = motion(60, 1.5f, 1, CHANNEL_BYTES + 3);
        unpacked[20] = (byte) 255;
        assertThat(ReplayFormat.isValid(packed(unpacked))).isTrue();
        assertThat(ReplayFormat.isValid(packed(Arrays.copyOf(unpacked, unpacked.length - 1)))).isFalse();
    }

    @Test
    void motionThatDoesNotAddUpIsRefused() {
        assertThat(ReplayFormat.isValid(replay(60, 1.5f, 0, CHANNEL_BYTES + 1))).isFalse();
        assertThat(ReplayFormat.isValid(replay(61, 1.5f, 0, CHANNEL_BYTES))).isFalse();
        assertThat(ReplayFormat.isValid(replay(0, 1.5f, 0, CHANNEL_BYTES))).isFalse();
        assertThat(ReplayFormat.isValid(replay(Integer.MAX_VALUE, 1.5f, 0, CHANNEL_BYTES))).isFalse();
        assertThat(ReplayFormat.isValid(replay(60, Float.NaN, 0, CHANNEL_BYTES))).isFalse();
        assertThat(ReplayFormat.isValid(replay(60, 1.5f, 2, CHANNEL_BYTES))).isFalse();
    }

    @Test
    void otherFilesAreRefused() {
        byte[] replay = replay(60, 1.5f, 0, CHANNEL_BYTES);
        byte[] newerVersion = replay.clone();
        newerVersion[3] = 2;

        assertThat(ReplayFormat.isValid(newerVersion)).isFalse();
        assertThat(ReplayFormat.isValid(new byte[] { 'A', 'C', 'R', 1 })).isFalse();
        assertThat(ReplayFormat.isValid(new byte[] { 'A', 'C', 'R', 1, 'h', 'i' })).isFalse();
        assertThat(ReplayFormat.isValid(Arrays.copyOf(replay, replay.length - 1))).isFalse();
        assertThat(ReplayFormat.isValid(Arrays.copyOf(replay, replay.length + 1))).isFalse();
        assertThat(ReplayFormat.isValid(Arrays.copyOf(replay, replay.length + 5000))).isFalse();
    }

    @Test
    void smallFileThatUnpacksToALotIsRefused() {
        int frames = 300_000;
        byte[] bomb = replay(frames, 0, 0, 17 * frames);

        assertThat(bomb.length).isLessThan(ReplayService.MAX_BYTES);
        assertThat(ReplayFormat.isValid(bomb)).isFalse();
    }

    static byte[] replay(int frames, float startTime, int leftHanded, int channelBytes) {
        return packed(motion(frames, startTime, leftHanded, channelBytes));
    }

    private static byte[] motion(int frames, float startTime, int leftHanded, int channelBytes) {
        return ByteBuffer.allocate(9 + channelBytes).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(frames).putFloat(startTime).put((byte) leftHanded).array();
    }

    private static byte[] packed(byte[] motion) {
        byte[] deflated = Deflate.compress(motion);
        return ByteBuffer.allocate(4 + deflated.length).put(new byte[] { 'A', 'C', 'R', 1 }).put(deflated).array();
    }
}
