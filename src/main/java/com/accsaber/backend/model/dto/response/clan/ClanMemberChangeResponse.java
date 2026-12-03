package com.accsaber.backend.model.dto.response.clan;

import com.accsaber.backend.model.dto.response.common.PlayerRef;

public record ClanMemberChangeResponse(PublicClanResponse clan, PlayerRef player) {
}
