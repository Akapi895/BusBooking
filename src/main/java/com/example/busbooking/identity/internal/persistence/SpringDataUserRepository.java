package com.example.busbooking.identity.internal.persistence;

import com.example.busbooking.identity.internal.domain.UserStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;

public interface SpringDataUserRepository extends JpaRepository<UserEntity, Long> {
    interface UserEmail { Long getId(); String getEmail(); }

    @Query("select u.id as id, u.email as email from UserEntity u where u.id in :ids")
    java.util.List<UserEmail> findEmailsByIdIn(@org.springframework.data.repository.query.Param("ids") java.util.Collection<Long> ids);

    @Query("""
        SELECT new com.example.busbooking.identity.internal.port.UserRepository$Principal(u.id, u.email, r.name, u.tokenVersion,
               CASE WHEN u.totpEnabled = true AND u.totpSecretEncrypted IS NOT NULL THEN true ELSE false END)
          FROM UserEntity u JOIN u.role r
         WHERE u.id = :id AND u.status = com.example.busbooking.identity.internal.domain.UserStatus.ACTIVE
           AND u.emailVerified = true
        """)
    Optional<com.example.busbooking.identity.internal.port.UserRepository.Principal> findActiveVerifiedPrincipal(Long id);

    // NO KEY UPDATE: blocks every other UPDATE of the row but not inserts that reference it (bookings, refresh tokens).
    @Query(value = "SELECT id FROM users WHERE id = :id FOR NO KEY UPDATE", nativeQuery = true)
    Optional<Long> lockById(@Param("id") Long id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update UserEntity u set u.tokenVersion = u.tokenVersion + 1 where u.id = :id")
    int incrementTokenVersion(Long id);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update UserEntity u set u.passwordHash = :hash, u.tokenVersion = u.tokenVersion + 1 "
            + "where u.id = :id and u.status = :status and u.emailVerified = true")
    int changePassword(@Param("id") Long id, @Param("hash") String passwordHash, @Param("status") UserStatus status);

    @Override
    @EntityGraph(attributePaths = "role")
    Optional<UserEntity> findById(Long id);

    @EntityGraph(attributePaths = "role")
    Optional<UserEntity> findByEmail(String email);

    boolean existsByEmail(String email);

    @EntityGraph(attributePaths = "role")

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("update UserEntity u set u.fullName = :name, u.phone = :phone "
            + "where u.id = :id and u.status = :status and u.emailVerified = true")
    int updateProfile(@Param("id") Long id, @Param("name") String fullName,
                      @Param("phone") String phone, @Param("status") UserStatus status);
}
