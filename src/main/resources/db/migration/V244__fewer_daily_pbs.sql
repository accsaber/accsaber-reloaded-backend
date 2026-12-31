UPDATE mission_templates
SET target_count_max = 5, updated_at = NOW()
WHERE code = 'daily_set_scores';

UPDATE user_missions m
SET target_count = LEAST(m.target_count, CASE m.band WHEN 'easy' THEN 1 WHEN 'medium' THEN 2
                                                     WHEN 'hard' THEN 3 ELSE 5 END)
FROM mission_templates t
WHERE t.id = m.template_id AND t.code = 'daily_set_scores' AND m.status = 'active';
