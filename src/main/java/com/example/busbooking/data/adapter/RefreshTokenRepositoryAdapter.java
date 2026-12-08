package com.example.busbooking.data.adapter;

import com.example.busbooking.business.port.repository.RefreshTokenRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;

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
    @Transactional
    public ConsumeResult consume(String tokenHash, Instant now) {
        Timestamp ts = Timestamp.from(now);
        var valid = jdbc.query("""
                UPDATE refresh_tokens SET revoked_at = ?
                WHERE token_hash = ? AND revoked_at IS NULL AND expires_at > ?
                RETURNING user_id, token_version
                """, (row, idx) -> ConsumeResult.valid(row.getLong(1), row.getInt(2)), ts, tokenHash, ts);
        if (!valid.isEmpty()) {
            return valid.getFirst();
        }
        var reused = jdbc.query("""
                SELECT user_id FROM refresh_tokens WHERE token_hash = ? AND revoked_at IS NOT NULL
                """, (row, idx) -> row.getLong(1), tokenHash);
        if (!reused.isEmpty()) {
            Long userId = reused.getFirst();
            revokeAllForUser(userId, now);
            return ConsumeResult.reused(userId);
        }
        return ConsumeResult.invalid();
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
        jdbc.update("DELETE FROM refresh_tokens WHERE expires_at < ?", Timestamp.from(cutoff));
    }
}
