package com.accsaber.backend.model.dto.response.map;

import java.util.List;

import com.accsaber.backend.model.entity.score.PlayEndType;

public record MapPlaysResponse(long plays, long completed, long lastDay, long lastWeek, List<Stop> stops) {

    public record Stop(Integer position, PlayEndType endType, long plays) {
    }
}
