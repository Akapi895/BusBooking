package com.example.busbooking.identity.internal.persistence;

import com.example.busbooking.identity.internal.port.EmailVerificationRepository;
import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationKind;
import com.example.busbooking.identity.internal.domain.User;
import com.example.busbooking.identity.internal.port.UserRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Component
public class EmailVerificationRepositoryAdapter implements EmailVerificationRepository {
    private final JdbcTemplate jdbc;
    private final UserRepository users;
    private final NotificationCommands notifications;

    public EmailVerificationRepositoryAdapter(JdbcTemplate jdbc, UserRepository users, NotificationCommands notifications) {
        this.jdbc = jdbc;
        this.users = users;
        this.notifications = notifications;
    }

    @Override
    @Transactional
    public User createPending(User user, String digest, Instant now, Instant expiresAt) {
        if (user.getId() != null || user.isEmailVerified()) {
            throw new IllegalArgumentException("A new unverified user is required");
        }
        User saved = users.save(user);
        jdbc.update("""
                INSERT INTO email_verifications(user_id, code_hash, sent_at, expires_at)
                VALUES (?, ?, ?, ?)
                """, saved.getId(), digest, Timestamp.from(now), Timestamp.from(expiresAt));
        return saved;
    }

    @Override
    @Transactional
    public boolean verify(String email, String digest, boolean passwordMatched, Clock clock, int maxAttempts) {
        List<Challenge> rows = lock(email);
        if (rows.isEmpty()) { return false; }
        Instant now = clock.instant();
        Challenge challenge = rows.getFirst();
        if (challenge.verified() || !challenge.active() || challenge.digest() == null
                || !now.isBefore(challenge.expiresAt())
                || challenge.attempts() >= maxAttempts) { return false; }
        boolean codeMatched = MessageDigest.isEqual(digest.getBytes(StandardCharsets.US_ASCII),
                challenge.digest().getBytes(StandardCharsets.US_ASCII));
        if (!codeMatched || !passwordMatched) {
            jdbc.update("UPDATE email_verifications SET failed_attempts = failed_attempts + 1 WHERE user_id = ?", challenge.userId());
            if (challenge.attempts() + 1 >= maxAttempts) {
                notifications.retireCode(NotificationKind.VERIFY_EMAIL, challenge.userId());
            }
            return false;
        }
        jdbc.update("UPDATE users SET email_verified = TRUE WHERE id = ?", challenge.userId());
        jdbc.update("DELETE FROM email_verifications WHERE user_id = ?", challenge.userId());
        notifications.retireCode(NotificationKind.VERIFY_EMAIL, challenge.userId());
        return true;
    }

    @Override
    public Optional<String> passwordHash(String email) {
        return jdbc.queryForList("SELECT password FROM users WHERE email = ?", String.class, email)
                .stream().findFirst();
    }

    @Override
    @Transactional
    public Reissue replace(String email, String digest, Instant now, Instant expiresAt, Duration cooldown) {
        List<Challenge> rows = lock(email);
        if (rows.isEmpty()) { return Reissue.IGNORED; }
        Challenge challenge = rows.getFirst();
        if (challenge.verified() || !challenge.active()) { return Reissue.IGNORED; }
        if (challenge.sentAt() != null && now.isBefore(challenge.sentAt().plus(cooldown))) {
            return Reissue.TOO_SOON;
        }
        jdbc.update("""
                INSERT INTO email_verifications(user_id, code_hash, sent_at, expires_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (user_id) DO UPDATE
                SET code_hash = EXCLUDED.code_hash, sent_at = EXCLUDED.sent_at,
                    expires_at = EXCLUDED.expires_at, failed_attempts = 0
                """, challenge.userId(), digest, Timestamp.from(now), Timestamp.from(expiresAt));
        return Reissue.replaced(challenge.userId());
    }

    private List<Challenge> lock(String email) {
        // Lock the account first, then read the challenge in a separate statement.
        // A joined read could retain a stale challenge snapshot while waiting for this lock.
        var accounts = jdbc.query("SELECT id, email_verified, status FROM users WHERE email = ? FOR UPDATE",
                (row, index) -> new Account(row.getLong("id"), row.getBoolean("email_verified"),
                        "ACTIVE".equals(row.getString("status"))), email);
        if (accounts.isEmpty()) { return List.of(); }
        Account account = accounts.getFirst();
        var challenges = jdbc.query("""
                SELECT code_hash, sent_at, expires_at, failed_attempts
                FROM email_verifications WHERE user_id = ?
                """, (row, index) -> new Challenge(account.id(), account.verified(), account.active(),
                row.getString("code_hash"), instant(row.getTimestamp("sent_at")),
                instant(row.getTimestamp("expires_at")), row.getInt("failed_attempts")), account.id());
        return challenges.isEmpty()
                ? List.of(new Challenge(account.id(), account.verified(), account.active(), null, null, null, 0))
                : challenges;
    }

    private record Account(long id, boolean verified, boolean active) { }

    private Instant instant(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toInstant();
    }

    private record Challenge(long userId, boolean verified, boolean active, String digest,
                             Instant sentAt, Instant expiresAt, int attempts) {
        @Override public String toString() { return "Challenge[REDACTED]"; }
    }
}
