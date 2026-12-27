UPDATE mission_templates
SET event_targets = jsonb_set(event_targets, '{maxXp}', '1000'), updated_at = NOW()
WHERE code = 'map_of_the_day';
