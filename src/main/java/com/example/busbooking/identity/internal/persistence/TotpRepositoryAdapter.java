package com.example.busbooking.identity.internal.persistence;

import com.example.busbooking.identity.internal.port.TotpRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

@Repository
public class TotpRepositoryAdapter implements TotpRepository {
    private final JdbcTemplate jdbc;

    public TotpRepositoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<TotpState> findByUserId(Long userId) {
        return jdbc.query("""
                SELECT CASE WHEN totp_enabled THEN totp_secret_encrypted END,
                       totp_pending_secret_encrypted, totp_pending_expires_at, totp_locked_until,
                       totp_setup_code_hash, totp_setup_code_expires_at
                FROM users WHERE id = ?
                """, (row, idx) -> {
            Timestamp expiry = row.getTimestamp(3);
            Timestamp locked = row.getTimestamp(4);
            Timestamp codeExpiry = row.getTimestamp(6);
            return new TotpState(row.getBytes(1), row.getBytes(2), expiry == null ? null : expiry.toInstant(),
                    locked == null ? null : locked.toInstant(), row.getString(5),
                    codeExpiry == null ? null : codeExpiry.toInstant());
        }, userId).stream().findFirst();
    }

    @Override
    public boolean savePendingSecret(Long userId, byte[] activeSecret, Long authorizedStep,
                                     byte[] pendingSecret, Instant expiresAt) {
        return jdbc.update("""
                UPDATE users SET totp_pending_secret_encrypted = ?, totp_pending_expires_at = ?,
                                 totp_last_step = COALESCE(CAST(? AS bigint), totp_last_step)
                WHERE id = ? AND CASE WHEN totp_enabled THEN totp_secret_encrypted END
                                    IS NOT DISTINCT FROM CAST(? AS bytea)
                  AND (CAST(? AS bigint) IS NULL OR totp_last_step IS NULL OR totp_last_step < ?)
                """, pendingSecret, Timestamp.from(expiresAt), authorizedStep, userId, activeSecret,
                authorizedStep, authorizedStep) == 1;
    }

    @Override
    public boolean enable(Long userId, byte[] pendingSecret, long matchedStep, Instant now) {
        return jdbc.update("""
                UPDATE users SET totp_secret_encrypted = totp_pending_secret_encrypted, totp_enabled = TRUE,
                                 totp_last_step = ?, totp_pending_secret_encrypted = NULL, totp_pending_expires_at = NULL
                WHERE id = ? AND totp_pending_secret_encrypted = ? AND totp_pending_expires_at > ?
                """, matchedStep, userId, pendingSecret, Timestamp.from(now)) == 1;
    }

    @Override
    public boolean recordUsedStep(Long userId, byte[] activeSecret, long step) {
        return jdbc.update("""
                UPDATE users SET totp_last_step = ?, totp_failed_attempts = 0
                WHERE id = ? AND totp_enabled AND totp_secret_encrypted = ?
                  AND (totp_last_step IS NULL OR totp_last_step < ?)
                """, step, userId, activeSecret, step) == 1;
    }

    @Override
    public boolean recordFailedAttempt(Long userId, int maxAttempts, Instant lockUntil) {
        var locked = jdbc.query("""
                UPDATE users
                   SET totp_failed_attempts = CASE WHEN totp_failed_attempts + 1 >= ? THEN 0
                                                   ELSE totp_failed_attempts + 1 END,
                       totp_locked_until = CASE WHEN totp_failed_attempts + 1 >= ? THEN ?
                                                ELSE totp_locked_until END
                 WHERE id = ?
                RETURNING totp_locked_until IS NOT DISTINCT FROM CAST(? AS timestamptz)
                """, (row, idx) -> row.getBoolean(1),
                maxAttempts, maxAttempts, Timestamp.from(lockUntil), userId, Timestamp.from(lockUntil));
        return !locked.isEmpty() && locked.getFirst();
    }

}
