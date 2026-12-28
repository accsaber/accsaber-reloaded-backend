UPDATE mission_templates
SET target_count_max = CASE code WHEN 'weekly_playtime' THEN 95 ELSE 30 END, updated_at = NOW()
WHERE code IN ('weekly_play_n', 'weekly_cuts_115', 'weekly_playtime');

UPDATE user_missions m
SET target_count = LEAST(m.target_count, CASE m.band WHEN 'easy' THEN 8 WHEN 'medium' THEN 12
                                                     WHEN 'hard' THEN 20 ELSE 30 END)
FROM mission_templates t
WHERE t.id = m.template_id AND t.code = 'weekly_play_n' AND m.status = 'active';

UPDATE user_missions m
SET target_count = LEAST(m.target_count, 60 * CASE m.band WHEN 'easy' THEN 25 WHEN 'medium' THEN 40
                                                          WHEN 'hard' THEN 60 ELSE 95 END)
FROM mission_templates t
WHERE t.id = m.template_id AND t.code = 'weekly_playtime' AND m.status = 'active';

WITH usual AS (
    SELECT m.id,
           CASE m.band WHEN 'easy' THEN 0.5 WHEN 'medium' THEN 0.8 WHEN 'hard' THEN 1.3 ELSE 2 END AS share,
           CAST(PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY c.completed) AS numeric) AS plays
    FROM user_missions m
    JOIN mission_templates t ON t.id = m.template_id AND t.code = 'weekly_cuts_115'
    CROSS JOIN LATERAL (
        SELECT COUNT(*) AS completed
        FROM plays p
        JOIN map_difficulties d ON d.id = p.map_difficulty_id AND d.status = 'ranked' AND d.active = true
        WHERE p.user_id = m.user_id
          AND p.end_type = 'completed'
          AND p.ended_at > m.expires_at - INTERVAL '35 days'
          AND p.ended_at <= m.expires_at - INTERVAL '7 days'
          AND d.category_id = m.category_id
        GROUP BY FLOOR(EXTRACT(EPOCH FROM m.expires_at - INTERVAL '7 days' - p.ended_at) / 604800)
    ) c
    WHERE m.status = 'active'
    GROUP BY m.id, m.band
    HAVING COUNT(*) >= 2
)
UPDATE user_missions m
SET target_count = ROUND(m.target_count * ROUND(15 * u.share) / ROUND(LEAST(u.plays, 17.5) * u.share), -1)
FROM usual u
WHERE u.id = m.id AND u.plays > 15;

WITH usual AS (
    SELECT m.id,
           PERCENTILE_DISC(CASE m.band WHEN 'easy' THEN 0.75 WHEN 'medium' THEN 0.55
                                       WHEN 'hard' THEN 0.30 ELSE 0.05 END) WITHIN GROUP (ORDER BY s.rank) AS rank
    FROM user_missions m
    JOIN mission_templates t ON t.id = m.template_id AND t.type = 'NEW_TOP_PLAY_N'
    JOIN scores s ON s.user_id = m.user_id AND s.active = true
        AND COALESCE(s.time_set, s.created_at) < m.assigned_at
    JOIN map_difficulties d ON d.id = s.map_difficulty_id AND d.category_id = m.category_id
    WHERE m.status = 'active' AND m.target_rank = 500
    GROUP BY m.id, m.band
)
UPDATE user_missions m
SET target_rank = LEAST(500, CASE WHEN u.rank <= 10 THEN u.rank
                                  WHEN u.rank <= 100 THEN CEIL(u.rank / 5.0) * 5
                                  ELSE CEIL(u.rank / 25.0) * 25 END)
FROM usual u
WHERE u.id = m.id;
