package com.example.busbooking.identity.internal.port;

import com.example.busbooking.identity.internal.domain.User;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

public interface EmailVerificationRepository {
    User createPending(User user, String digest, Instant now, Instant expiresAt);
    // Read the clock after acquiring the account lock, not before waiting for it.
    // A wrong code and a wrong password are the same failed attempt.
    boolean verify(String email, String digest, boolean passwordMatched, Clock clock, int maxAttempts);
    Optional<String> passwordHash(String email);
    Reissue replace(String email, String digest, Instant now, Instant expiresAt, Duration cooldown);

    enum ResendResult { REPLACED, IGNORED, TOO_SOON }

    /** The outcome of issuing a new code; userId is set only when the code was REPLACED. */
    record Reissue(ResendResult result, Long userId) {
        public static final Reissue IGNORED = new Reissue(ResendResult.IGNORED, null);
        public static final Reissue TOO_SOON = new Reissue(ResendResult.TOO_SOON, null);

        public static Reissue replaced(long userId) { return new Reissue(ResendResult.REPLACED, userId); }
    }
}
