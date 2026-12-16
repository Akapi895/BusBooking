-- At most one registration notice per address and day (security plan P2, IAM-08). The check looks for a recent job
-- with the same key whether or not it was delivered; idx_notification_jobs_supersede covers unfinished jobs only.

CREATE INDEX idx_notification_jobs_key_created
    ON notification_jobs (supersede_key, created_at) WHERE supersede_key IS NOT NULL;
