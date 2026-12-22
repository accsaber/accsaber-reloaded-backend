package com.accsaber.backend.util;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

public record Tempo(List<Change> changes) {

    private static final int BYTES_PER_CHANGE = 2 * Float.BYTES;

    public record Change(float beat, float bpm) {

        private boolean isPlayable() {
            return Float.isFinite(beat) && Float.isFinite(bpm) && bpm > 0;
        }

        private double secondsUntil(double laterBeat) {
            return (laterBeat - beat) * 60 / bpm;
        }
    }

    public static Tempo of(float songBpm, Stream<Change> changes) {
        List<Change> playable = new ArrayList<>(changes.filter(Change::isPlayable)
                .sorted(Comparator.comparingDouble(Change::beat))
                .toList());
        Change start = new Change(0, songBpm);
        if (start.isPlayable() && (playable.isEmpty() || playable.getFirst().beat() > 0)) {
            playable.addFirst(start);
        }
        return new Tempo(List.copyOf(playable));
    }

    public static Tempo decode(byte[] tempo) {
        ByteBuffer buffer = ByteBuffer.wrap(tempo);
        List<Change> changes = new ArrayList<>(tempo.length / BYTES_PER_CHANGE);
        while (buffer.hasRemaining()) {
            changes.add(new Change(buffer.getFloat(), buffer.getFloat()));
        }
        return new Tempo(changes);
    }

    public byte[] encode() {
        ByteBuffer buffer = ByteBuffer.allocate(changes.size() * BYTES_PER_CHANGE);
        changes.forEach(change -> buffer.putFloat(change.beat()).putFloat(change.bpm()));
        return buffer.array();
    }

    public boolean isKnown() {
        return !changes.isEmpty();
    }

    public double secondsAt(double beat) {
        Change current = changes.getFirst();
        double seconds = 0;
        for (Change next : changes) {
            if (next.beat() >= beat) {
                break;
            }
            seconds += current.secondsUntil(next.beat());
            current = next;
        }
        return seconds + current.secondsUntil(beat);
    }
}
