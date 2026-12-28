UPDATE mission_templates t
SET description = n.description, updated_at = NOW()
FROM (VALUES ('weekly_new_top_play', 'Set a score that makes it into your top {count} in {category}.'),
             ('daily_near_pb', 'Get {acc} or more on {map} again.'),
             ('daily_half_pb', 'Do better than your PB on the {half} of {map}.'),
             ('daily_note_group', 'On {map}, average {average} on {pattern}.'),
             ('weekly_trailing_pb', 'Be behind your PB at halftime on {map} and still beat it.')) AS n(code, description)
WHERE t.code = n.code;

UPDATE mission_templates
SET description = 'Hit a {streak}-note 115 streak on {count} {category} map{s}.',
    target_count_min = 1, target_count_max = 5, updated_at = NOW()
WHERE code = 'weekly_streak_n_in_category';

UPDATE mission_templates
SET description = 'Set {count} new score{s} this week.',
    target_count_min = 1, target_count_max = 60, updated_at = NOW()
WHERE code = 'clan_scores_each';

UPDATE user_missions
SET note_target = (note_target - 'group') || CASE note_target ->> 'group'
    WHEN 'outer_lanes' THEN '{"pattern": "OUTER_LANE"}'::jsonb
    WHEN 'sideways' THEN '{"pattern": "SIDEWAYS"}'::jsonb
    ELSE '{}'::jsonb
END
WHERE note_target ->> 'group' IS NOT NULL;
