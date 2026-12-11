-- Forward-only upgrade: preserve account IDs, ownership, passwords and TOTP state.
-- A converted account must authenticate again under the two-role permission model.
LOCK TABLE users, roles IN SHARE ROW EXCLUSIVE MODE;

UPDATE refresh_tokens
SET revoked_at = COALESCE(revoked_at, CURRENT_TIMESTAMP)
WHERE user_id IN (
    SELECT u.id FROM users u JOIN roles r ON r.id = u.role_id WHERE r.name = 'SUPER_ADMIN'
);

UPDATE users
SET role_id = (SELECT id FROM roles WHERE name = 'ADMIN'),
    token_version = token_version + 1
WHERE role_id = (SELECT id FROM roles WHERE name = 'SUPER_ADMIN');

DROP INDEX IF EXISTS uk_users_single_super_admin;
DELETE FROM roles WHERE name = 'SUPER_ADMIN';
ALTER TABLE roles DROP CONSTRAINT ck_roles_name;
ALTER TABLE roles ADD CONSTRAINT ck_roles_name CHECK (name IN ('ADMIN', 'USER'));
