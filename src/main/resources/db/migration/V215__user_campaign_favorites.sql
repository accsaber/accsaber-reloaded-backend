CREATE TABLE user_campaign_favorites (
    user_id     BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    campaign_id UUID        NOT NULL REFERENCES campaigns(id) ON DELETE CASCADE,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, campaign_id)
);
