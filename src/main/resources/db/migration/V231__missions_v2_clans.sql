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
    'DISTINCT_MAPS_N', 'SNIPE_CLANMATE_ANY_MAP'
));

ALTER TABLE mission_templates DROP CONSTRAINT chk_mission_templates_fixed_target_types;
ALTER TABLE mission_templates ADD CONSTRAINT chk_mission_templates_fixed_target_types CHECK (
    type NOT IN ('STREAK_SUM_N', 'SNIPE_RIVAL_ANY_MAP', 'AP_GAIN_OVERALL', 'PB_RANKED_BEFORE_N',
                 'CAMPAIGN_COMPLETE_N', 'MISSIONS_COMPLETE_N', 'DISTINCT_MAPS_N', 'SNIPE_CLANMATE_ANY_MAP')
    OR pool IN ('event', 'community', 'clan')
);

ALTER TABLE mission_templates DROP CONSTRAINT chk_mission_templates_clan_fixed_targets;
ALTER TABLE mission_templates ADD CONSTRAINT chk_mission_templates_clan_fixed_targets CHECK (
    pool <> 'clan'
    OR event_targets IS NOT NULL
    OR type NOT IN ('STREAK_SUM_N', 'SNIPE_RIVAL_ANY_MAP', 'AP_GAIN_OVERALL', 'PB_RANKED_BEFORE_N',
                 'CAMPAIGN_COMPLETE_N', 'MISSIONS_COMPLETE_N', 'DISTINCT_MAPS_N', 'SNIPE_CLANMATE_ANY_MAP')
);

UPDATE mission_templates
SET event_targets = jsonb_set(event_targets, '{count}', '10'), updated_at = NOW()
WHERE code = 'clan_missions_pooled';

UPDATE mission_templates
SET name = 'Clan maps', updated_at = NOW()
WHERE code = 'clan_plays_pooled';

INSERT INTO mission_templates (code, name, description, type, pool, weight, xp_multiplier, fixed_xp,
                               band_easy, band_medium, band_hard, event_targets)
VALUES
    ('clan_playtime_pooled', 'Clan playtime', 'The clan plays ranked maps for {count} minutes this week, restarts and quits count too. You need plugin v1.2.3 or newer.',
     'PLAYTIME_IN_WINDOW', 'clan', 100, 1.0, 150, 0.92, 1.00, 1.08,
     '{"count": 7200}'),
    ('clan_stale_pbs', 'Back to the oldies', 'The clan gets {count} PBs on maps you haven''t PB''d in {days} days, new maps count too.',
     'STALE_PB_N', 'clan', 100, 1.0, 150, 0.92, 1.00, 1.08,
     '{"count": 10, "days": 60, "requirePb": true}'),
    ('clan_distinct_maps', 'Map tour', 'The clan sets scores on {count} different maps that nobody in it has played in {days} days.',
     'DISTINCT_MAPS_N', 'clan', 100, 1.0, 150, 0.92, 1.00, 1.08,
     '{"count": 12, "days": 14}'),
    ('clan_snipes_true', 'True Acc infighting', 'Pass each other on True Acc maps this week, every PB that goes over a clanmate counts.',
     'SNIPE_CLANMATE_ANY_MAP', 'clan', 35, 1.0, 150, 0.92, 1.00, 1.08,
     '{"count": 1, "categoryId": "b0000000-0000-0000-0000-000000000001"}'),
    ('clan_snipes_standard', 'Standard Acc infighting', 'Pass each other on Standard Acc maps this week, every PB that goes over a clanmate counts.',
     'SNIPE_CLANMATE_ANY_MAP', 'clan', 35, 1.0, 150, 0.92, 1.00, 1.08,
     '{"count": 3, "categoryId": "b0000000-0000-0000-0000-000000000002"}'),
    ('clan_snipes_tech', 'Tech Acc infighting', 'Pass each other on Tech Acc maps this week, every PB that goes over a clanmate counts.',
     'SNIPE_CLANMATE_ANY_MAP', 'clan', 35, 1.0, 150, 0.92, 1.00, 1.08,
     '{"count": 2, "categoryId": "b0000000-0000-0000-0000-000000000003"}');
