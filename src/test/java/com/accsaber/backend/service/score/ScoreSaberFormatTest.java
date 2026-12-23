package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.tukaani.xz.LZMAInputStream;

class ScoreSaberFormatTest {

    private static final int HEADER_BYTES = 28;

    @Test
    void scoresStartWhereTheHeaderPoints() throws IOException {
        ByteBuffer replay = replay();

        replay.position(replay.getInt(4 * Integer.BYTES));
        assertThat(replay.getInt()).isEqualTo(5);
        assertThat(List.of(replay.getInt(), replay.getFloat(), replay.getInt(), replay.getFloat()))
                .containsExactly(113, 0.99f, 113, 1.5f);
    }

    @Test
    void colorsComeAlong() throws IOException {
        ByteBuffer replay = replay();

        replay.position(replay.getInt(8 * Integer.BYTES));
        assertThat(List.of(replay.getInt(), replay.getInt(), replay.getInt())).containsExactly(0x31585353, 1, 4);
        assertThat(text(replay)).isEqualTo("scoresaber.play-settings");
        assertThat(replay.getInt()).isEqualTo(1);
        int settingsEnd = replay.getInt() + replay.position();
        assertThat(List.of(replay.getFloat(), replay.getFloat())).containsExactly(1f, 17.5f);
        replay.position(replay.position() + 17);
        assertThat(replay.get()).isEqualTo((byte) 1);
        assertThat(replay.getFloat()).isEqualTo(0.1f);
        replay.position(settingsEnd);
        assertThat(text(replay)).isEqualTo("scoresaber.pause-events");
    }

    private static ByteBuffer replay() throws IOException {
        byte[] file = ScoreSaberFormat.write(PlayRecordings.recording(false));
        assertThat(new String(file, 0, HEADER_BYTES, StandardCharsets.UTF_8)).startsWith("ScoreSaber Replay 👌🤠\r\n");
        try (LZMAInputStream lzma = new LZMAInputStream(
                new ByteArrayInputStream(file, HEADER_BYTES, file.length - HEADER_BYTES))) {
            return ByteBuffer.wrap(lzma.readAllBytes()).order(ByteOrder.LITTLE_ENDIAN);
        }
    }

    private static String text(ByteBuffer replay) {
        byte[] text = new byte[replay.getInt()];
        replay.get(text);
        return new String(text, StandardCharsets.UTF_8);
    }
}
