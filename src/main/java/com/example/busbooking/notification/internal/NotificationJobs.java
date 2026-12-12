package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationKind;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * The notification_jobs table: the only table this module writes. Claims use SKIP LOCKED and a lease, so
 * several instances can run the worker at once; a crashed delivery becomes due again when its lease ends.
 */
class NotificationJobs {
    static final int MAX_ATTEMPTS = 8;
    static final Duration LEASE = Duration.ofSeconds(60);
    private final JdbcTemplate jdbc;

    NotificationJobs(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void insert(NotificationKind kind, String supersedeKey, byte[] payload, Instant expiresAt, Instant now) {
        if (supersedeKey != null) {
            jdbc.update("""
                    UPDATE notification_jobs SET finished_at = ?, payload = ''::bytea, lease_until = NULL
                     WHERE supersede_key = ? AND finished_at IS NULL
                    """, timestamp(now), supersedeKey);
        }
        jdbc.update("""
                INSERT INTO notification_jobs (kind, supersede_key, payload, created_at, next_attempt_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, kind.name(), supersedeKey, payload, timestamp(now), timestamp(now),
                expiresAt == null ? null : timestamp(expiresAt));
    }

    Optional<Job> claim(Instant now) {
        return jdbc.query("""
                WITH due AS (
                    SELECT id FROM notification_jobs
                     WHERE finished_at IS NULL AND next_attempt_at <= ?
                       AND (expires_at IS NULL OR expires_at > ?)
                       AND (lease_until IS NULL OR lease_until <= ?) AND attempts < ?
                     ORDER BY next_attempt_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                )
                UPDATE notification_jobs j SET attempts = j.attempts + 1, lease_until = ?
                  FROM due WHERE j.id = due.id
                RETURNING j.id, j.kind, j.payload, j.attempts
                """, (row, index) -> new Job(row.getLong(1), NotificationKind.valueOf(row.getString(2)),
                        row.getBytes(3), row.getInt(4)),
                timestamp(now), timestamp(now), timestamp(now), MAX_ATTEMPTS, timestamp(now.plus(LEASE)))
                .stream().findFirst();
    }

    void retry(Job job, Instant now) {
        long delay = Math.min(120, 5L << (job.attempt() - 1));
        jdbc.update("""
                UPDATE notification_jobs SET lease_until = NULL, next_attempt_at = ?
                 WHERE id = ? AND attempts = ? AND finished_at IS NULL
                """, timestamp(now.plusSeconds(delay)), job.id(), job.attempt());
    }

    void finish(Job job, Instant now) {
        jdbc.update("""
                UPDATE notification_jobs SET finished_at = ?, payload = ''::bytea, lease_until = NULL
                 WHERE id = ? AND attempts = ? AND finished_at IS NULL
                """, timestamp(now), job.id(), job.attempt());
    }

    /** Gives up on expired or exhausted jobs (dropping their payload) and deletes finished ones after a day. */
    void cleanUp(Instant now) {
        jdbc.update("""
                UPDATE notification_jobs SET finished_at = ?, payload = ''::bytea, lease_until = NULL
                 WHERE finished_at IS NULL AND (lease_until IS NULL OR lease_until <= ?)
                   AND (expires_at <= ? OR attempts >= ?)
                """, timestamp(now), timestamp(now), timestamp(now), MAX_ATTEMPTS);
        jdbc.update("DELETE FROM notification_jobs WHERE finished_at < ?", timestamp(now.minus(Duration.ofDays(1))));
    }

    private static Timestamp timestamp(Instant value) {
        return Timestamp.from(value);
    }

    record Job(long id, NotificationKind kind, byte[] payload, int attempt) {
        @Override public String toString() { return "Notification job " + id + " (" + kind + ")"; }
    }
}
