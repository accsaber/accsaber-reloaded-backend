CREATE TABLE webhook_targets (
    subscription_id UUID        NOT NULL,
    target_type     VARCHAR(16) NOT NULL,
    target_id       VARCHAR(64) NOT NULL,
    PRIMARY KEY (subscription_id, target_type, target_id),
    CONSTRAINT fk_webhook_targets_webhook_subscriptions FOREIGN KEY (subscription_id)
        REFERENCES webhook_subscriptions (id) ON DELETE CASCADE
);

INSERT INTO webhook_targets (subscription_id, target_type, target_id)
SELECT id, target_type, target_id
FROM webhook_subscriptions
WHERE target_type IS NOT NULL;

ALTER TABLE webhook_subscriptions
    DROP COLUMN target_type,
    DROP COLUMN target_id;
