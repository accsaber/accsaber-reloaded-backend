package com.accsaber.backend.service.coach;

import java.util.stream.Stream;

import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.service.score.NoteLosses;
import com.accsaber.backend.service.score.NoteLosses.Sample;
import com.accsaber.backend.util.pattern.ChartSwing;

final class CutSides {

    static final int LEFT = 2;
    static final int RIGHT = 3;

    private static final double MIN_BIAS_MM = 8;
    private static final double SURE = 3;

    private CutSides() {
    }

    static double side(PlayNoteResponse cut) {
        return cut.direction() == ChartSwing.UP || cut.direction() == LEFT ? cut.swing().offset()
                : -cut.swing().offset();
    }

    static double bias(Stream<PlayNoteResponse> cuts, int minNotes) {
        Sample sides = NoteLosses.sampleOf(cuts.mapToDouble(CutSides::side).toArray());
        boolean certain = sides.count() >= minNotes && Math.abs(sides.mean()) >= MIN_BIAS_MM
                && Math.abs(sides.mean()) >= SURE * Math.sqrt(sides.variance() / sides.count());
        return certain ? sides.mean() : 0;
    }

    static boolean isUpOrDown(PlayNoteResponse cut) {
        return cut.direction() == ChartSwing.UP || cut.direction() == ChartSwing.DOWN;
    }

    static boolean isOuterLane(PlayNoteResponse cut) {
        return cut.x() == 3 * cut.hand();
    }
}
