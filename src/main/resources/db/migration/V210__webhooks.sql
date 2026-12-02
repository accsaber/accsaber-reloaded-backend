CREATE TABLE webhook_subscriptions (
    id             UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    application_id UUID        NOT NULL,
    user_id        BIGINT,
    url            TEXT        NOT NULL,
    format         VARCHAR(16) NOT NULL DEFAULT 'json',
    events         JSONB       NOT NULL,
    target_type    VARCHAR(16),
    target_id      VARCHAR(64),
    active         BOOLEAN     NOT NULL DEFAULT TRUE,
    failure_streak INT         NOT NULL DEFAULT 0,
    created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_webhook_subscriptions_applications FOREIGN KEY (application_id)
        REFERENCES applications (id) ON DELETE CASCADE,
    CONSTRAINT fk_webhook_subscriptions_application_grants FOREIGN KEY (application_id, user_id)
        REFERENCES application_grants (application_id, user_id) ON UPDATE CASCADE ON DELETE CASCADE,
    CONSTRAINT webhook_subscriptions_target_pair CHECK ((target_type IS NULL) = (target_id IS NULL))
);

CREATE INDEX idx_webhook_subscriptions_application ON webhook_subscriptions (application_id);
CREATE INDEX idx_webhook_subscriptions_grant ON webhook_subscriptions (application_id, user_id)
    WHERE user_id IS NOT NULL;

CREATE TABLE webhook_deliveries (
    id              UUID        PRIMARY KEY DEFAULT gen_random_uuid(),
    subscription_id UUID        NOT NULL,
    event_type      VARCHAR(48) NOT NULL,
    payload         JSONB       NOT NULL,
    attempts        INT         NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ,
    delivered_at    TIMESTAMPTZ,
    last_status     INT,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_webhook_deliveries_webhook_subscriptions FOREIGN KEY (subscription_id)
        REFERENCES webhook_subscriptions (id) ON DELETE CASCADE
);

CREATE INDEX idx_webhook_deliveries_due ON webhook_deliveries (next_attempt_at)
    WHERE next_attempt_at IS NOT NULL;
CREATE INDEX idx_webhook_deliveries_subscription ON webhook_deliveries (subscription_id, created_at DESC);
