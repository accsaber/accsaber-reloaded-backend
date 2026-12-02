CREATE TABLE applications (
    id            UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id      BIGINT      NOT NULL,
    name          VARCHAR(64) NOT NULL,
    description   TEXT,
    secret_hash   VARCHAR(64),
    redirect_uris JSONB       NOT NULL DEFAULT '[]'::jsonb,
    scopes        JSONB       NOT NULL DEFAULT '[]'::jsonb,
    active        BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_applications_users FOREIGN KEY (owner_id) REFERENCES users (id)
);

CREATE UNIQUE INDEX unique_active_application_name
    ON applications (search_normalize(name))
    WHERE active = TRUE;

CREATE INDEX idx_applications_owner ON applications (owner_id);

CREATE TABLE application_grants (
    application_id UUID        NOT NULL,
    user_id        BIGINT      NOT NULL,
    scopes         JSONB       NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    PRIMARY KEY (application_id, user_id),
    CONSTRAINT fk_application_grants_applications FOREIGN KEY (application_id) REFERENCES applications (id) ON DELETE CASCADE,
    CONSTRAINT fk_application_grants_users FOREIGN KEY (user_id) REFERENCES users (id) ON DELETE CASCADE
);

CREATE INDEX idx_application_grants_user ON application_grants (user_id);

CREATE TABLE application_sessions (
    id                       UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    application_id           UUID        NOT NULL,
    user_id                  BIGINT      NOT NULL,
    refresh_token_hash       VARCHAR(64) NOT NULL,
    refresh_token_expires_at TIMESTAMPTZ NOT NULL,
    created_at               TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    last_used_at             TIMESTAMPTZ NOT NULL DEFAULT NOW(),

    CONSTRAINT fk_application_sessions_application_grants FOREIGN KEY (application_id, user_id)
        REFERENCES application_grants (application_id, user_id) ON UPDATE CASCADE ON DELETE CASCADE,
    CONSTRAINT unique_application_sessions_refresh_token UNIQUE (refresh_token_hash)
);

CREATE INDEX idx_application_sessions_grant ON application_sessions (application_id, user_id);
