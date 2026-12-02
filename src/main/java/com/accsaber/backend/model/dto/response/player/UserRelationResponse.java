package com.accsaber.backend.model.dto.response.player;

import java.time.Instant;
import java.util.UUID;

import com.accsaber.backend.model.dto.response.common.PlayerRef;
import com.accsaber.backend.model.entity.user.UserRelationType;

import lombok.Getter;
import lombok.experimental.SuperBuilder;

@Getter
@SuperBuilder
public class UserRelationResponse {

    private final UUID id;
    private final PlayerRef user;
    private final PlayerRef target;
    private final UserRelationType type;
    private final Instant createdAt;
    private final boolean hidden;
}
