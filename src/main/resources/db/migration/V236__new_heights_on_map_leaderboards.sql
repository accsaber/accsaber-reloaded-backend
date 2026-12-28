ALTER TABLE user_missions ADD COLUMN target_rank INTEGER;

UPDATE mission_templates
SET description = 'Get a new top {rank} score on {count} {category} map{s}.', updated_at = NOW()
WHERE code = 'weekly_new_top_play';

UPDATE user_missions m
SET target_rank = CASE m.status WHEN 'active' THEN 500 ELSE m.target_count END,
    target_count = 1, target_threshold_ap = NULL
FROM mission_templates t
WHERE t.id = m.template_id AND t.type = 'NEW_TOP_PLAY_N';

WITH played AS (
    SELECT m.id, m.band,
           FLOOR(EXTRACT(EPOCH FROM m.assigned_at - COALESCE(s.time_set, s.created_at)) / 604800) AS week,
           CASE WHEN COALESCE(s.supersedes_reason, '') NOT IN ('Worse score', 'Partial attempt')
                 AND (previous.id IS NULL OR s.score > previous.score)
                THEN s.rank_when_set END AS rank,
           previous.rank AS previous_rank
    FROM user_missions m
    JOIN mission_templates t ON t.id = m.template_id AND t.type = 'NEW_TOP_PLAY_N'
    JOIN scores s ON s.user_id = m.user_id
        AND COALESCE(s.time_set, s.created_at) >= m.assigned_at - INTERVAL '84 days'
        AND COALESCE(s.time_set, s.created_at) < m.assigned_at
        AND s.supersedes_reason IS DISTINCT FROM 'Campaign attempt'
    JOIN map_difficulties d ON d.id = s.map_difficulty_id AND d.category_id = m.category_id
    LEFT JOIN scores previous ON previous.id = s.supersedes_id
    WHERE m.status = 'active'
), tops AS (
    SELECT GENERATE_SERIES(1, 10) AS top
    UNION ALL SELECT GENERATE_SERIES(15, 100, 5)
    UNION ALL SELECT GENERATE_SERIES(125, 500, 25)
), weekly AS (
    SELECT id, band, week, top,
           COUNT(*) FILTER (WHERE rank <= top AND (previous_rank IS NULL OR previous_rank > top)) AS maps
    FROM played CROSS JOIN tops
    GROUP BY id, band, week, top
), usual AS (
    SELECT id, top,
           PERCENTILE_DISC(CASE band WHEN 'easy' THEN 0.75 WHEN 'medium' THEN 0.55
                                     WHEN 'hard' THEN 0.30 ELSE 0.05 END)
               WITHIN GROUP (ORDER BY maps DESC) AS maps
    FROM weekly
    GROUP BY id, band, top
)
UPDATE user_missions m
SET target_rank = best.top, target_count = best.maps
FROM (SELECT DISTINCT ON (id) id, top, maps FROM usual WHERE maps > 0 ORDER BY id, top) best
WHERE best.id = m.id;
