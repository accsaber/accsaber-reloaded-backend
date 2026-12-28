package com.accsaber.backend.util;

import java.util.List;

public record Chart(List<ChartNote> notes, Tempo tempo) {

    public double secondsAt(ChartNote note) {
        return Rounding.round(tempo.secondsAt(note.beat()), 3);
    }
}
