package com.accsaber.backend.model.dto.response.player;

import com.accsaber.backend.model.dto.response.clan.PublicClanResponse;

import lombok.Getter;
import lombok.experimental.SuperBuilder;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.ser.std.ToStringSerializer;

@Getter
@SuperBuilder
public class PluginUserRelationResponse extends UserRelationResponse {

    @JsonSerialize(using = ToStringSerializer.class)
    private final Long userId;
    @JsonSerialize(using = ToStringSerializer.class)
    private final Long targetUserId;
    private final String targetName;
    private final String targetAvatarUrl;
    private final String targetCdnAvatarUrl;
    private final PublicClanResponse targetClan;
    private final String targetCountry;
}
