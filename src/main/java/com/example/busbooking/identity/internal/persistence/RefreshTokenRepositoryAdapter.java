package com.example.busbooking.identity.internal.persistence;

import com.example.busbooking.identity.internal.port.RefreshTokenRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;

@Repository
public class RefreshTokenRepositoryAdapter implements RefreshTokenRepository {
    private final JdbcTemplate jdbc;

    public RefreshTokenRepositoryAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void save(String tokenHash, Long userId, int tokenVersion, Instant createdAt, Instant expiresAt) {
        jdbc.update("""
                INSERT INTO refresh_tokens (token_hash, user_id, token_version, created_at, expires_at)
                VALUES (?, ?, ?, ?, ?)
                """, tokenHash, userId, tokenVersion, Timestamp.from(createdAt), Timestamp.from(expiresAt));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Long> lockOwner(String tokenHash) {
        return jdbc.query("""
                SELECT u.id FROM refresh_tokens t JOIN users u ON u.id = t.user_id
                WHERE t.token_hash = ? FOR NO KEY UPDATE OF u
                """, (row, idx) -> row.getLong(1), tokenHash).stream().findFirst();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ConsumeResult consume(String tokenHash, Instant now) {
        Timestamp ts = Timestamp.from(now);
        var valid = jdbc.query("""
                UPDATE refresh_tokens SET revoked_at = ?
                WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > ?
                RETURNING token_version, expires_at, created_at
                """, (row, idx) -> ConsumeResult.valid(row.getInt(1), row.getTimestamp(2).toInstant(),
                        row.getTimestamp(3).toInstant()),
                ts, tokenHash, ts);
        if (!valid.isEmpty()) return valid.getFirst();

        return jdbc.query("""
                SELECT token_version FROM refresh_tokens
                WHERE token_hash = ? AND revoked_at IS NOT NULL AND expires_at > ?
                """, (row, idx) -> ConsumeResult.reused(row.getInt(1)), tokenHash, ts)
                .stream().findFirst().orElseGet(ConsumeResult::invalid);
    }

    @Override
    @Transactional
    public void revokeAllForUser(Long userId, Instant now) {
        jdbc.update("""
                UPDATE refresh_tokens SET revoked_at = ?
                WHERE user_id = ? AND revoked_at IS NULL
                """, Timestamp.from(now), userId);
    }

    @Override
    @Transactional
    public void deleteExpired(Instant cutoff) {
        jdbc.update("""
                DELETE FROM refresh_tokens WHERE token_hash IN (
                    SELECT token_hash FROM refresh_tokens WHERE expires_at <= ?
                    ORDER BY expires_at, token_hash LIMIT 1000 FOR UPDATE SKIP LOCKED
                )
                """, Timestamp.from(cutoff));
    }
}
