UPDATE mission_templates
SET description = 'Set a PB that gets you into the top {rank} on {count} {category} map{s}, being in it already doesn''t count.',
    updated_at = NOW()
WHERE code = 'weekly_new_top_play';
