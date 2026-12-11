package com.example.busbooking.business.port.repository;

import java.time.Instant;
import java.util.Optional;

public interface RefreshTokenRepository {
    enum Status { VALID, REUSED, INVALID }

    record ConsumeResult(Status status, int tokenVersion, Instant expiresAt) {
        public static ConsumeResult valid(int tokenVersion, Instant expiresAt) {
            return new ConsumeResult(Status.VALID, tokenVersion, expiresAt);
        }
        public static ConsumeResult reused(int tokenVersion) {
            return new ConsumeResult(Status.REUSED, tokenVersion, null);
        }
        public static ConsumeResult invalid() {
            return new ConsumeResult(Status.INVALID, 0, null);
        }
    }

    void save(String tokenHash, Long userId, int tokenVersion, Instant createdAt, Instant expiresAt);

    /** Locks the user before any refresh-token mutation. Requires a surrounding write transaction. */
    Optional<Long> lockOwner(String tokenHash);
    ConsumeResult consume(String tokenHash, Instant now);

    void revokeAllForUser(Long userId, Instant now);

    void deleteExpired(Instant cutoff);
}
