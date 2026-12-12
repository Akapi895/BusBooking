package com.example.busbooking.audit.internal;

import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;

/**
 * audit_log in the separate audit database, reached through its own connection pool and never inside an
 * application transaction. The writer account may only INSERT and SELECT; a trigger also refuses UPDATE,
 * DELETE (except past retention) and TRUNCATE.
 */
class PostgresAuditSink implements AuditSink {
    private final JdbcTemplate audit;

    PostgresAuditSink(JdbcTemplate audit) {
        this.audit = audit;
    }

    @Override
    public void write(List<StagedEvent> events) {
        audit.batchUpdate("""
                INSERT INTO audit_log (event_id, occurred_at, action, outcome, actor_id, subject_type, subject_id,
                                       request_id, metadata)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, CAST(? AS jsonb))
                ON CONFLICT (event_id) DO NOTHING
                """, events, events.size(), (statement, event) -> {
            statement.setObject(1, event.eventId());
            statement.setTimestamp(2, Timestamp.from(event.occurredAt()));
            statement.setString(3, event.action());
            statement.setString(4, event.outcome());
            if (event.actorId() == null) statement.setNull(5, Types.BIGINT); else statement.setLong(5, event.actorId());
            statement.setString(6, event.subjectType());
            statement.setString(7, event.subjectId());
            statement.setString(8, event.requestId());
            statement.setString(9, event.metadata());
        });
    }
}
