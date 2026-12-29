UPDATE mission_templates
SET target_count_max = CASE code WHEN 'daily_playtime' THEN 35 ELSE 12 END, updated_at = NOW()
WHERE code IN ('daily_no_pause', 'daily_play_n', 'daily_play_n_any', 'daily_no_restart', 'daily_cuts_115', 'daily_playtime');

UPDATE user_missions m
SET target_count = LEAST(m.target_count, CASE m.band WHEN 'easy' THEN 3 WHEN 'medium' THEN 5
                                                     WHEN 'hard' THEN 8 ELSE 12 END)
FROM mission_templates t
WHERE t.id = m.template_id AND t.code IN ('daily_no_pause', 'daily_play_n', 'daily_play_n_any', 'daily_no_restart')
  AND m.status = 'active';

UPDATE user_missions m
SET target_count = LEAST(m.target_count, 60 * CASE m.band WHEN 'easy' THEN 10 WHEN 'medium' THEN 15
                                                          WHEN 'hard' THEN 25 ELSE 35 END)
FROM mission_templates t
WHERE t.id = m.template_id AND t.code = 'daily_playtime' AND m.status = 'active';

WITH usual AS (
    SELECT m.id,
           CASE m.band WHEN 'easy' THEN 0.5 WHEN 'medium' THEN 0.8 WHEN 'hard' THEN 1.3 ELSE 2 END AS share,
           CAST(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY c.completed) AS numeric) AS plays
    FROM user_missions m
    JOIN mission_templates t ON t.id = m.template_id AND t.code = 'daily_cuts_115'
    CROSS JOIN LATERAL (
        SELECT COUNT(*) AS completed
        FROM plays p
        JOIN map_difficulties d ON d.id = p.map_difficulty_id AND d.status = 'ranked' AND d.active = true
        WHERE p.user_id = m.user_id
          AND p.end_type = 'completed'
          AND p.ended_at > m.expires_at - INTERVAL '31 days'
          AND p.ended_at <= m.expires_at - INTERVAL '1 day'
        GROUP BY FLOOR(EXTRACT(EPOCH FROM m.expires_at - INTERVAL '1 day' - p.ended_at) / 86400)
    ) c
    WHERE m.status = 'active'
    GROUP BY m.id, m.band
    HAVING COUNT(*) >= 2
)
UPDATE user_missions m
SET target_count = GREATEST(10, ROUND(m.target_count * ROUND(6 * u.share) / ROUND(LEAST(u.plays, 20) * u.share), -1))
FROM usual u
WHERE u.id = m.id AND u.plays > 6;

WITH ranked AS (
    SELECT m.id, m.band AS old_band, t.band_easy, t.band_medium, t.band_hard,
           (SELECT AVG(CASE WHEN o.ap < pb.ap THEN 1.0 ELSE 0.0 END)
            FROM scores o
            JOIN map_difficulties d ON d.id = o.map_difficulty_id
            WHERE o.user_id = m.user_id AND o.active = true AND d.category_id = m.category_id) AS beaten
    FROM user_missions m
    JOIN mission_templates t ON t.id = m.template_id
        AND t.code IN ('weekly_popular_map', 'weekly_least_played_map', 'daily_pb_specific')
    JOIN scores pb ON pb.user_id = m.user_id AND pb.map_difficulty_id = m.target_map_difficulty_id
        AND pb.active = true
    WHERE m.status = 'active'
), banded AS (
    SELECT r.*, CASE WHEN beaten >= 0.9 THEN 'extreme' WHEN beaten >= 0.8 THEN 'hard'
                     WHEN beaten >= 0.4 THEN 'medium' ELSE 'easy' END AS new_band
    FROM ranked r
)
UPDATE user_missions m
SET band = b.new_band,
    xp_reward = ROUND(m.xp_reward
        * CASE b.new_band WHEN 'easy' THEN b.band_easy WHEN 'medium' THEN b.band_medium
                          WHEN 'hard' THEN b.band_hard ELSE b.band_hard * 1.35 END
        / CASE b.old_band WHEN 'easy' THEN b.band_easy WHEN 'medium' THEN b.band_medium
                          WHEN 'hard' THEN b.band_hard ELSE b.band_hard * 1.35 END)
FROM banded b
WHERE b.id = m.id AND b.new_band <> b.old_band;
