package com.accsaber.backend.model.dto;

import com.accsaber.backend.model.entity.mission.NoteGroup;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Builder;

@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MissionNoteTarget(
        int from,
        int to,
        NoteGroup group,
        Integer cut,
        Double average,
        Double pbAverage,
        Double startsAt,
        Double endsAt) {
}
