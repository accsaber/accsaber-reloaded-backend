UPDATE mission_templates
SET description = REPLACE(REPLACE(description, 'Pass ', 'Snipe '), ' passed ', ' sniped '), updated_at = NOW()
WHERE type IN ('SNIPE_PLAYER_N_MAPS', 'SNIPE_PLAYER_ON_MAP', 'SNIPE_CLANMATE_ANY_MAP', 'SNIPE_RIVAL_ANY_MAP');

UPDATE mission_templates t
SET description = n.description, updated_at = NOW()
FROM (VALUES ('weekly_worst_section', 'Hit nothing below {cut} on the hardest part of {map} (between {from} and {to}).'),
             ('weekly_trailing_pb', 'Be below your full PB at halftime on {map} and still beat it.')) AS n(code, description)
WHERE t.code = n.code;

UPDATE mission_templates
SET target_count_max = 120, updated_at = NOW()
WHERE code IN ('daily_playtime', 'weekly_playtime');

UPDATE mission_templates
SET target_count_max = 35, updated_at = NOW()
WHERE code IN ('weekly_play_n', 'weekly_cuts_115');

UPDATE mission_templates
SET weight = 40, updated_at = NOW()
WHERE code = 'daily_pass_clanmate';

UPDATE user_missions m
SET target_count = LEAST(m.target_count, 60 * CASE m.band WHEN 'easy' THEN 30 WHEN 'medium' THEN 50
                                                         WHEN 'hard' THEN 80 ELSE 120 END)
FROM mission_templates t
WHERE t.id = m.template_id AND t.code IN ('daily_playtime', 'weekly_playtime') AND m.status = 'active';

UPDATE user_missions m
SET target_count = LEAST(m.target_count, ROUND(t.target_count_max * CASE m.band WHEN 'easy' THEN 0.25
                             WHEN 'medium' THEN 0.40 WHEN 'hard' THEN 0.65 ELSE 1 END))
FROM mission_templates t
WHERE t.id = m.template_id AND t.type IN ('PLAY_N_MAPS', 'NO_PAUSE_N', 'BATCH_PLAY_N')
  AND t.pool IN ('daily', 'weekly') AND m.status = 'active';

WITH usual AS (
    SELECT m.id, t.target_count_max AS max, w.old_max,
           CASE m.band WHEN 'easy' THEN 0.5 WHEN 'medium' THEN 0.8 WHEN 'hard' THEN 1.3 ELSE 2 END AS share,
           CAST(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY c.completed) AS numeric) AS plays
    FROM user_missions m
    JOIN mission_templates t ON t.id = m.template_id AND t.type = 'CUTS_115_N'
    JOIN (VALUES ('daily', INTERVAL '24 hours', 30, 40), ('weekly', INTERVAL '168 hours', 4, 150))
        AS w(pool, cycle, cycles, old_max) ON w.pool = t.pool
    CROSS JOIN LATERAL (
        SELECT COUNT(*) AS completed
        FROM plays p
        JOIN map_difficulties d ON d.id = p.map_difficulty_id AND d.status = 'ranked' AND d.active = true
        WHERE p.user_id = m.user_id
          AND p.end_type = 'completed'
          AND p.ended_at > m.expires_at - w.cycle * (w.cycles + 1)
          AND p.ended_at <= m.expires_at - w.cycle
          AND (m.category_id IS NULL OR d.category_id = m.category_id)
        GROUP BY FLOOR(EXTRACT(EPOCH FROM m.expires_at - w.cycle - p.ended_at) / EXTRACT(EPOCH FROM w.cycle))
    ) c
    WHERE m.status = 'active'
    GROUP BY m.id, m.band, t.target_count_max, w.old_max
    HAVING COUNT(*) >= 2
)
UPDATE user_missions m
SET target_count = GREATEST(10, ROUND(m.target_count * ROUND(u.max * u.share / 2)
                                      / LEAST(ROUND(u.plays * u.share), u.old_max), -1))
FROM usual u
WHERE u.id = m.id AND ROUND(u.plays * u.share) > ROUND(u.max * u.share / 2);

UPDATE user_missions m
SET note_target = JSONB_SET(m.note_target, '{cut}', TO_JSONB(CAST(m.note_target ->> 'cut' AS integer) + 1))
FROM mission_templates t
WHERE t.id = m.template_id AND t.type = 'MIN_CUT_ON_MAP' AND m.status = 'active'
  AND CAST(m.note_target ->> 'cut' AS integer) BETWEEN 101 AND 109
  AND (t.event_targets ->> 'section' = 'whole' AND m.band <> 'hard'
       OR t.event_targets ->> 'section' = 'last' AND m.band IN ('hard', 'extreme'));

UPDATE user_missions m
SET target_acc = ROUND(CAST(s.score_no_mods AS numeric) / d.max_score, 4)
FROM mission_templates t, scores s, map_difficulties d
WHERE t.id = m.template_id AND t.type = 'TRAILING_PB_ON_MAP' AND m.status = 'active'
  AND s.user_id = m.user_id AND s.map_difficulty_id = m.target_map_difficulty_id AND s.active = true
  AND d.id = m.target_map_difficulty_id;

INSERT INTO mission_templates (code, name, description, type, pool, weight, guaranteed_doable, xp_curve_id,
                               xp_multiplier, band_easy, band_medium, band_hard, event_targets)
VALUES ('weekly_least_played_map', 'Nobody''s On It',
        'Set a new PB on {map}, the least played {category} map of the week.',
        'PB_SPECIFIC_MAP', 'weekly', 80, false, 'acc00000-0000-0000-0000-000000000011',
        1.45, 0.90, 1.05, 1.20, '{"popular": false}');
