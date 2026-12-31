UPDATE user_missions
SET note_target = jsonb_set(note_target, '{pattern}', '"HORIZONTAL"')
WHERE note_target ->> 'pattern' = 'SIDEWAYS';
