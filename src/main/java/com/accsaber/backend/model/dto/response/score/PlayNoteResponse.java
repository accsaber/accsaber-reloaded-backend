package com.accsaber.backend.model.dto.response.score;

import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Swing;

public record PlayNoteResponse(double beat, Double time, int hand, int x, int y, int direction, ScoreType type,
        Integer pre, Integer center, Integer post, Swing swing) {
}
