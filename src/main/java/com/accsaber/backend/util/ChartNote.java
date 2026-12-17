package com.accsaber.backend.util;

import java.util.Comparator;

public record ChartNote(float beat, int x, int y, int hand, int direction) {

    public static final Comparator<ChartNote> ORDER = Comparator.comparingInt(ChartNote::moment)
            .thenComparingInt(ChartNote::hand)
            .thenComparingInt(ChartNote::x)
            .thenComparingInt(ChartNote::y);

    public boolean sameMoment(ChartNote other) {
        return moment() == other.moment();
    }

    public boolean samePlace(ChartNote other) {
        return hand == other.hand && x == other.x && y == other.y;
    }

    private int moment() {
        return Math.round(beat * 1000);
    }
}
