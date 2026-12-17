CREATE TABLE map_note_layouts (
    map_difficulty_id UUID        PRIMARY KEY REFERENCES map_difficulties(id) ON DELETE CASCADE,
    notes             BYTEA       NOT NULL,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE plays (
    user_id           BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    ended_at          TIMESTAMPTZ NOT NULL,
    map_difficulty_id UUID        NOT NULL REFERENCES map_difficulties(id) ON DELETE CASCADE,
    end_type          VARCHAR(10) CHECK (end_type IN ('completed', 'failed', 'quit', 'restarted')),
    pauses            INTEGER,
    modifier_ids      UUID[]      NOT NULL,
    cuts              BYTEA       NOT NULL,
    bomb_hits         BYTEA       NOT NULL,
    wall_hits         BYTEA,
    PRIMARY KEY (user_id, ended_at)
);
