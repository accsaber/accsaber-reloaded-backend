CREATE TABLE maps_of_the_day (
    day               DATE PRIMARY KEY,
    map_difficulty_id UUID NOT NULL REFERENCES map_difficulties(id),
    user_mission_id   UUID UNIQUE REFERENCES user_missions(id)
);

CREATE INDEX idx_maps_of_the_day_map_difficulty
    ON maps_of_the_day(map_difficulty_id, day DESC);

ALTER TABLE mission_templates DROP CONSTRAINT chk_mission_template_type;
ALTER TABLE mission_templates ADD CONSTRAINT chk_mission_template_type CHECK (type IN (
    'PLAY_N_MAPS', 'XP_IN_WINDOW',
    'ACC_ON_MAP', 'AP_ON_MAP',
    'PB_SPECIFIC_MAP', 'PB_ABOVE_THRESHOLD',
    'SNIPE_PLAYER_ON_MAP', 'STREAK_ON_MAP', 'STREAK_N_IN_CATEGORY',
    'STREAK_SUM_N', 'COMEBACK_PB', 'SCORES_N',
    'SNIPE_RIVAL_ANY_MAP', 'AP_GAIN_OVERALL', 'BATCH_PLAY_N',
    'PB_RANKED_BEFORE_N', 'CAMPAIGN_COMPLETE_N', 'MISSIONS_COMPLETE_N',
    'STALE_PB_N', 'NEAR_PB_ON_MAP', 'NO_PAUSE_N',
    'SNIPE_PLAYER_N_MAPS', 'NEW_TOP_PLAY_N', 'PB_ACC_GAIN',
    'CUTS_115_N', 'NO_RESTART_STREAK_N', 'PLAYTIME_IN_WINDOW',
    'MIN_CUT_ON_MAP', 'ACC_FLOOR_ON_MAP', 'HALF_PB_ON_MAP',
    'TRAILING_PB_ON_MAP', 'NOTE_GROUP_ACC_ON_MAP',
    'DISTINCT_MAPS_N', 'SNIPE_CLANMATE_ANY_MAP',
    'PLAY_SPECIFIC_MAP', 'MEMBERS_PLAY_MAP_N'
));

ALTER TABLE mission_templates DROP CONSTRAINT chk_mission_templates_fixed_target_types;
ALTER TABLE mission_templates ADD CONSTRAINT chk_mission_templates_fixed_target_types CHECK (
    type NOT IN ('STREAK_SUM_N', 'SNIPE_RIVAL_ANY_MAP', 'AP_GAIN_OVERALL', 'PB_RANKED_BEFORE_N',
                 'CAMPAIGN_COMPLETE_N', 'MISSIONS_COMPLETE_N', 'DISTINCT_MAPS_N', 'SNIPE_CLANMATE_ANY_MAP',
                 'MEMBERS_PLAY_MAP_N')
    OR pool IN ('event', 'community', 'clan')
);

ALTER TABLE mission_templates DROP CONSTRAINT chk_mission_templates_clan_fixed_targets;
ALTER TABLE mission_templates ADD CONSTRAINT chk_mission_templates_clan_fixed_targets CHECK (
    pool <> 'clan'
    OR event_targets IS NOT NULL
    OR type NOT IN ('STREAK_SUM_N', 'SNIPE_RIVAL_ANY_MAP', 'AP_GAIN_OVERALL', 'PB_RANKED_BEFORE_N',
                 'CAMPAIGN_COMPLETE_N', 'MISSIONS_COMPLETE_N', 'DISTINCT_MAPS_N', 'SNIPE_CLANMATE_ANY_MAP',
                 'MEMBERS_PLAY_MAP_N')
);

ALTER TABLE mission_templates DROP CONSTRAINT chk_mission_templates_community_window;
ALTER TABLE mission_templates ADD CONSTRAINT chk_mission_templates_community_window CHECK (
    pool <> 'community' OR event_id IS NOT NULL OR completable_until IS NOT NULL OR type = 'PLAY_SPECIFIC_MAP'
);

CREATE UNIQUE INDEX uq_mission_templates_map_of_the_day
    ON mission_templates(type)
    WHERE pool = 'community' AND type = 'PLAY_SPECIFIC_MAP' AND active;

INSERT INTO mission_templates (code, name, description, type, pool, weight, guaranteed_doable, xp_curve_id,
                               xp_multiplier, fixed_xp, band_easy, band_medium, band_hard, event_targets)
VALUES
    ('map_of_the_day', 'Map of the day',
     'Finish {map} today, the more players do it the more XP everyone gets.',
     'PLAY_SPECIFIC_MAP', 'community', 100, false, NULL, 1.0, 50, 0.92, 1.00, 1.08,
     '{"requirePass": true, "xpPerPlayer": 10, "maxXp": 500}'),
    ('daily_map_of_the_day', 'Today''s Pick',
     'Finish the map of the day, today it''s {map}.',
     'PLAY_SPECIFIC_MAP', 'daily', 40, true, 'acc00000-0000-0000-0000-000000000010', 0.80, NULL, 0.92, 1.00, 1.08,
     '{"requirePass": true}'),
    ('clan_map_of_the_day', 'All together now',
     'At least {count} of you finish the map of the day on the same day, any day this week.',
     'MEMBERS_PLAY_MAP_N', 'clan', 100, false, NULL, 1.0, 150, 0.92, 1.00, 1.08,
     '{"count": 2}');
