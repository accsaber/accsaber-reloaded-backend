package com.accsaber.backend.service.score;

import com.accsaber.backend.model.dto.request.score.PluginNote.ScoreType;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse.Swing;

record NoteCut(ScoreType type, int pre, int center, int post, Swing swing) {

    boolean isHit() {
        return type == ScoreType.normal;
    }

    int points() {
        return pre + center + post;
    }
}
