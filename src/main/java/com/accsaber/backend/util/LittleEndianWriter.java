package com.accsaber.backend.util;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.function.Consumer;

public final class LittleEndianWriter {

    private ByteBuffer buffer = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN);

    public LittleEndianWriter putByte(int value) {
        room(Byte.BYTES).put((byte) value);
        return this;
    }

    public LittleEndianWriter putFlag(boolean value) {
        return putByte(value ? 1 : 0);
    }

    public LittleEndianWriter putShort(int value) {
        room(Short.BYTES).putShort((short) value);
        return this;
    }

    public LittleEndianWriter putInt(int value) {
        room(Integer.BYTES).putInt(value);
        return this;
    }

    public LittleEndianWriter putLong(long value) {
        room(Long.BYTES).putLong(value);
        return this;
    }

    public LittleEndianWriter putFloats(float... values) {
        room(Float.BYTES * values.length);
        for (float value : values) {
            buffer.putFloat(value);
        }
        return this;
    }

    public LittleEndianWriter putBytes(byte[] bytes) {
        room(bytes.length).put(bytes);
        return this;
    }

    public LittleEndianWriter putText(String text) {
        byte[] bytes = text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8);
        return putInt(bytes.length).putBytes(bytes);
    }

    public <T> LittleEndianWriter putAll(Collection<T> items, Consumer<T> put) {
        putInt(items.size());
        items.forEach(put);
        return this;
    }

    public void setInt(int position, int value) {
        buffer.putInt(position, value);
    }

    public int size() {
        return buffer.position();
    }

    public byte[] toByteArray() {
        return Arrays.copyOf(buffer.array(), buffer.position());
    }

    private ByteBuffer room(int bytes) {
        if (buffer.remaining() < bytes) {
            buffer = ByteBuffer.allocate(Math.max(buffer.capacity() * 2, buffer.position() + bytes))
                    .order(ByteOrder.LITTLE_ENDIAN).put(buffer.flip());
        }
        return buffer;
    }
}
