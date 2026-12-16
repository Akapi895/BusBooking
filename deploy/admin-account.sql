\set ON_ERROR_STOP on
BEGIN;
SELECT set_config('busbooking.admin_action', :'action', true) AS action,
       set_config('busbooking.account_email', :'account_email', true) AS account_email,
       set_config('busbooking.change_ref', :'change_ref', true) AS change_ref
\gset
DO $admin_operation$
DECLARE
    operation text := current_setting('busbooking.admin_action');
    email_to_check text := lower(btrim(current_setting('busbooking.account_email')));
    change_ref text := current_setting('busbooking.change_ref');
    account users%ROWTYPE;
    admin_role_id bigint;
    user_role_id bigint;
    next_role_id bigint;
    event_action text;
BEGIN
    IF operation NOT IN ('grant', 'revoke', 'recover') THEN
        RAISE EXCEPTION 'Use grant, revoke or recover';
    END IF;
    IF change_ref !~ '^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$' THEN
        RAISE EXCEPTION 'Provide a change reference without personal information';
    END IF;

    SELECT id INTO STRICT admin_role_id FROM roles WHERE name = 'ADMIN';
    SELECT id INTO STRICT user_role_id FROM roles WHERE name = 'USER';
    SELECT * INTO account FROM users WHERE email = email_to_check FOR NO KEY UPDATE;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Account not found';
    END IF;

    CASE operation
        WHEN 'grant' THEN
            IF account.role_id <> user_role_id OR account.status <> 'ACTIVE' OR NOT account.email_verified THEN
                RAISE EXCEPTION 'Grant requires an active, verified USER account';
            END IF;
            next_role_id := admin_role_id;
            event_action := 'admin.role_granted';
        WHEN 'revoke' THEN
            IF account.role_id <> admin_role_id THEN
                RAISE EXCEPTION 'Revoke requires an ADMIN account';
            END IF;
            next_role_id := user_role_id;
            event_action := 'admin.role_revoked';
        WHEN 'recover' THEN
            IF account.role_id <> admin_role_id OR account.status <> 'ACTIVE' OR NOT account.email_verified
                    OR NOT account.totp_enabled THEN
                RAISE EXCEPTION 'Recovery requires an active, verified ADMIN account with 2FA';
            END IF;
            next_role_id := admin_role_id;
            event_action := 'admin.totp_recovered';
    END CASE;

    UPDATE users
       SET role_id = next_role_id, token_version = token_version + 1,
           totp_enabled = false, totp_secret_encrypted = NULL, totp_last_step = NULL,
           totp_pending_secret_encrypted = NULL, totp_pending_expires_at = NULL,
           totp_failed_attempts = 0, totp_locked_until = NULL
     WHERE id = account.id;
    DELETE FROM refresh_tokens WHERE user_id = account.id;

    -- This runs outside HTTP. Link the audit event to the operator's change record.
    INSERT INTO audit.audit_log (event_id, occurred_at, action, outcome, subject_type, subject_id, metadata)
    VALUES (gen_random_uuid(), now(), event_action, 'SUCCEEDED', 'user', account.id::text,
            jsonb_build_object('change_ref', change_ref, 'db_role', current_user));
END
$admin_operation$;
COMMIT;
