package com.accsaber.backend.model.dto.response.clan;

import java.util.List;

import com.accsaber.backend.model.dto.response.mission.MissionContributorResponse;
import com.accsaber.backend.model.dto.response.mission.MissionResponse;

public record ClanMissionCompletedResponse(PublicClanResponse clan, MissionResponse mission,
        List<MissionContributorResponse> contributors) {
}
