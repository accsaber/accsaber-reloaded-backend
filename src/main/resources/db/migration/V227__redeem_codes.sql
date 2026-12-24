CREATE TABLE redeem_codes (
    id         UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    code       TEXT        NOT NULL CONSTRAINT unique_redeem_code UNIQUE,
    active     BOOLEAN     NOT NULL DEFAULT TRUE,
    starts_at  TIMESTAMPTZ,
    ends_at    TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE TABLE redeem_code_items (
    redeem_code_id UUID    NOT NULL REFERENCES redeem_codes(id),
    item_id        UUID    NOT NULL REFERENCES items(id),
    quantity       INTEGER NOT NULL CHECK (quantity > 0),
    PRIMARY KEY (redeem_code_id, item_id)
);

CREATE TABLE redeem_code_redemptions (
    user_id        BIGINT      NOT NULL REFERENCES users(id),
    redeem_code_id UUID        NOT NULL REFERENCES redeem_codes(id),
    redeemed_at    TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, redeem_code_id)
);

CREATE INDEX idx_redeem_code_redemptions_code ON redeem_code_redemptions (redeem_code_id, redeemed_at DESC);

ALTER TABLE user_item_links DROP CONSTRAINT user_item_links_source_check;
ALTER TABLE user_item_links ADD CONSTRAINT user_item_links_source_check
    CHECK (source IN ('milestone', 'milestone_set', 'campaign_milestone', 'campaign_difficulty',
                      'campaign_completion', 'level', 'mission', 'event', 'welcome', 'trade',
                      'manual', 'system', 'crate_drop', 'supporter_tier', 'market', 'clan_war', 'clan_season',
                      'redeem_code'));
