-- Only USER and ADMIN remain (G06). ADMIN is granted outside the application; there is no role API.
-- Existing SUPER_ADMIN accounts keep administrative access as ADMIN. Their sessions are revoked so no
-- access or refresh token issued under the old role stays valid.
DO $migration$
DECLARE
    super_role_id BIGINT;
    admin_role_id BIGINT;
BEGIN
    SELECT id INTO super_role_id FROM roles WHERE name = 'SUPER_ADMIN';
    IF super_role_id IS NULL THEN
        RETURN;
    END IF;
    SELECT id INTO STRICT admin_role_id FROM roles WHERE name = 'ADMIN';

    UPDATE users
       SET role_id = admin_role_id,
           token_version = token_version + 1
     WHERE role_id = super_role_id;

    DELETE FROM refresh_tokens
     WHERE user_id IN (SELECT id FROM users WHERE role_id = admin_role_id)
       AND token_version < (SELECT u.token_version FROM users u WHERE u.id = refresh_tokens.user_id);

    DROP INDEX IF EXISTS uk_users_single_super_admin;
    DELETE FROM roles WHERE id = super_role_id;
END;
$migration$;

ALTER TABLE roles DROP CONSTRAINT ck_roles_name;
ALTER TABLE roles ADD CONSTRAINT ck_roles_name CHECK (name IN ('USER', 'ADMIN'));
