package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

class BsorFormatTest {

    @Test
    void infoAndFramesComeFirst() {
        ByteBuffer bsor = write();

        assertThat(bsor.getInt()).isEqualTo(0x442d3d69);
        assertThat(bsor.getShort()).isEqualTo((short) 1);
        assertThat(IntStream.range(0, 13).mapToObj(i -> string(bsor)).toList()).containsExactly("AccSaber", "",
                "1797000000", "76561198000000001", "Näme", "", "", "", "", "HASH", "Song", "Mapper", "ExpertPlus");
        assertThat(bsor.getInt()).isEqualTo(113);
        assertThat(List.of(string(bsor), string(bsor), string(bsor))).containsExactly("Standard", "", "FS");
        assertThat(bsor.getFloat()).isEqualTo(17.5f);
        assertThat(bsor.get()).isZero();
        assertThat(bsor.getFloat()).isEqualTo(1.8f);
        assertThat(List.of(bsor.getFloat(), bsor.getFloat(), bsor.getFloat())).containsExactly(0f, 3.5f, 0f);

        assertThat(bsor.get()).isEqualTo((byte) 1);
        assertThat(bsor.getInt()).isEqualTo(PlayRecordings.FRAMES);
        bsor.position(bsor.position() + 92);
        assertThat(bsor.getFloat()).isEqualTo(0.1f);
        assertThat(bsor.getInt()).isEqualTo(10);
        assertThat(bsor.getFloat()).isEqualTo(15.1f);
        bsor.position(bsor.position() + 24);
        assertThat(bsor.getFloat()).isEqualTo(1.1f);
        bsor.position(bsor.position() + 24);
        assertThat(bsor.getFloat()).isEqualTo(8.1f);
    }

    @Test
    void cutLandsWhereTheOffsetSaysItDid() {
        ByteBuffer bsor = notesOf(write());

        assertThat(bsor.getInt()).isEqualTo(4);
        assertNote(bsor, 1001, 0.99f, 1, 0);
        bsor.position(bsor.position() + 4);
        assertThat(bsor.getFloat()).isEqualTo(12f);
        assertVector(bsor, 0, -1, 0);
        assertThat(bsor.getInt()).isZero();
        assertThat(bsor.getFloat()).isEqualTo(0.01f);
        assertThat(bsor.getFloat()).isZero();
        assertVector(bsor, -0.3 - 0.04, 0.85, 1);
        assertVector(bsor, -1, 0, 0);
        assertThat(bsor.getFloat()).isEqualTo(0.04f);
        assertThat(bsor.getFloat()).isZero();
        assertThat(bsor.getFloat()).isEqualTo(1f);
        assertThat(bsor.getFloat()).isEqualTo(1f);

        assertNote(bsor, 2038, 1.5f, 1.5f, 3);
        assertNote(bsor, 2012, 2.15f, 2, 2);
        assertNote(bsor, 3218, 3, 3, 1);
        assertThat(bsor.get(bsor.position() + 1)).isZero();
    }

    @Test
    void wallsHeightsAndPausesCloseTheFile() {
        ByteBuffer bsor = notesOf(write());
        bsor.position(bsor.position() + 4 + 88 + 16 + 16 + 88);

        assertThat(bsor.get()).isEqualTo((byte) 3);
        assertThat(bsor.getInt()).isEqualTo(1);
        assertThat(bsor.getInt()).isEqualTo(301);
        assertThat(bsor.getFloat()).isCloseTo(0.21f, within(1e-6f));
        assertThat(List.of(bsor.getFloat(), bsor.getFloat())).containsExactly(2.5f, 2.5f);
        assertThat(bsor.get()).isEqualTo((byte) 4);
        assertThat(bsor.getInt()).isEqualTo(2);
        assertThat(List.of(bsor.getFloat(), bsor.getFloat())).containsExactly(1.8f, 0f);
        assertThat(List.of(bsor.getFloat(), bsor.getFloat())).containsExactly(1.7f, 3.5f);
        assertThat(bsor.get()).isEqualTo((byte) 5);
        assertThat(bsor.getInt()).isEqualTo(1);
        assertThat(bsor.getLong()).isEqualTo(3);
        assertThat(bsor.getFloat()).isEqualTo(1.25f);
        assertThat(bsor.hasRemaining()).isFalse();
    }

    private static void assertNote(ByteBuffer bsor, int id, float time, float spawnTime, int type) {
        assertThat(bsor.getInt()).isEqualTo(id);
        assertThat(bsor.getFloat()).isEqualTo(time);
        assertThat(bsor.getFloat()).isEqualTo(spawnTime);
        assertThat(bsor.getInt()).isEqualTo(type);
    }

    private static void assertVector(ByteBuffer bsor, double x, double y, double z) {
        assertThat((double) bsor.getFloat()).isCloseTo(x, within(1e-6));
        assertThat((double) bsor.getFloat()).isCloseTo(y, within(1e-6));
        assertThat((double) bsor.getFloat()).isCloseTo(z, within(1e-6));
    }

    private static ByteBuffer notesOf(ByteBuffer bsor) {
        bsor.position(6);
        IntStream.range(0, 13).forEach(i -> string(bsor));
        bsor.getInt();
        IntStream.range(0, 3).forEach(i -> string(bsor));
        bsor.position(bsor.position() + 21 + 5 + 92 * PlayRecordings.FRAMES);
        assertThat(bsor.get()).isEqualTo((byte) 2);
        return bsor;
    }

    private static String string(ByteBuffer bsor) {
        byte[] text = new byte[bsor.getInt()];
        bsor.get(text);
        return new String(text, StandardCharsets.UTF_8);
    }

    private static ByteBuffer write() {
        return ByteBuffer.wrap(BsorFormat.write(PlayRecordings.recording(false))).order(ByteOrder.LITTLE_ENDIAN);
    }
}
