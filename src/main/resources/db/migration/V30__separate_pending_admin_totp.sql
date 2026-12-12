ALTER TABLE users
    ADD COLUMN totp_pending_secret_encrypted BYTEA,
    ADD COLUMN totp_pending_expires_at TIMESTAMPTZ,
    ADD CONSTRAINT ck_users_totp_pending_pair CHECK (
        (totp_pending_secret_encrypted IS NULL) = (totp_pending_expires_at IS NULL)
    );

-- Legacy unconfirmed enrollments must be started again. Preserve every enabled factor.
UPDATE users SET totp_secret_encrypted = NULL, totp_last_step = NULL WHERE NOT totp_enabled;
