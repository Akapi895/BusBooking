-- Index the two disjoint priority groups in due order.
CREATE INDEX idx_notification_jobs_claim_codes
    ON notification_jobs (next_attempt_at, id)
    WHERE finished_at IS NULL AND failed_at IS NULL AND kind IN ('VERIFY_EMAIL', 'PASSWORD_RESET');

CREATE INDEX idx_notification_jobs_claim_other
    ON notification_jobs (next_attempt_at, id)
    WHERE finished_at IS NULL AND failed_at IS NULL AND kind NOT IN ('VERIFY_EMAIL', 'PASSWORD_RESET');

DROP INDEX idx_notification_jobs_due;
