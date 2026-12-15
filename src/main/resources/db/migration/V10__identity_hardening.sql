-- Identity hardening (security plan WP-01, WP-02, WP-05).
-- 1. TOTP brute-force lockout state on the account row.
-- 2. The application role can no longer grant ADMIN: column-level UPDATE without role_id, and a guard trigger.
-- 3. Any role change made outside deploy/admin-account.sql is written to the audit log by the database itself.

ALTER TABLE users
    ADD COLUMN totp_failed_attempts INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN totp_locked_until TIMESTAMPTZ,
    ADD CONSTRAINT ck_users_totp_failed_attempts CHECK (totp_failed_attempts >= 0);

-- Column-level UPDATE only for the columns the application writes. Skipped when the application connects as the
-- owner (single-role dev/test databases): an owner keeps every privilege, and revoking its own UPDATE would break it.
DO $grants$
BEGIN
    IF NOT pg_has_role('${app_role}', (SELECT relowner FROM pg_class WHERE oid = 'public.users'::regclass), 'MEMBER') THEN
        REVOKE UPDATE ON users FROM "${app_role}";
        GRANT UPDATE (full_name, phone, password, email_verified, token_version,
                      totp_enabled, totp_secret_encrypted, totp_last_step,
                      totp_pending_secret_encrypted, totp_pending_expires_at,
                      totp_failed_attempts, totp_locked_until)
            ON users TO "${app_role}";
    END IF;
END
$grants$;

-- Defence in depth behind the grants: a role that does not own the table can create USER accounts only and can
-- never change a role. Owners (migrations, the demo seed, deploy/admin-account.sql) are unaffected.
CREATE FUNCTION guard_users_role() RETURNS trigger
    LANGUAGE plpgsql
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF pg_has_role(current_user, (SELECT relowner FROM pg_class WHERE oid = TG_RELID), 'MEMBER') THEN
        RETURN NEW;
    END IF;
    IF TG_OP = 'UPDATE' THEN
        IF NEW.role_id IS DISTINCT FROM OLD.role_id THEN
            RAISE EXCEPTION 'Roles can only be changed by deploy/admin-account.sql' USING ERRCODE = '42501';
        END IF;
    ELSIF NEW.role_id IS DISTINCT FROM (SELECT id FROM public.roles WHERE name = 'USER') THEN
        RAISE EXCEPTION 'The application may only create USER accounts' USING ERRCODE = '42501';
    END IF;
    RETURN NEW;
END
$$;

CREATE TRIGGER trg_users_guard_role
    BEFORE INSERT OR UPDATE OF role_id ON users
    FOR EACH ROW EXECUTE FUNCTION guard_users_role();

-- deploy/admin-account.sql sets busbooking.change_ref and writes its own event, so it is skipped here. Any other role
-- change (direct SQL by an operator) is recorded with the database login that made it.
CREATE FUNCTION audit_users_role_change() RETURNS trigger
    LANGUAGE plpgsql SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN
    IF COALESCE(current_setting('busbooking.change_ref', true), '') <> '' THEN
        RETURN NULL;
    END IF;
    INSERT INTO audit.audit_log (event_id, occurred_at, action, outcome, subject_type, subject_id, metadata)
    VALUES (gen_random_uuid(), now(), 'admin.role_changed', 'SUCCEEDED', 'user', NEW.id::text,
            jsonb_build_object(
                'old_role', (SELECT name FROM public.roles WHERE id = OLD.role_id),
                'new_role', (SELECT name FROM public.roles WHERE id = NEW.role_id),
                'db_role', session_user::text,
                'source', 'direct_sql'));
    RETURN NULL;
END
$$;

REVOKE ALL ON FUNCTION audit_users_role_change() FROM PUBLIC;

CREATE TRIGGER trg_users_audit_role_change
    AFTER UPDATE OF role_id ON users
    FOR EACH ROW WHEN (OLD.role_id IS DISTINCT FROM NEW.role_id)
    EXECUTE FUNCTION audit_users_role_change();
