CREATE TABLE chat_relays (
    id             UUID         PRIMARY KEY DEFAULT gen_random_uuid(),
    application_id UUID         NOT NULL,
    clan_id        UUID,
    campaign_id    UUID,
    enabled_by     BIGINT       NOT NULL,
    external_id    VARCHAR(64)  NOT NULL,
    label          VARCHAR(100) NOT NULL,
    created_at     TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CONSTRAINT fk_chat_relays_applications FOREIGN KEY (application_id) REFERENCES applications (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_relays_clans FOREIGN KEY (clan_id) REFERENCES clans (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_relays_campaigns FOREIGN KEY (campaign_id) REFERENCES campaigns (id) ON DELETE CASCADE,
    CONSTRAINT fk_chat_relays_users FOREIGN KEY (enabled_by) REFERENCES users (id),
    CONSTRAINT chk_chat_relays_channel CHECK (num_nonnulls(clan_id, campaign_id) = 1),
    CONSTRAINT unique_chat_relay_destination UNIQUE (application_id, external_id)
);

CREATE INDEX idx_chat_relays_clan ON chat_relays (clan_id) WHERE clan_id IS NOT NULL;
CREATE INDEX idx_chat_relays_campaign ON chat_relays (campaign_id) WHERE campaign_id IS NOT NULL;
