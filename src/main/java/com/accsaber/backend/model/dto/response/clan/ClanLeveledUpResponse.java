package com.accsaber.backend.model.dto.response.clan;

public record ClanLeveledUpResponse(PublicClanResponse clan, int level, ClanUnlocksResponse unlocks) {
}
