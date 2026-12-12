-- Old versions kept password-only sessions valid after TOTP enrollment.
-- Require a fresh login before using administrative privileges on the new version.
UPDATE users SET token_version = token_version + 1
WHERE role_id = (SELECT id FROM roles WHERE name = 'ADMIN');

DELETE FROM refresh_tokens
WHERE user_id IN (SELECT u.id FROM users u JOIN roles r ON r.id = u.role_id WHERE r.name = 'ADMIN');

-- Keep the session invalidation atomic even while a previous backend instance is still serving traffic.
CREATE FUNCTION invalidate_session_on_totp_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF (NEW.totp_enabled IS DISTINCT FROM OLD.totp_enabled
            OR NEW.totp_secret_encrypted IS DISTINCT FROM OLD.totp_secret_encrypted)
            AND NEW.token_version = OLD.token_version THEN
        NEW.token_version := OLD.token_version + 1;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_users_revoke_totp_session
BEFORE UPDATE OF totp_enabled, totp_secret_encrypted ON users
FOR EACH ROW EXECUTE FUNCTION invalidate_session_on_totp_change();
