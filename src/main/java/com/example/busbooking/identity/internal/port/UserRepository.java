package com.example.busbooking.identity.internal.port;

import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.domain.User;
import java.time.Instant;
import java.util.Optional;

public interface UserRepository {
    record Principal(long id, String email, RoleName role, int tokenVersion, boolean twoFactorEnabled) {}

    Optional<Principal> findActiveVerifiedPrincipal(Long id);
    Optional<User> findById(Long id);
    /** Email addresses by user ID; unknown IDs are absent from the result. */
    java.util.Map<Long, String> emailsOf(java.util.Collection<Long> ids);
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    User save(User user);
    Optional<User> updateProfile(Long userId, String fullName, String phone);
    void revokeTokens(Long userId);
    /**
     * Re-reads the account and locks its row ({@code FOR NO KEY UPDATE}) until the caller's transaction ends, so
     * password, token version, status and 2FA cannot change underneath it. Must run inside a transaction.
     */
    Optional<User> lockForUpdate(Long id);
    /** Lock and read the current login state without loading a managed entity. */
    Optional<User> lockForLogin(Long id);
    /** Stores a new hash and revokes earlier tokens; false when the account is no longer active and verified. */
    boolean changePassword(Long userId, String passwordHash);
    /** Deletes up to {@code limit} accounts never verified and created before {@code cutoff}; returns the count. */
    int deleteStaleUnverified(Instant cutoff, int limit);
}
