-- A failed trip notice stays encrypted and recoverable until an operator retries it.
ALTER TABLE notification_jobs ADD COLUMN failed_at TIMESTAMPTZ,
    ADD CONSTRAINT ck_failed_trip_notice CHECK (failed_at IS NULL OR
        (kind = 'TRIP_CANCELLED' AND finished_at IS NULL AND lease_until IS NULL));

-- An operator invokes this only after checking the SMTP delivery history.
-- Keep the attempt counter so the next claim still fences earlier workers.
CREATE FUNCTION public.retry_trip_notice(p_job_id BIGINT)
RETURNS TABLE (id BIGINT, attempts INTEGER, next_attempt_at TIMESTAMPTZ)
LANGUAGE sql SECURITY INVOKER
AS $$
    UPDATE public.notification_jobs AS job
       SET failed_at = NULL, next_attempt_at = job.created_at
     WHERE job.id = p_job_id AND job.kind = 'TRIP_CANCELLED'
       AND job.failed_at IS NOT NULL AND job.finished_at IS NULL
       AND job.lease_until IS NULL AND octet_length(job.payload) > 0
    RETURNING job.id, job.attempts, job.next_attempt_at;
$$;

REVOKE EXECUTE ON FUNCTION public.retry_trip_notice(BIGINT) FROM PUBLIC;
