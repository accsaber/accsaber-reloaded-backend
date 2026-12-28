package com.accsaber.backend.model.entity.mission;

public enum MissionType {
    PLAY_N_MAPS(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    XP_IN_WINDOW(MissionTrigger.SCORE, MissionProgressAxis.XP),
    ACC_ON_MAP(MissionTrigger.SCORE, MissionProgressAxis.BINARY),
    AP_ON_MAP(MissionTrigger.SCORE, MissionProgressAxis.BINARY),
    PB_SPECIFIC_MAP(MissionTrigger.SCORE, MissionProgressAxis.BINARY),
    PB_ABOVE_THRESHOLD(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    SNIPE_PLAYER_ON_MAP(MissionTrigger.SCORE, MissionProgressAxis.BINARY),
    STREAK_ON_MAP(MissionTrigger.SCORE, MissionProgressAxis.BINARY),
    STREAK_N_IN_CATEGORY(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    STREAK_SUM_N(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    COMEBACK_PB(MissionTrigger.SCORE, MissionProgressAxis.BINARY),
    SCORES_N(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    STALE_PB_N(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    NEAR_PB_ON_MAP(MissionTrigger.SCORE, MissionProgressAxis.BINARY),
    NO_PAUSE_N(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    SNIPE_PLAYER_N_MAPS(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    NEW_TOP_PLAY_N(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    PB_ACC_GAIN(MissionTrigger.SCORE, MissionProgressAxis.BINARY),
    SNIPE_RIVAL_ANY_MAP(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    AP_GAIN_OVERALL(MissionTrigger.SCORE, MissionProgressAxis.AP),
    BATCH_PLAY_N(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    DISTINCT_MAPS_N(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    SNIPE_CLANMATE_ANY_MAP(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    PB_RANKED_BEFORE_N(MissionTrigger.SCORE, MissionProgressAxis.COUNT),
    PLAY_SPECIFIC_MAP(MissionTrigger.SCORE, MissionProgressAxis.BINARY),
    MEMBERS_PLAY_MAP_N(MissionTrigger.MAP_OF_THE_DAY, MissionProgressAxis.COUNT),
    CAMPAIGN_COMPLETE_N(MissionTrigger.CAMPAIGN, MissionProgressAxis.COUNT),
    MISSIONS_COMPLETE_N(MissionTrigger.MISSION, MissionProgressAxis.COUNT),
    CUTS_115_N(MissionTrigger.PLAY, MissionProgressAxis.COUNT),
    NO_RESTART_STREAK_N(MissionTrigger.PLAY, MissionProgressAxis.COUNT),
    PLAYTIME_IN_WINDOW(MissionTrigger.PLAY, MissionProgressAxis.SECONDS),
    MIN_CUT_ON_MAP(MissionTrigger.PLAY, MissionProgressAxis.BINARY),
    ACC_FLOOR_ON_MAP(MissionTrigger.PLAY, MissionProgressAxis.BINARY),
    HALF_PB_ON_MAP(MissionTrigger.PLAY, MissionProgressAxis.BINARY),
    TRAILING_PB_ON_MAP(MissionTrigger.PLAY, MissionProgressAxis.BINARY),
    NOTE_GROUP_ACC_ON_MAP(MissionTrigger.PLAY, MissionProgressAxis.BINARY);

    private final MissionTrigger trigger;
    private final MissionProgressAxis axis;

    MissionType(MissionTrigger trigger, MissionProgressAxis axis) {
        this.trigger = trigger;
        this.axis = axis;
    }

    public MissionTrigger getTrigger() {
        return trigger;
    }

    public MissionProgressAxis getAxis() {
        return axis;
    }

    public boolean hasFixedTarget() {
        return switch (this) {
            case STREAK_SUM_N, SNIPE_RIVAL_ANY_MAP, AP_GAIN_OVERALL, PB_RANKED_BEFORE_N,
                    CAMPAIGN_COMPLETE_N, MISSIONS_COMPLETE_N, DISTINCT_MAPS_N, SNIPE_CLANMATE_ANY_MAP,
                    MEMBERS_PLAY_MAP_N -> true;
            default -> false;
        };
    }

    public boolean isRolledOnly() {
        return switch (this) {
            case NEW_TOP_PLAY_N, NO_RESTART_STREAK_N, MIN_CUT_ON_MAP, HALF_PB_ON_MAP, TRAILING_PB_ON_MAP,
                    NOTE_GROUP_ACC_ON_MAP -> true;
            default -> false;
        };
    }

    public boolean needsDays() {
        return this == STALE_PB_N || this == NEAR_PB_ON_MAP || this == DISTINCT_MAPS_N;
    }
}
