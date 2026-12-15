package com.example.busbooking.identity.internal.persistence;

import com.example.busbooking.identity.internal.port.EmailVerificationRepository.Reissue;
import com.example.busbooking.identity.internal.port.PasswordResetRepository;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationKind;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

@Component
public class PasswordResetRepositoryAdapter implements PasswordResetRepository {
    private final JdbcTemplate jdbc;

    private final NotificationCommands notifications;

    public PasswordResetRepositoryAdapter(JdbcTemplate jdbc, NotificationCommands notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications;
    }

    @Override
    @Transactional
    public Reissue issue(String email, String digest, Instant now, Instant expiresAt, Duration cooldown) {
        Long userId = lockEligible(email);
        if (userId == null) { return Reissue.IGNORED; }
        var sentAt = jdbc.query("SELECT sent_at FROM password_resets WHERE user_id = ?",
                (row, index) -> row.getTimestamp("sent_at").toInstant(), userId);
        if (!sentAt.isEmpty() && now.isBefore(sentAt.getFirst().plus(cooldown))) { return Reissue.TOO_SOON; }
        jdbc.update("""
                INSERT INTO password_resets(user_id, code_hash, sent_at, expires_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (user_id) DO UPDATE
                SET code_hash = EXCLUDED.code_hash, sent_at = EXCLUDED.sent_at,
                    expires_at = EXCLUDED.expires_at, failed_attempts = 0
                """, userId, digest, Timestamp.from(now), Timestamp.from(expiresAt));
        return Reissue.replaced(userId);
    }

    @Override
    @Transactional
    public boolean reset(String email, String digest, String passwordHash, Clock clock, int maxAttempts) {
        Long userId = lockEligible(email);
        if (userId == null) { return false; }
        var challenges = jdbc.query("SELECT code_hash, expires_at, failed_attempts FROM password_resets WHERE user_id = ?",
                (row, index) -> new Challenge(row.getString("code_hash"), row.getTimestamp("expires_at").toInstant(),
                        row.getInt("failed_attempts")), userId);
        if (challenges.isEmpty()) { return false; }
        Challenge challenge = challenges.getFirst();
        // Read the clock after the account lock, as email verification does.
        if (!clock.instant().isBefore(challenge.expiresAt()) || challenge.attempts() >= maxAttempts) { return false; }
        if (!MessageDigest.isEqual(digest.getBytes(StandardCharsets.US_ASCII),
                challenge.digest().getBytes(StandardCharsets.US_ASCII))) {
            jdbc.update("UPDATE password_resets SET failed_attempts = failed_attempts + 1 WHERE user_id = ?", userId);
            if (challenge.attempts() + 1 >= maxAttempts) {
                notifications.retireCode(NotificationKind.PASSWORD_RESET, userId);
            }
            return false;
        }
        // A code delivered to the mailbox proves ownership of the address, so a reset also verifies the email
        // (closes account pre-hijacking: an earlier unverified registration loses its password and pending code).
        jdbc.update("""
                UPDATE users SET password = ?, token_version = token_version + 1, email_verified = TRUE WHERE id = ?
                """, passwordHash, userId);
        jdbc.update("DELETE FROM password_resets WHERE user_id = ?", userId);
        jdbc.update("DELETE FROM email_verifications WHERE user_id = ?", userId);
        notifications.retireCode(NotificationKind.PASSWORD_RESET, userId);
        notifications.retireCode(NotificationKind.VERIFY_EMAIL, userId);
        return true;
    }

    /** Active accounts, verified or not (FR-06): an unverified account is recovered through its mailbox. */
    private Long lockEligible(String email) {
        var ids = jdbc.query("""
                SELECT id FROM users WHERE email = ? AND status = 'ACTIVE' FOR UPDATE
                """, (row, index) -> row.getLong("id"), email);
        return ids.isEmpty() ? null : ids.getFirst();
    }

    private record Challenge(String digest, Instant expiresAt, int attempts) {
        @Override public String toString() { return "Challenge[REDACTED]"; }
    }
}
