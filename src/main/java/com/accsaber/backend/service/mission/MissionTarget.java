package com.accsaber.backend.service.mission;

import java.util.function.UnaryOperator;

import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.UserMission.UserMissionBuilder;

record MissionTarget(MissionBand band, Double snipeDistance, double xpBoost, UnaryOperator<UserMissionBuilder> aim) {

    static MissionTarget of(MissionBand band, UnaryOperator<UserMissionBuilder> aim) {
        return new MissionTarget(band, null, 1.0, aim);
    }
}
