package com.accsaber.backend.util;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

public final class NoteLayouts {

    private static final int BYTES_PER_NOTE = 8;

    private NoteLayouts() {
    }

    public static byte[] encode(List<ChartNote> notes) {
        ByteBuffer buffer = ByteBuffer.allocate(notes.size() * BYTES_PER_NOTE);
        notes.forEach(note -> buffer.putFloat(note.beat()));
        notes.forEach(note -> buffer.put((byte) note.x()));
        notes.forEach(note -> buffer.put((byte) note.y()));
        notes.forEach(note -> buffer.put((byte) note.hand()));
        notes.forEach(note -> buffer.put((byte) note.direction()));
        return Deflate.compress(buffer.array());
    }

    public static List<ChartNote> decode(byte[] layout) {
        ByteBuffer buffer = ByteBuffer.wrap(Deflate.decompress(layout));
        int count = buffer.capacity() / BYTES_PER_NOTE;
        List<ChartNote> notes = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int column = count * Float.BYTES + i;
            notes.add(new ChartNote(buffer.getFloat(i * Float.BYTES), buffer.get(column), buffer.get(column + count),
                    buffer.get(column + 2 * count), buffer.get(column + 3 * count)));
        }
        return notes;
    }
}
