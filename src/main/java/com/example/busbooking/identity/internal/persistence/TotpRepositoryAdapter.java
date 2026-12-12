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
                       totp_pending_secret_encrypted, totp_pending_expires_at
                FROM users WHERE id = ?
                """, (row, idx) -> {
            Timestamp expiry = row.getTimestamp(3);
            return new TotpState(row.getBytes(1), row.getBytes(2), expiry == null ? null : expiry.toInstant());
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
                UPDATE users SET totp_last_step = ?
                WHERE id = ? AND totp_enabled AND totp_secret_encrypted = ?
                  AND (totp_last_step IS NULL OR totp_last_step < ?)
                """, step, userId, activeSecret, step) == 1;
    }

    @Override
    public boolean disable(Long userId, byte[] activeSecret, long step) {
        return jdbc.update("""
                UPDATE users SET totp_secret_encrypted = NULL, totp_enabled = FALSE, totp_last_step = NULL,
                                 totp_pending_secret_encrypted = NULL, totp_pending_expires_at = NULL
                WHERE id = ? AND totp_enabled AND totp_secret_encrypted = ?
                  AND (totp_last_step IS NULL OR totp_last_step < ?)
                """, userId, activeSecret, step) == 1;
    }
}
