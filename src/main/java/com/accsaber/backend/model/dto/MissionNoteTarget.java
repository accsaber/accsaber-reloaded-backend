package com.accsaber.backend.model.dto;

import com.accsaber.backend.util.pattern.ChartPattern;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Builder;

@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MissionNoteTarget(
        int from,
        int to,
        ChartPattern pattern,
        Integer cut,
        Double average,
        Double pbAverage,
        Double startsAt,
        Double endsAt) {
}
