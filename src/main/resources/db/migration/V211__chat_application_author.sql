ALTER TABLE chat_messages
    ADD COLUMN application_id    UUID,
    ADD COLUMN sender_name       VARCHAR(32),
    ADD COLUMN sender_avatar_url TEXT,
    ADD COLUMN attachments       JSONB,
    ADD CONSTRAINT fk_chat_messages_applications FOREIGN KEY (application_id) REFERENCES applications (id),
    ADD CONSTRAINT chk_chat_messages_application_author CHECK (application_id IS NOT NULL
        OR (sender_name IS NULL AND sender_avatar_url IS NULL AND attachments IS NULL)),
    DROP CONSTRAINT chk_chat_messages_kind,
    ADD CONSTRAINT chk_chat_messages_kind CHECK (
        CASE WHEN event IS NULL THEN content IS NOT NULL
                  AND (user_id IS NOT NULL OR (application_id IS NOT NULL AND sender_name IS NOT NULL))
             ELSE content IS NULL AND clan_id IS NOT NULL END);
