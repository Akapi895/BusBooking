-- Security alert emails (password changed or reset, 2FA set up or locked).

ALTER TABLE notification_jobs DROP CONSTRAINT ck_notification_jobs_kind;
ALTER TABLE notification_jobs ADD CONSTRAINT ck_notification_jobs_kind
    CHECK (kind IN ('VERIFY_EMAIL', 'PASSWORD_RESET', 'REGISTRATION_NOTICE', 'TRIP_CANCELLED', 'SECURITY_ALERT'));
