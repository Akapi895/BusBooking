-- The audit database (separate from the application database). Append-only: the application's writer
-- account is granted INSERT and SELECT only, and the trigger below refuses changes from any account,
-- except deleting rows past the 90-day retention period.
CREATE TABLE audit_log (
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
    CONSTRAINT uk_audit_log_event UNIQUE (event_id)
);

CREATE INDEX idx_audit_log_occurred ON audit_log (occurred_at);
CREATE INDEX idx_audit_log_actor ON audit_log (actor_id, occurred_at) WHERE actor_id IS NOT NULL;
CREATE INDEX idx_audit_log_subject ON audit_log (subject_type, subject_id, occurred_at);

CREATE FUNCTION audit_log_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.occurred_at < now() - interval '90 days' THEN
            RETURN OLD;
        END IF;
    END IF;
    RAISE EXCEPTION 'audit_log is append-only (%)', TG_OP;
END
$$;

CREATE TRIGGER audit_log_no_change BEFORE UPDATE OR DELETE ON audit_log
    FOR EACH ROW EXECUTE FUNCTION audit_log_append_only();
CREATE TRIGGER audit_log_no_truncate BEFORE TRUNCATE ON audit_log
    FOR EACH STATEMENT EXECUTE FUNCTION audit_log_append_only();

REVOKE UPDATE, DELETE, TRUNCATE ON audit_log FROM PUBLIC;
