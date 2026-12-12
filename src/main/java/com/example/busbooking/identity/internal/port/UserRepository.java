package com.example.busbooking.identity.internal.port;

import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.domain.User;
import java.util.Optional;

public interface UserRepository {
    record Principal(long id, String email, RoleName role, int tokenVersion) {}

    Optional<Principal> findActiveVerifiedPrincipal(Long id);
    Optional<User> findById(Long id);
    /** Email addresses by user ID; unknown IDs are absent from the result. */
    java.util.Map<Long, String> emailsOf(java.util.Collection<Long> ids);
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
    User save(User user);
    Optional<User> updateProfile(Long userId, String fullName, String phone);
    void revokeTokens(Long userId);
    /** Stores a new hash and revokes earlier tokens; false when the account is no longer active and verified. */
    boolean changePassword(Long userId, String passwordHash);
}
