package com.example.busbooking.identity.internal.persistence;

import com.example.busbooking.identity.internal.domain.DuplicateEmailException;
import com.example.busbooking.identity.internal.domain.Role;
import com.example.busbooking.identity.internal.domain.User;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.domain.UserStatus;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.jdbc.core.JdbcTemplate;
import com.example.busbooking.identity.internal.domain.RoleName;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import jakarta.persistence.EntityManager;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

@Component
@Transactional(readOnly = true)
public class UserRepositoryAdapter implements UserRepository {
    private final SpringDataUserRepository repository;
    private final UserPersistenceMapper mapper;
    private final EntityManager entityManager;
    private final JdbcTemplate jdbc;

    public UserRepositoryAdapter(SpringDataUserRepository repository, UserPersistenceMapper mapper,
                                 EntityManager entityManager, JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.repository = repository;
        this.mapper = mapper;
        this.entityManager = entityManager;
    }

    @Override
    @Transactional(propagation = Propagation.SUPPORTS, readOnly = true)
    public Optional<Principal> findActiveVerifiedPrincipal(Long id) {
        // Every authenticated request passes here, including requests waiting for a hot trip.
        // Read the current role and revocation version in one statement without opening a JPA transaction.
        return jdbc.query("""
                SELECT u.id, u.email, r.name, u.token_version,
                       u.totp_enabled AND u.totp_secret_encrypted IS NOT NULL AS enrolled
                  FROM users u JOIN roles r ON r.id = u.role_id
                 WHERE u.id = ? AND u.status = 'ACTIVE' AND u.email_verified
                """, (row, i) -> new Principal(row.getLong("id"), row.getString("email"),
                RoleName.valueOf(row.getString("name")), row.getInt("token_version"), row.getBoolean("enrolled")),
                id).stream().findFirst();
    }

    @Override
    public Optional<User> findById(Long id) {
        return repository.findById(id).map(mapper::toDomain);
    }

    @Override
    public java.util.Map<Long, String> emailsOf(java.util.Collection<Long> ids) {
        if (ids.isEmpty()) return java.util.Map.of();
        var emails = new java.util.HashMap<Long, String>();
        repository.findEmailsByIdIn(ids).forEach(row -> emails.put(row.getId(), row.getEmail()));
        return emails;
    }

    @Override
    public Optional<User> findByEmail(String email) {
        return repository.findByEmail(normalizeEmail(email)).map(mapper::toDomain);
    }

    @Override
    public boolean existsByEmail(String email) {
        return repository.existsByEmail(normalizeEmail(email));
    }

    @Override
    @Transactional
    public void revokeTokens(Long userId) {
        repository.incrementTokenVersion(userId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<User> lockForUpdate(Long id) {
        if (repository.lockById(id).isEmpty()) return Optional.empty();
        // Read after the lock is granted: under READ COMMITTED this sees the last committed state of the row, not a
        // copy cached earlier in this persistence context.
        entityManager.flush();
        entityManager.clear();
        return repository.findById(id).map(mapper::toDomain);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<User> lockForLogin(Long id) {
        // Login writes through JDBC. Leave the account outside the persistence context at commit.
        return jdbc.query("""
                SELECT u.id, u.full_name, u.email, u.password, u.phone, r.id AS role_id, r.name AS role_name,
                       u.status, u.email_verified, u.created_at, u.updated_at, u.token_version
                  FROM users u JOIN roles r ON r.id = u.role_id
                 WHERE u.id = ? FOR NO KEY UPDATE OF u
                """, (row, index) -> new User(
                row.getLong("id"), row.getString("full_name"), row.getString("email"),
                row.getString("password"), row.getString("phone"),
                new Role(row.getLong("role_id"), RoleName.valueOf(row.getString("role_name"))),
                UserStatus.valueOf(row.getString("status")), row.getBoolean("email_verified"),
                row.getTimestamp("created_at").toInstant(), row.getTimestamp("updated_at").toInstant(),
                row.getInt("token_version")), id).stream().findFirst();
    }

    @Override
    @Transactional
    public boolean changePassword(Long userId, String passwordHash) {
        return repository.changePassword(userId, passwordHash, UserStatus.ACTIVE) == 1;
    }

    @Override
    @Transactional
    public Optional<User> updateProfile(Long userId, String fullName, String phone) {
        if (repository.updateProfile(userId, fullName, phone, UserStatus.ACTIVE) == 0) {
            return Optional.empty();
        }
        return repository.findById(userId).map(mapper::toDomain);
    }

    @Override
    @Transactional
    public int deleteStaleUnverified(Instant cutoff, int limit) {
        // SKIP LOCKED: every replica runs this job.
        return jdbc.update("""
                DELETE FROM users WHERE id IN (
                    SELECT id FROM users
                     WHERE NOT email_verified AND created_at < ?
                     ORDER BY created_at, id LIMIT ? FOR UPDATE SKIP LOCKED
                )
                """, Timestamp.from(cutoff), limit);
    }

    @Override
    @Transactional
    public User save(User user) {
        try {
            UserEntity saved = repository.saveAndFlush(mapper.toEntity(user));
            // Timestamps are owned by PostgreSQL defaults/trigger. Reload after flush.
            entityManager.refresh(saved);
            return mapper.toDomain(saved);
        } catch (DataIntegrityViolationException exception) {
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof ConstraintViolationException constraint
                        && "23505".equals(constraint.getSQLState())
                        && "uk_users_email".equals(constraint.getConstraintName())) {
                    throw new DuplicateEmailException();
                }
            }
            throw exception;
        }
    }

    private String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }
}
