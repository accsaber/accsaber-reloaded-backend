package com.accsaber.backend.util;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.Inflater;
import java.util.zip.InflaterInputStream;
import java.util.zip.ZipException;

public final class Deflate {

    private Deflate() {
    }

    public static byte[] compress(byte[] bytes) {
        ByteArrayOutputStream compressed = new ByteArrayOutputStream();
        try (Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION, true);
                DeflaterOutputStream stream = new DeflaterOutputStream(compressed, deflater)) {
            stream.write(bytes);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return compressed.toByteArray();
    }

    public static byte[] decompress(byte[] bytes) {
        return decompress(bytes, Integer.MAX_VALUE);
    }

    public static byte[] decompress(byte[] bytes, int maxBytes) {
        ByteArrayInputStream compressed = new ByteArrayInputStream(bytes);
        try (Inflater inflater = new Inflater(true);
                InflaterInputStream stream = new InflaterInputStream(compressed, inflater)) {
            byte[] decompressed = stream.readNBytes(maxBytes);
            if (stream.read() != -1 || inflater.getRemaining() > 0 || compressed.available() > 0) {
                throw new ZipException("More data than expected");
            }
            return decompressed;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
