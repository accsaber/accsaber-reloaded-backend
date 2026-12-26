package com.accsaber.backend.model.dto.request.score;

import java.util.Collection;

import com.accsaber.backend.model.entity.score.PlayEndType;

public record PlayFilter(
        Collection<PlayEndType> endType,
        Boolean fullCombo,
        Double minAccuracy,
        Double maxAccuracy) {

    public PlayFilter {
        fullCombo = Boolean.TRUE.equals(fullCombo);
    }

    public boolean readsNotes() {
        return fullCombo || hasAccuracyRange();
    }

    public boolean hasAccuracyRange() {
        return minAccuracy != null || maxAccuracy != null;
    }
}
