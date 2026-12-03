package com.accsaber.backend.model.event;

import com.accsaber.backend.model.dto.response.clan.ClanUnlocksResponse;
import com.accsaber.backend.model.entity.clan.Clan;

public record ClanLeveledUpEvent(Clan clan, int level, ClanUnlocksResponse unlocks) {
}
