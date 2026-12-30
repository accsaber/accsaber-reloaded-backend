UPDATE user_missions
SET note_target = jsonb_set(note_target, '{pattern}', '"CROSSOVER"')
WHERE note_target ->> 'pattern' = 'LANE_CHANGE';
