package com.example.busbooking.data.adapter;

import com.example.busbooking.business.port.repository.TotpRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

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
                SELECT totp_secret_encrypted, totp_enabled, totp_last_step
                FROM users WHERE id = ?
                """, (row, idx) -> {
            long step = row.getLong(3);
            return new TotpState(row.getBytes(1), row.getBoolean(2), row.wasNull() ? null : step);
        }, userId).stream().findFirst();
    }

    @Override
    @Transactional
    public boolean savePendingSecret(Long userId, byte[] encryptedSecret) {
        return jdbc.update("""
                UPDATE users SET totp_secret_encrypted = ?, totp_enabled = FALSE, totp_last_step = NULL
                WHERE id = ? AND totp_enabled = FALSE
                """, encryptedSecret, userId) == 1;
    }

    @Override
    @Transactional
    public boolean enable(Long userId, byte[] expectedSecret, long matchedStep) {
        return jdbc.update("""
                UPDATE users SET totp_enabled = TRUE, totp_last_step = ?
                WHERE id = ? AND totp_enabled = FALSE AND totp_secret_encrypted = ?
                """, matchedStep, userId, expectedSecret) == 1;
    }

    @Override
    @Transactional
    public boolean recordUsedStep(Long userId, long step) {
        return jdbc.update("""
                UPDATE users SET totp_last_step = ?
                WHERE id = ? AND totp_enabled = TRUE AND (totp_last_step IS NULL OR totp_last_step < ?)
                """, step, userId, step) == 1;
    }

    @Override
    @Transactional
    public void disable(Long userId) {
        jdbc.update("""
                UPDATE users SET totp_secret_encrypted = NULL, totp_enabled = FALSE, totp_last_step = NULL
                WHERE id = ?
                """, userId);
    }
}
