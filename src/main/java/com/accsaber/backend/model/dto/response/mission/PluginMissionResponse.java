package com.accsaber.backend.model.dto.response.mission;

import java.util.UUID;

import lombok.Getter;
import lombok.experimental.SuperBuilder;

@Getter
@SuperBuilder
public class PluginMissionResponse extends MissionResponse {

    private UUID targetMapDifficultyId;
    private String targetPlayerId;
    private String targetPlayerName;
}
