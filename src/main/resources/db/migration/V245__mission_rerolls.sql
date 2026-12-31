ALTER TABLE user_missions DROP CONSTRAINT chk_user_missions_status;
ALTER TABLE user_missions ADD CONSTRAINT chk_user_missions_status
    CHECK (status IN ('active', 'completed', 'expired', 'voided', 'rerolled'));

CREATE INDEX idx_user_missions_rerolled
    ON user_missions(user_id, assigned_at) WHERE status = 'rerolled';
