package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.CRC32;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.util.Deflate;

class TarfFormatTest {

    private static final int FRAME_VALUES = 23;

    private record Block(int type, byte[] payload) {
    }

    @Test
    void recordsComeInOrderAndPassTheirChecksum() {
        assertThat(records(PlayRecordings.recording(false))).extracting(Block::type).containsExactly(1, 2, 3, 4);
    }

    @Test
    void motionReadsBackAsItWasPlayed() {
        PlayRecording play = PlayRecordings.recording(false);
        ByteBuffer block = ByteBuffer.wrap(records(play).get(1).payload());
        assertThat(List.of(varint(block), varint(block), varint(block), varint(block), varint(block)))
                .containsExactly(1L << 3, 0L, 2L << 3, (long) PlayRecordings.FRAMES, 3L << 3 | 2);
        assertThat(varint(block)).isEqualTo(block.remaining());

        long[] previous = new long[FRAME_VALUES];
        long[] beforePrevious = previous;
        for (int frame = 0; frame < PlayRecordings.FRAMES; frame++) {
            long[] values = new long[FRAME_VALUES];
            float[] poses = new float[FRAME_VALUES - 2];
            for (int i = 0; i < FRAME_VALUES; i++) {
                long distance = varint(block);
                values[i] = (distance >>> 1 ^ -(distance & 1))
                        + (frame < 2 ? previous[i] : 2 * previous[i] - beforePrevious[i]);
                if (i > 1) {
                    poses[i - 2] = values[i] / 10_000f;
                }
            }
            assertThat(values[0] / 1_000_000f).isEqualTo(play.motion().times()[frame]);
            assertThat(poses).containsExactly(play.motion().poses(frame));
            beforePrevious = previous;
            previous = values;
        }
    }

    private static long varint(ByteBuffer bytes) {
        long value = 0;
        int shift = 0;
        byte next;
        do {
            next = bytes.get();
            value |= (long) (next & 0x7f) << shift;
            shift += 7;
        } while (next < 0);
        return value;
    }

    private static List<Block> records(PlayRecording play) {
        ByteBuffer file = ByteBuffer.wrap(TarfFormat.write(play)).order(ByteOrder.LITTLE_ENDIAN);
        assertThat(List.of(file.getInt(), file.getInt())).containsExactly(0x46524154, 1);
        List<Block> records = new ArrayList<>();
        while (file.hasRemaining()) {
            int type = file.get();
            assertThat(file.get()).isEqualTo((byte) 1);
            file.getShort();
            byte[] stored = new byte[file.getInt()];
            int length = file.getInt();
            int checksum = file.getInt();
            file.get(stored);
            byte[] payload = Deflate.decompress(stored);
            CRC32 crc = new CRC32();
            crc.update(payload);
            assertThat(payload).hasSize(length);
            assertThat((int) crc.getValue()).isEqualTo(checksum);
            records.add(new Block(type, payload));
        }
        return records;
    }
}
