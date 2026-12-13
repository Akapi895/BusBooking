-- The runtime role may append and read events. Only the owner can apply retention.
CREATE SCHEMA audit;
REVOKE ALL ON SCHEMA audit FROM PUBLIC;

CREATE TABLE audit.audit_log (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    event_id UUID NOT NULL,
    occurred_at TIMESTAMPTZ NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    action VARCHAR(60) NOT NULL,
    outcome VARCHAR(20) NOT NULL,
    actor_id BIGINT,
    subject_type VARCHAR(40),
    subject_id VARCHAR(64),
    request_id VARCHAR(64),
    metadata JSONB NOT NULL DEFAULT '{}'::jsonb,
    CONSTRAINT ck_audit_log_outcome CHECK (outcome IN ('SUCCEEDED', 'DENIED', 'FAILED')),
    CONSTRAINT uk_audit_log_event UNIQUE (event_id)
);

CREATE INDEX idx_audit_log_occurred ON audit.audit_log (occurred_at);
CREATE INDEX idx_audit_log_actor ON audit.audit_log (actor_id, occurred_at) WHERE actor_id IS NOT NULL;
CREATE INDEX idx_audit_log_subject ON audit.audit_log (subject_type, subject_id, occurred_at);

CREATE FUNCTION audit.audit_log_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.occurred_at < now() - interval '90 days' THEN
            RETURN OLD;
        END IF;
    END IF;
    RAISE EXCEPTION 'audit.audit_log is append-only (%)', TG_OP;
END
$$;

CREATE TRIGGER audit_log_no_change BEFORE UPDATE OR DELETE ON audit.audit_log
    FOR EACH ROW EXECUTE FUNCTION audit.audit_log_append_only();
CREATE TRIGGER audit_log_no_truncate BEFORE TRUNCATE ON audit.audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION audit.audit_log_append_only();

REVOKE UPDATE, DELETE, TRUNCATE ON audit.audit_log FROM PUBLIC;

-- Flyway authenticates as the owner. The application role is provisioned before startup.
GRANT USAGE ON SCHEMA public, audit TO "${app_role}";
GRANT SELECT ON roles TO "${app_role}";
GRANT SELECT, INSERT, UPDATE, DELETE ON users, email_verifications, password_resets, refresh_tokens,
    locations, bus_operators, routes, vehicles, trips, bookings, booking_idempotency, notification_jobs
    TO "${app_role}";
GRANT USAGE ON ALL SEQUENCES IN SCHEMA public TO "${app_role}";
GRANT SELECT, INSERT ON audit.audit_log TO "${app_role}";
