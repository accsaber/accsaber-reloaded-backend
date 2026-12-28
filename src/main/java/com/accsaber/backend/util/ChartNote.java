package com.accsaber.backend.util;

import java.util.Comparator;

public record ChartNote(float beat, int x, int y, int hand, int direction) {

    public static final Comparator<ChartNote> ORDER = Comparator.comparingInt(ChartNote::moment)
            .thenComparingInt(ChartNote::hand)
            .thenComparingInt(ChartNote::x)
            .thenComparingInt(ChartNote::y);

    private static final int[] MIRRORED_DIRECTIONS = { 0, 1, 3, 2, 5, 4, 7, 6, 8 };

    public boolean sameMoment(ChartNote other) {
        return moment() == other.moment();
    }

    public boolean samePlace(ChartNote other) {
        return hand == other.hand && x == other.x && y == other.y;
    }

    public ChartNote mirrored() {
        return new ChartNote(beat, 3 - x, y, 1 - hand, mirrored(direction));
    }

    public static int mirrored(int direction) {
        return MIRRORED_DIRECTIONS[Math.clamp(direction, 0, 8)];
    }

    private int moment() {
        return Math.round(beat * 1000);
    }
}
