package com.accsaber.backend.service.coach;

import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Swing;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;

final class CoachNotes {

    private CoachNotes() {
    }

    static PlayNoteResponse hit(double time, int hand, int x, int y, int direction, int center) {
        return hit(time, hand, x, y, direction, center, 0, 0, 0);
    }

    static PlayNoteResponse hit(double time, int hand, int x, int y, int direction, int center, double offset,
            double angle, int timing) {
        return new PlayNoteResponse(time, time, hand, x, y, direction, ScoreType.normal, 70, center, 30,
                new Swing(offset, angle, 100, 60, timing, 2500));
    }

    static PlayNoteResponse miss(double time, int hand, int x, int y, int direction) {
        return new PlayNoteResponse(time, time, hand, x, y, direction, ScoreType.miss, null, null, null, null);
    }
}
