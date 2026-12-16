package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.NotificationKind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The notification_jobs table: the only table this module writes. Claims use SKIP LOCKED and a lease, so
 * several instances can run the worker at once; a crashed delivery becomes due again when its lease ends.
 */
class NotificationJobs {
    private static final Logger LOG = LoggerFactory.getLogger(NotificationJobs.class);
    private static final Duration TRIP_RETRY_WINDOW = Duration.ofDays(7);
    static final int MAX_ATTEMPTS = 8;
    static final Duration LEASE = Duration.ofSeconds(60);
    private final JdbcTemplate jdbc;

    NotificationJobs(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    int retire(String supersedeKey, Instant now) {
        return jdbc.update("""
                UPDATE notification_jobs SET finished_at = ?, payload = ''::bytea, lease_until = NULL, failed_at = NULL
                 WHERE supersede_key = ? AND finished_at IS NULL
                """, timestamp(now), supersedeKey);
    }

    /** Whether a job with this key was queued after {@code since}, delivered or not (finished jobs stay a day). */
    boolean queuedSince(String supersedeKey, Instant since) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM notification_jobs WHERE supersede_key = ? AND created_at > ?)
                """, Boolean.class, supersedeKey, timestamp(since)));
    }

    void insert(NotificationKind kind, String supersedeKey, byte[] payload, Instant expiresAt, Instant now) {
        jdbc.update("""
                INSERT INTO notification_jobs (kind, supersede_key, payload, created_at, next_attempt_at, expires_at)
                VALUES (?, ?, ?, ?, ?, ?)
                """, kind.name(), supersedeKey, payload, timestamp(now), timestamp(now),
                expiresAt == null ? null : timestamp(expiresAt));
    }

    // The caller holds the trip lock. All values are bound, only placeholder counts vary.
    int replaceTripNotices(Map<String, byte[]> batch, Instant now) {
        var time = timestamp(now);
        String keys = String.join(",", Collections.nCopies(batch.size(), "?"));
        int replaced = jdbc.update("""
                UPDATE notification_jobs SET finished_at = ?, payload = ''::bytea, lease_until = NULL, failed_at = NULL
                 WHERE finished_at IS NULL AND supersede_key IN (%s)
                """.formatted(keys), ps -> {
            ps.setTimestamp(1, time);
            int index = 2;
            for (String key : batch.keySet()) ps.setString(index++, key);
        });
        String rows = String.join(",", Collections.nCopies(batch.size(), "('TRIP_CANCELLED', ?, ?, ?, ?)"));
        jdbc.update("""
                INSERT INTO notification_jobs (kind, supersede_key, payload, created_at, next_attempt_at)
                VALUES %s
                """.formatted(rows), ps -> {
            int index = 1;
            for (var entry : batch.entrySet()) {
                ps.setString(index++, entry.getKey());
                ps.setBytes(index++, entry.getValue());
                ps.setTimestamp(index++, time);
                ps.setTimestamp(index++, time);
            }
        });
        return replaced;
    }

    // Prefer one class, but use the other immediately if all preferred jobs are locked or not due.
    Optional<Job> claim(Instant now, boolean preferCodes) {
        String codes = "kind IN ('VERIFY_EMAIL', 'PASSWORD_RESET')";
        String otherMail = "kind NOT IN ('VERIFY_EMAIL', 'PASSWORD_RESET')";
        String preferred = preferCodes ? codes : otherMail;
        String fallback = preferCodes ? otherMail : codes;
        var dueJob = """
                SELECT id, lease_until IS NOT NULL AS recovered FROM notification_jobs
                 WHERE finished_at IS NULL AND failed_at IS NULL AND next_attempt_at <= ?
                   AND (expires_at IS NULL OR expires_at > ?)
                   AND (lease_until IS NULL OR lease_until <= ?)
                   AND (kind = 'TRIP_CANCELLED' OR attempts < ?)
                   AND %s
                %s
                 ORDER BY next_attempt_at, id
                 LIMIT 1 FOR UPDATE SKIP LOCKED
                """;
        var time = timestamp(now);
        return jdbc.query("""
                WITH preferred AS MATERIALIZED (
                    %s
                ), fallback AS (
                    %s
                ), due AS (
                    SELECT * FROM preferred UNION ALL SELECT * FROM fallback
                )
                UPDATE notification_jobs j SET attempts = j.attempts + 1, lease_until = ?
                  FROM due WHERE j.id = due.id
                RETURNING j.id, j.kind, j.payload, j.attempts, j.created_at, due.recovered
                """.formatted(dueJob.formatted(preferred, ""),
                        dueJob.formatted(fallback, "   AND NOT EXISTS (SELECT 1 FROM preferred)")),
                (row, index) -> new Job(row.getLong(1), NotificationKind.valueOf(row.getString(2)),
                        row.getBytes(3), row.getInt(4), row.getTimestamp(5).toInstant(), row.getBoolean(6)),
                time, time, time, MAX_ATTEMPTS, time, time, time, MAX_ATTEMPTS, timestamp(now.plus(LEASE)))
                .stream().findFirst();
    }

    /** Fence stale workers after decryption, including codes replaced or consumed since claim. */
    boolean readyToSend(Job job, Instant now) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (
                    SELECT 1 FROM notification_jobs
                     WHERE id = ? AND attempts = ? AND finished_at IS NULL AND failed_at IS NULL
                       AND lease_until > GREATEST(?, clock_timestamp())
                       AND (expires_at IS NULL OR expires_at > GREATEST(?, clock_timestamp()) + ? * interval '1 second')
                )
                """, Boolean.class, job.id(), job.attempt(), timestamp(now), timestamp(now),
                SmtpDelivery.MIN_CODE_LIFETIME.toSeconds()));
    }

    record Backlog(long pending, double oldestSeconds, long failed) { }

    Map<NotificationKind, Backlog> backlog(Instant now) {
        var result = new EnumMap<NotificationKind, Backlog>(NotificationKind.class);
        jdbc.query("""
                SELECT kind, count(*) FILTER (WHERE failed_at IS NULL) AS pending,
                       min(created_at) FILTER (WHERE failed_at IS NULL) AS oldest,
                       count(failed_at) AS failed
                  FROM notification_jobs
                 WHERE finished_at IS NULL
                   AND (kind = 'TRIP_CANCELLED' OR
                        ((expires_at IS NULL OR expires_at > ?) AND (attempts < ? OR lease_until > ?)))
                 GROUP BY kind
                """, row -> {
            var oldest = row.getTimestamp("oldest");
            double age = oldest == null ? 0 : Math.max(0, Duration.between(oldest.toInstant(), now).toMillis() / 1000.0);
            result.put(NotificationKind.valueOf(row.getString("kind")),
                    new Backlog(row.getLong("pending"), age, row.getLong("failed")));
        }, timestamp(now), MAX_ATTEMPTS, timestamp(now));
        return result;
    }

    void requireReview(Job job, Instant now, String reason) {
        // Preserve encrypted content for review and keep the attempt counter monotonic.
        int changed = jdbc.update("""
                UPDATE notification_jobs SET failed_at = ?, lease_until = NULL
                 WHERE id = ? AND attempts = ? AND finished_at IS NULL AND lease_until IS NOT NULL
                """, timestamp(now), job.id(), job.attempt());
        if (changed == 1) {
            LOG.error("TRIP_NOTICE_DELIVERY_FAILED jobId={} deliveryId={} attempts={} reason={} manual review required",
                    job.id(), job.deliveryId(), job.attempt(), reason);
        }
    }

    record Retirement(NotificationKind kind, boolean expired, long count) {}

    /** Only the worker that actually closes the row gets a retirement to count. */
    Optional<Retirement> retry(Job job, Instant now) {
        boolean trip = job.kind() == NotificationKind.TRIP_CANCELLED;
        if (trip && !now.isBefore(job.createdAt().plus(TRIP_RETRY_WINDOW))) {
            requireReview(job, now, "retry_window_elapsed");
            return Optional.empty();
        }
        if (!trip && job.attempt() >= MAX_ATTEMPTS) {
            return jdbc.query("""
                    UPDATE notification_jobs SET finished_at = ?, payload = ''::bytea, lease_until = NULL
                     WHERE id = ? AND attempts = ? AND finished_at IS NULL AND lease_until IS NOT NULL
                    RETURNING COALESCE(expires_at <= ?, false) AS expired
                    """, (row, index) -> new Retirement(job.kind(), row.getBoolean("expired"), 1),
                    timestamp(now), job.id(), job.attempt(), timestamp(now)).stream().findFirst();
        }
        long delay = Math.min(trip ? 900 : 120, 5L << Math.min(8, job.attempt() - 1));
        jdbc.update("""
                UPDATE notification_jobs SET lease_until = NULL, next_attempt_at = ?
                 WHERE id = ? AND attempts = ? AND finished_at IS NULL AND lease_until IS NOT NULL
                """, timestamp(now.plusSeconds(delay)), job.id(), job.attempt());
        return Optional.empty();
    }

    void finish(Job job, Instant now) {
        jdbc.update("""
                UPDATE notification_jobs SET finished_at = ?, payload = ''::bytea, lease_until = NULL
                 WHERE id = ? AND attempts = ? AND finished_at IS NULL AND lease_until IS NOT NULL
                """, timestamp(now), job.id(), job.attempt());
    }

    /** Also handles a worker disappearing during the final attempt. Expiry takes precedence. */
    List<Retirement> cleanUp(Instant now) {
        jdbc.update("DELETE FROM notification_jobs WHERE finished_at < ?", timestamp(now.minus(Duration.ofDays(1))));
        return jdbc.query("""
                WITH retired AS (
                    UPDATE notification_jobs SET finished_at = ?, payload = ''::bytea, lease_until = NULL
                     WHERE finished_at IS NULL AND kind <> 'TRIP_CANCELLED' AND (lease_until IS NULL OR lease_until <= ?)
                       AND (expires_at <= ? OR attempts >= ?)
                    RETURNING kind, COALESCE(expires_at <= ?, false) AS expired
                )
                SELECT kind, expired, count(*) AS total FROM retired GROUP BY kind, expired
                """, (row, index) -> new Retirement(NotificationKind.valueOf(row.getString("kind")),
                        row.getBoolean("expired"), row.getLong("total")),
                timestamp(now), timestamp(now), timestamp(now), MAX_ATTEMPTS, timestamp(now));
    }

    private static Timestamp timestamp(Instant value) {
        return Timestamp.from(value);
    }

    record Job(long id, NotificationKind kind, byte[] payload, int attempt, Instant createdAt, boolean recovered) {
        // The stored ciphertext includes a random nonce and is stable across leases and manual retries.
        String deliveryId() {
            var bytes = java.nio.ByteBuffer.allocate(Long.BYTES + payload.length).putLong(id).put(payload);
            return java.util.UUID.nameUUIDFromBytes(bytes.array()).toString();
        }

        @Override public String toString() { return "Notification job " + id + " (" + kind + ")"; }
    }
}
