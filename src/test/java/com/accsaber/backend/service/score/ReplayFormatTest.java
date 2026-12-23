package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.service.score.ReplayMotion.HsvConfig;
import com.accsaber.backend.util.Deflate;

class ReplayFormatTest {

    private static final int CHANNEL_BYTES = 24 * 60;

    @Test
    void motionWithItsOverflowIsAReplay() {
        assertThat(ReplayFormat.isValid(replay(60, 0, CHANNEL_BYTES))).isTrue();

        byte[] unpacked = motion(60, 1, CHANNEL_BYTES + 3);
        unpacked[200] = (byte) 255;
        assertThat(ReplayFormat.isValid(packed(unpacked))).isTrue();
        assertThat(ReplayFormat.isValid(packed(Arrays.copyOf(unpacked, unpacked.length - 1)))).isFalse();
    }

    @Test
    void motionThatDoesNotAddUpIsRefused() {
        assertThat(ReplayFormat.isValid(replay(60, 0, CHANNEL_BYTES + 1))).isFalse();
        assertThat(ReplayFormat.isValid(replay(61, 0, CHANNEL_BYTES))).isFalse();
        assertThat(ReplayFormat.isValid(replay(0, 0, CHANNEL_BYTES))).isFalse();
        assertThat(ReplayFormat.isValid(replay(Integer.MAX_VALUE, 0, CHANNEL_BYTES))).isFalse();
        assertThat(ReplayFormat.isValid(replay(60, 2, CHANNEL_BYTES))).isFalse();

        byte[] brokenBoostFlag = motion(60, 0, CHANNEL_BYTES);
        brokenBoostFlag[5] = 2;
        assertThat(ReplayFormat.isValid(packed(brokenBoostFlag))).isFalse();
    }

    @Test
    void hsvConfigComesAfterTheMotion() {
        assertThat(ReplayFormat.isValid(withHsvConfig(1, 256 * 1024))).isTrue();
        assertThat(ReplayFormat.isValid(withHsvConfig(2, 1))).isTrue();
        assertThat(ReplayFormat.isValid(withHsvConfig(1, 256 * 1024 + 1))).isFalse();
        assertThat(ReplayFormat.isValid(withHsvConfig(1, 0))).isFalse();
        assertThat(ReplayFormat.isValid(withHsvConfig(0, 1))).isFalse();
        assertThat(ReplayFormat.isValid(withHsvConfig(3, 1))).isFalse();
    }

    @Test
    void motionReadsBackAsTheValuesItWasMadeFrom() {
        byte[] unpacked = motion(4, 1, 24 * 4 + 4);
        unpacked[150] = 20;
        unpacked[151] = 3;
        unpacked[152] = 1;
        unpacked[150 + 4] = (byte) 255;
        unpacked[150 + 24 * 4] = (byte) 0xa0;
        unpacked[150 + 24 * 4 + 1] = (byte) 0x86;
        unpacked[150 + 24 * 4 + 2] = 1;
        unpacked[150 + 24 * 4 + 3] = 2;
        unpacked[150 + 24 * 4 + 4] = '7';

        ReplayMotion motion = ReplayFormat.read(packed(unpacked)).orElseThrow();

        assertThat(motion.leftHanded()).isTrue();
        assertThat(motion.times()).containsExactly(0.001f, 0.0008f, 0.0005f, 0.0002f);
        assertThat(motion.channels()[1]).containsExactly(5f, 5f, 5f, 5f);
        assertThat(motion.hsv()).isEqualTo(new HsvConfig(true, "7"));
    }

    @Test
    void otherFilesAreRefused() {
        byte[] replay = replay(60, 0, CHANNEL_BYTES);
        byte[] newerVersion = replay.clone();
        newerVersion[4] = 2;

        assertThat(ReplayFormat.isValid(newerVersion)).isFalse();
        assertThat(ReplayFormat.isValid(new byte[] { 'R', 'A', 'C', 'C', 1 })).isFalse();
        assertThat(ReplayFormat.isValid(new byte[] { 'R', 'A', 'C', 'C', 1, 'h', 'i' })).isFalse();
        assertThat(ReplayFormat.isValid(Arrays.copyOf(replay, replay.length - 1))).isFalse();
        assertThat(ReplayFormat.isValid(Arrays.copyOf(replay, replay.length + 1))).isFalse();
        assertThat(ReplayFormat.isValid(Arrays.copyOf(replay, replay.length + 5000))).isFalse();
    }

    @Test
    void smallFileThatUnpacksToALotIsRefused() {
        int frames = 400_000;
        byte[] bomb = replay(frames, 0, 24 * frames);

        assertThat(bomb.length).isLessThan(ReplayService.MAX_BYTES);
        assertThat(ReplayFormat.isValid(bomb)).isFalse();
    }

    private static byte[] withHsvConfig(int platform, int bytes) {
        byte[] motion = motion(60, 0, CHANNEL_BYTES + bytes);
        motion[150 + CHANNEL_BYTES] = (byte) platform;
        return packed(motion);
    }

    static byte[] replay(int frames, int leftHanded, int channelBytes) {
        return packed(motion(frames, leftHanded, channelBytes));
    }

    private static byte[] motion(int frames, int leftHanded, int channelBytes) {
        return ByteBuffer.allocate(150 + channelBytes + 1).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(frames).put((byte) leftHanded).array();
    }

    private static byte[] packed(byte[] motion) {
        byte[] deflated = Deflate.compress(motion);
        return ByteBuffer.allocate(5 + deflated.length).put(new byte[] { 'R', 'A', 'C', 'C', 1 }).put(deflated).array();
    }
}
