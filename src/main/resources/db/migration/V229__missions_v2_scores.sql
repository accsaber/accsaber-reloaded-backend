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
    'SNIPE_PLAYER_N_MAPS', 'NEW_TOP_PLAY_N', 'PB_ACC_GAIN'
));

ALTER TABLE mission_templates DROP CONSTRAINT chk_mission_templates_fixed_target_types;
ALTER TABLE mission_templates ADD CONSTRAINT chk_mission_templates_fixed_target_types CHECK (
    type NOT IN ('STREAK_SUM_N', 'SNIPE_RIVAL_ANY_MAP', 'AP_GAIN_OVERALL',
                 'PB_RANKED_BEFORE_N', 'CAMPAIGN_COMPLETE_N', 'MISSIONS_COMPLETE_N')
    OR pool IN ('event', 'community', 'clan')
);

ALTER TABLE mission_templates DROP CONSTRAINT chk_mission_templates_clan_fixed_targets;
ALTER TABLE mission_templates ADD CONSTRAINT chk_mission_templates_clan_fixed_targets CHECK (
    pool <> 'clan'
    OR event_targets IS NOT NULL
    OR type NOT IN ('STREAK_SUM_N', 'SNIPE_RIVAL_ANY_MAP', 'AP_GAIN_OVERALL',
                    'PB_RANKED_BEFORE_N', 'CAMPAIGN_COMPLETE_N', 'MISSIONS_COMPLETE_N')
);

UPDATE mission_templates
SET active = false, updated_at = NOW()
WHERE code IN ('daily_pb_above', 'weekly_pb_above');

UPDATE mission_templates t
SET target_count_min = n.min, target_count_max = n.max, updated_at = NOW()
FROM (VALUES ('daily_set_scores', 1, 20),
             ('daily_play_n', 2, 40),
             ('daily_play_n_any', 2, 40),
             ('weekly_play_n', 3, 100)) AS n(code, min, max)
WHERE t.code = n.code;

UPDATE mission_templates
SET description = 'Set {count} new score{s}.', updated_at = NOW()
WHERE code = 'daily_set_scores';

UPDATE mission_templates t
SET weight = n.weight, xp_multiplier = n.xp, updated_at = NOW()
FROM (VALUES ('daily_acc_on_map', 15, 1.60),
             ('daily_ap_on_map', 15, 1.60),
             ('daily_pb_specific', 13, 1.60),
             ('daily_snipe', 11, 1.45),
             ('daily_streak_on_map', 11, 1.60),
             ('daily_comeback', 11, 1.60)) AS n(code, weight, xp)
WHERE t.code = n.code;

UPDATE mission_templates
SET xp_multiplier = 1.45, updated_at = NOW()
WHERE code = 'weekly_ap_on_map';

INSERT INTO mission_templates (code, name, description, type, pool, weight, guaranteed_doable, xp_curve_id,
                               xp_multiplier, band_easy, band_medium, band_hard, target_count_min, target_count_max,
                               event_targets)
VALUES
    ('daily_stale_pb', 'Dust It Off',
     'Get {count} score{s} of {threshold}+ AP on {category} maps you haven''t PB''d in {days} days, new maps count too.',
     'STALE_PB_N', 'daily', 60, false, 'acc00000-0000-0000-0000-000000000010',
     1.20, 0.90, 1.00, 1.15, 1, 10, '{"days": 30}'),
    ('daily_near_pb', 'Still Got It',
     'Get close to your PB on {map}, {acc} or more counts.',
     'NEAR_PB_ON_MAP', 'daily', 10, false, 'acc00000-0000-0000-0000-000000000010',
     1.60, 0.92, 1.00, 1.08, NULL, NULL, '{"days": 14}'),
    ('daily_no_pause', 'No Breaks',
     'Complete {count} maps without pausing.',
     'NO_PAUSE_N', 'daily', 40, true, 'acc00000-0000-0000-0000-000000000010',
     1.00, 0.92, 1.00, 1.08, 2, 40, '{"requirePass": true}'),
    ('daily_batch_play', 'Fresh Batch',
     'Complete {count} map{s} from the latest batch.',
     'BATCH_PLAY_N', 'daily', 30, false, 'acc00000-0000-0000-0000-000000000010',
     1.00, 0.92, 1.00, 1.08, 1, 5, '{"requirePass": true}'),
    ('daily_take_back', 'Take It Back',
     '{player} passed you on {map} this week, take it back!',
     'SNIPE_PLAYER_ON_MAP', 'daily', 6, false, 'acc00000-0000-0000-0000-000000000010',
     1.45, 0.90, 1.05, 1.20, NULL, NULL, '{"days": 7}'),
    ('daily_pass_clanmate', 'Friendly Fire',
     'Pass your clanmate {player} on {count} {category} map{s}.',
     'SNIPE_PLAYER_N_MAPS', 'daily', 10, false, 'acc00000-0000-0000-0000-000000000010',
     1.20, 0.90, 1.05, 1.20, NULL, NULL, '{"clanmate": true}'),
    ('weekly_stale_pb', 'Back Catalog',
     'Get {count} score{s} of {threshold}+ AP on {category} maps you haven''t PB''d in {days} days, new maps count too.',
     'STALE_PB_N', 'weekly', 80, false, 'acc00000-0000-0000-0000-000000000011',
     1.20, 0.95, 1.05, 1.20, 1, 30, '{"days": 60}'),
    ('weekly_pass_player', 'Catching Up',
     'Pass {player} on {count} {category} map{s}.',
     'SNIPE_PLAYER_N_MAPS', 'weekly', 80, false, 'acc00000-0000-0000-0000-000000000011',
     1.25, 0.95, 1.10, 1.25, NULL, NULL, NULL),
    ('weekly_new_top_play', 'New Heights',
     'Get a new top {count} play in {category}, {threshold}+ AP gets you there.',
     'NEW_TOP_PLAY_N', 'weekly', 80, false, 'acc00000-0000-0000-0000-000000000011',
     1.20, 0.95, 1.05, 1.20, NULL, NULL, NULL),
    ('weekly_pb_acc_gain', 'Clean It Up',
     'Improve a {category} PB by {acc} accuracy.',
     'PB_ACC_GAIN', 'weekly', 80, false, 'acc00000-0000-0000-0000-000000000011',
     1.15, 0.92, 1.05, 1.15, NULL, NULL, NULL);
