package com.accsaber.backend.util;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

public final class ProtoWriter {

    private static final int VARINT = 0;
    private static final int LENGTH_DELIMITED = 2;
    private static final int FIXED_32 = 5;

    private final ByteArrayOutputStream message = new ByteArrayOutputStream();

    public ProtoWriter putInt(int field, long value) {
        return putTag(field, VARINT).putVarint(value);
    }

    public ProtoWriter putSigned(int field, long value) {
        return putTag(field, VARINT).putZigzag(value);
    }

    public ProtoWriter putFlag(int field, boolean value) {
        return putInt(field, value ? 1 : 0);
    }

    public ProtoWriter putFloat(int field, float value) {
        putTag(field, FIXED_32);
        message.writeBytes(ByteBuffer.allocate(Float.BYTES).order(ByteOrder.LITTLE_ENDIAN).putFloat(value).array());
        return this;
    }

    public ProtoWriter putFloats(int field, float... values) {
        ProtoWriter nested = new ProtoWriter();
        for (int i = 0; i < values.length; i++) {
            nested.putFloat(i + 1, values[i]);
        }
        return putMessage(field, nested);
    }

    public ProtoWriter putText(int field, String value) {
        return value == null ? this : putBytes(field, value.getBytes(StandardCharsets.UTF_8));
    }

    public ProtoWriter putMessage(int field, ProtoWriter value) {
        return putBytes(field, value.toByteArray());
    }

    public ProtoWriter putBytes(int field, byte[] value) {
        putTag(field, LENGTH_DELIMITED).putVarint(value.length);
        message.writeBytes(value);
        return this;
    }

    public ProtoWriter putZigzag(long value) {
        return putVarint(value << 1 ^ value >> 63);
    }

    public byte[] toByteArray() {
        return message.toByteArray();
    }

    private ProtoWriter putTag(int field, int type) {
        return putVarint((long) field << 3 | type);
    }

    private ProtoWriter putVarint(long value) {
        long rest = value;
        while ((rest & ~0x7fL) != 0) {
            message.write((int) (rest & 0x7f | 0x80));
            rest >>>= 7;
        }
        message.write((int) rest);
        return this;
    }
}
