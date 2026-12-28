ALTER TABLE user_missions ADD COLUMN target_days INTEGER;

UPDATE user_missions m
SET target_days = CAST(t.event_targets ->> 'days' AS integer)
FROM mission_templates t
WHERE t.id = m.template_id AND t.code IN ('daily_stale_pb', 'weekly_stale_pb');

UPDATE mission_templates
SET description = 'Get {count} score{s} of {threshold}+ AP on {category} maps where your PB is {days}+ days old.',
    event_targets = JSONB_SET(event_targets, '{days}', '14'), updated_at = NOW()
WHERE code IN ('daily_stale_pb', 'weekly_stale_pb');

WITH best AS (
    SELECT m.id, m.band, s.ap, s.time_set,
           ROW_NUMBER() OVER (PARTITION BY m.id ORDER BY s.time_set) AS nth_oldest
    FROM user_missions m
    JOIN mission_templates t ON t.id = m.template_id AND t.code IN ('daily_stale_pb', 'weekly_stale_pb')
    CROSS JOIN LATERAL (
        SELECT s.ap, s.time_set
        FROM scores s
        JOIN map_difficulties d ON d.id = s.map_difficulty_id AND d.category_id = m.category_id
        WHERE s.user_id = m.user_id AND s.active = true AND s.time_set IS NOT NULL
        ORDER BY s.ap DESC
        LIMIT 100
    ) s
    WHERE m.status = 'active'
), limits AS (
    SELECT id, GREATEST(14, FLOOR(EXTRACT(EPOCH FROM NOW() - MAX(time_set)) / 86400)) AS days
    FROM best
    WHERE nth_oldest <= 30
    GROUP BY id
), stale AS (
    SELECT b.id, b.band, b.ap, l.days,
           ROW_NUMBER() OVER (PARTITION BY b.id ORDER BY b.ap DESC) - 1 AS place,
           COUNT(*) OVER (PARTITION BY b.id) AS maps
    FROM best b
    JOIN limits l ON l.id = b.id AND b.time_set <= NOW() - l.days * INTERVAL '1 day'
)
UPDATE user_missions m
SET target_days = s.days, target_threshold_ap = FLOOR(s.ap), target_count = LEAST(m.target_count, s.place + 1)
FROM stale s
WHERE s.id = m.id AND s.maps >= 5
  AND s.place = LEAST(s.maps - 1, ROUND(s.maps * CASE s.band WHEN 'easy' THEN 0.8 WHEN 'medium' THEN 0.6
                                                            WHEN 'hard' THEN 0.4 ELSE 0.2 END));
