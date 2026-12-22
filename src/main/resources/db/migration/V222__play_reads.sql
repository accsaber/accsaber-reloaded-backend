CREATE INDEX idx_plays_user_difficulty ON plays (user_id, map_difficulty_id, ended_at DESC);

CREATE INDEX idx_plays_map_difficulty ON plays (map_difficulty_id) INCLUDE (ended_at, end_type, finished_time);

ALTER TABLE map_note_layouts ADD COLUMN tempo BYTEA;
