package com.accsaber.backend.service.mission;

import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.mission.MissionBand;
import com.accsaber.backend.model.entity.mission.MissionPool;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class MissionTargets {

    private final MissionCalibrationService calibrationService;
    private final MissionScoreTargets scoreTargets;
    private final MissionMapTargets mapTargets;
    private final MissionSnipeTargets snipeTargets;
    private final MissionStreakTargets streakTargets;
    private final MissionPlayTargets playTargets;
    private final MissionPace pace;

    MissionTarget targetFor(MissionRequest request) {
        return switch (request.template().getType()) {
            case PLAY_N_MAPS, NO_PAUSE_N, BATCH_PLAY_N -> countTarget(request, pace.plays(request));
            case SCORES_N -> request.draw().pool() == MissionPool.clan
                    ? clanScoresTarget(request.on(easyOrMedium(request)))
                    : countTarget(request, pace.pbs(request));
            case XP_IN_WINDOW -> xpTarget(request.on(easyOrMedium(request)));
            case ACC_ON_MAP, AP_ON_MAP -> mapTargets.accOrAp(request);
            case PLAY_SPECIFIC_MAP -> mapTargets.mapOfTheDay(request.on(MissionBand.easy));
            case PB_SPECIFIC_MAP -> mapTargets.newPb(request);
            case SNIPE_PLAYER_ON_MAP -> request.settings() != null && request.settings().days() != null
                    ? scoreTargets.takeBack(request)
                    : snipeTargets.onMap(request);
            case STALE_PB_N -> scoreTargets.stalePb(request);
            case NEAR_PB_ON_MAP -> scoreTargets.nearPb(request);
            case SNIPE_PLAYER_N_MAPS -> scoreTargets.passPlayer(request);
            case NEW_TOP_PLAY_N -> scoreTargets.newTopPlay(request);
            case PB_ACC_GAIN -> scoreTargets.pbAccGain(request);
            case COMEBACK_PB -> scoreTargets.comeback(request);
            case STREAK_ON_MAP -> streakTargets.onMap(request);
            case STREAK_N_IN_CATEGORY -> streakTargets.inCategory(request);
            case CUTS_115_N -> playTargets.cuts115(request);
            case PLAYTIME_IN_WINDOW -> playTargets.playtime(request);
            case NO_RESTART_STREAK_N -> playTargets.noRestartStreak(request);
            case MIN_CUT_ON_MAP -> playTargets.minCut(request);
            case ACC_FLOOR_ON_MAP -> playTargets.accFloor(request);
            case HALF_PB_ON_MAP -> playTargets.halfPb(request);
            case TRAILING_PB_ON_MAP -> playTargets.trailingPb(request);
            case NOTE_GROUP_ACC_ON_MAP -> playTargets.noteGroup(request);
            case STREAK_SUM_N, SNIPE_RIVAL_ANY_MAP, AP_GAIN_OVERALL, PB_RANKED_BEFORE_N, PB_ABOVE_THRESHOLD,
                    CAMPAIGN_COMPLETE_N, MISSIONS_COMPLETE_N, DISTINCT_MAPS_N, SNIPE_CLANMATE_ANY_MAP,
                    MEMBERS_PLAY_MAP_N ->
                MissionBuilderService.failBuild("never-rolled-type");
        };
    }

    private static MissionBand easyOrMedium(MissionRequest request) {
        return request.rng().nextBoolean() ? MissionBand.easy : MissionBand.medium;
    }

    private static MissionTarget countTarget(MissionRequest request, int count) {
        return MissionTarget.of(request.band(), mission -> mission.targetCount(count));
    }

    private static MissionTarget clanScoresTarget(MissionRequest request) {
        int min = request.minCount();
        Integer max = request.template().getTargetCountMax();
        return countTarget(request, min + request.rng().nextInt(Math.max(1, (max != null ? max : 3) - min + 1)));
    }

    private MissionTarget xpTarget(MissionRequest request) {
        double multiplier = calibrationService.bandMultiplier(request.template(), request.band());
        int xp = (int) Math.round(Math.max(pace.usualXp(request) * multiplier, 100.0));
        return MissionTarget.of(request.band(), mission -> mission.targetXp(xp));
    }
}
