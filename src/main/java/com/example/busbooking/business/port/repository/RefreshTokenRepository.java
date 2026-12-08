package com.example.busbooking.business.port.repository;

import java.time.Instant;

public interface RefreshTokenRepository {
    enum Status { VALID, REUSED, INVALID }

    record ConsumeResult(Status status, Long userId, int tokenVersion) {
        public static ConsumeResult valid(Long userId, int tokenVersion) {
            return new ConsumeResult(Status.VALID, userId, tokenVersion);
        }

        public static ConsumeResult reused(Long userId) {
            return new ConsumeResult(Status.REUSED, userId, 0);
        }

        public static ConsumeResult invalid() {
            return new ConsumeResult(Status.INVALID, null, 0);
        }
    }

    void save(String tokenHash, Long userId, int tokenVersion, Instant createdAt, Instant expiresAt);

    ConsumeResult consume(String tokenHash, Instant now);

    void revokeAllForUser(Long userId, Instant now);

    void deleteExpired(Instant cutoff);
}
