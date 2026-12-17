UPDATE milestones
SET progress_model = 'LINEAR', progress_curve_id = NULL, updated_at = NOW()
WHERE progress_curve_id = 'acc00000-0000-0000-0000-000000000020';

DELETE FROM curve_points WHERE curve_id = 'acc00000-0000-0000-0000-000000000020';
DELETE FROM curves WHERE id = 'acc00000-0000-0000-0000-000000000020';

ALTER TABLE milestones
    ALTER COLUMN query_spec SET NOT NULL,
    ALTER COLUMN target_value SET NOT NULL;
