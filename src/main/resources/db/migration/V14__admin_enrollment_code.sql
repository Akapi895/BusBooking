-- One-time code that an ADMIN needs for the first 2FA enrolment, so a stolen password or mailbox is not enough to
-- bind an authenticator. deploy/admin-account.sql issues it and stores only its SHA-256.
-- The application role gets no UPDATE on these columns (see V11): it can check a code but never set one.

ALTER TABLE users
    ADD COLUMN totp_setup_code_hash VARCHAR(64),
    ADD COLUMN totp_setup_code_expires_at TIMESTAMPTZ,
    ADD CONSTRAINT ck_users_totp_setup_code_pair CHECK (
        (totp_setup_code_hash IS NULL) = (totp_setup_code_expires_at IS NULL)
    );

-- The code is spent when the factor becomes active.
CREATE FUNCTION spend_totp_setup_code() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    NEW.totp_setup_code_hash := NULL;
    NEW.totp_setup_code_expires_at := NULL;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_users_spend_totp_setup_code
    BEFORE UPDATE OF totp_enabled ON users
    FOR EACH ROW WHEN (NEW.totp_enabled AND NOT OLD.totp_enabled)
    EXECUTE FUNCTION spend_totp_setup_code();
