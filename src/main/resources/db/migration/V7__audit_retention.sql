-- Only this fixed operation runs as the owner. The caller cannot choose the cutoff.
CREATE FUNCTION audit.prune_expired() RETURNS integer
    LANGUAGE sql SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
    SET timezone = 'UTC'
AS $$
    WITH expired AS (
        SELECT id FROM audit.audit_log
        WHERE occurred_at < now() - interval '90 days'
        ORDER BY occurred_at, id
        LIMIT 1000 FOR UPDATE SKIP LOCKED
    ), removed AS (
        DELETE FROM audit.audit_log a USING expired e
        WHERE a.id = e.id RETURNING a.id
    )
    SELECT count(*)::integer FROM removed
$$;

REVOKE ALL ON FUNCTION audit.prune_expired() FROM PUBLIC;
GRANT EXECUTE ON FUNCTION audit.prune_expired() TO "${app_role}";
