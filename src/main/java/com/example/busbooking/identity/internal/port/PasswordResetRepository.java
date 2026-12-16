package com.example.busbooking.identity.internal.port;

import com.example.busbooking.identity.internal.port.EmailVerificationRepository.Reissue;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

public interface PasswordResetRepository {
    /** REPLACED only for an active account (verified or not) outside the cooldown. */
    Reissue issue(String email, String digest, Instant now, Instant expiresAt, Duration cooldown);
    /** On a matching code, stores the hash, marks the email verified, revokes earlier tokens and consumes the code. */
    boolean reset(String email, String digest, String passwordHash, Clock clock, int maxAttempts);
}
