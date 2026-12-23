package com.accsaber.backend.model.dto.response.score;

import java.time.Instant;
import java.util.List;

import com.accsaber.backend.model.dto.response.ModifierResponse;
import com.accsaber.backend.model.dto.response.common.MapDifficultyRef;
import com.accsaber.backend.model.entity.score.PlayEndType;

import lombok.Builder;

@Builder
public record PlayResponse(
        Instant endedAt,
        MapDifficultyRef map,
        PlayEndType endType,
        boolean scored,
        Double accuracy,
        Integer scoreNoMods,
        Integer maxCombo,
        Integer streak115,
        int notesPlayed,
        int mapNotes,
        int misses,
        int badCuts,
        int bombHits,
        Integer wallHits,
        Integer pauses,
        Double finishedTime,
        Double leftCut,
        Double rightCut,
        Double leftOffset,
        Double rightOffset,
        List<ModifierResponse> modifiers,
        boolean hasReplay) {
}
