package com.example.busbooking.audit.internal;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** audit_events in the application database: events waiting to reach the audit database. */
class AuditStaging {
    static final Duration LEASE = Duration.ofSeconds(60);
    private final JdbcTemplate jdbc;

    AuditStaging(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Stages an operations event about the audit pipeline itself; it ships like any other event once the sink is back. */
    void stageOperationsEvent(String action, String outcome, int batchSize, Instant now) {
        jdbc.update("""
                INSERT INTO audit_events(event_id, occurred_at, action, outcome, subject_type, metadata, next_attempt_at)
                VALUES (gen_random_uuid(), ?, ?, ?, 'audit_sink', ?, ?)
                """, Timestamp.from(now), action, outcome, Json.object(java.util.Map.of("batch_size", String.valueOf(batchSize))),
                Timestamp.from(now));
    }

    void insert(StagedEvent event) {
        jdbc.update("""
                INSERT INTO audit_events (event_id, occurred_at, action, outcome, actor_id, subject_type, subject_id,
                                          request_id, metadata, next_attempt_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, event.eventId(), Timestamp.from(event.occurredAt()), event.action(), event.outcome(),
                event.actorId(), event.subjectType(), event.subjectId(), event.requestId(), event.metadata(),
                Timestamp.from(event.occurredAt()));
    }

    /** Leases up to {@code limit} due events; a crashed delivery becomes due again when the lease ends. */
    List<StagedEvent> claim(Instant now, int limit) {
        return jdbc.query("""
                WITH due AS (
                    SELECT id FROM audit_events
                     WHERE next_attempt_at <= ? AND (lease_until IS NULL OR lease_until <= ?)
                     ORDER BY next_attempt_at, id LIMIT ? FOR UPDATE SKIP LOCKED
                )
                UPDATE audit_events e SET attempts = e.attempts + 1, lease_until = ?
                  FROM due WHERE e.id = due.id
                RETURNING e.event_id, e.occurred_at, e.action, e.outcome, e.actor_id, e.subject_type, e.subject_id,
                          e.request_id, e.metadata
                """, (row, index) -> new StagedEvent(row.getObject(1, UUID.class), row.getTimestamp(2).toInstant(),
                        row.getString(3), row.getString(4), (Long) row.getObject(5), row.getString(6),
                        row.getString(7), row.getString(8), row.getString(9)),
                Timestamp.from(now), Timestamp.from(now), limit, Timestamp.from(now.plus(LEASE)));
    }

    /** Shipped events leave staging; the audit database is now their only copy. */
    void delivered(List<StagedEvent> events) {
        jdbc.update("DELETE FROM audit_events WHERE event_id = ANY (?)",
                (Object) events.stream().map(StagedEvent::eventId).toArray(UUID[]::new));
    }

    /** Events are never dropped: the retry delay grows to five minutes and stays there. */
    void retry(List<StagedEvent> events, Instant now) {
        jdbc.update("""
                UPDATE audit_events SET lease_until = NULL,
                       next_attempt_at = CAST(? AS timestamptz) + LEAST(300, 5 * power(2, LEAST(attempts, 10) - 1)) * interval '1 second'
                 WHERE event_id = ANY (?)
                """, Timestamp.from(now), (Object) events.stream().map(StagedEvent::eventId).toArray(UUID[]::new));
    }

    long pending() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM audit_events", Long.class);
        return count == null ? 0 : count;
    }
}
