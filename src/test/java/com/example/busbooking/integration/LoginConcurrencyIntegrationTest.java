package com.example.busbooking.integration;

import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.identity.internal.application.TotpService;
import com.example.busbooking.identity.internal.application.UserService;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.RefreshTokenRepository;
import com.example.busbooking.identity.internal.port.RoleRepository;
import com.example.busbooking.identity.internal.port.TokenProvider;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.port.TotpProvider;
import com.example.busbooking.identity.internal.port.TotpRepository;
import com.example.busbooking.identity.internal.security.Rfc6238TotpProvider;
import com.example.busbooking.notification.api.NotificationCommands;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Login checks the password with no transaction and no pooled connection, then completes in a short transaction
 * that locks the account row and re-checks its security state. Password change follows the same pattern.
 */
@SpringBootTest(properties = "auth.bcrypt.max-concurrent=2")
@ActiveProfiles("test")
class LoginConcurrencyIntegrationTest {
    // SHA-256 + BCrypt hash of "matkhau123", the password of the development seed accounts.
    private static final String PASSWORD = "matkhau123";
    private static final String HASH = "$sha256-bcrypt$$2a$10$QIjKs4EarIlr7XD3wQImAeVXsrgnETS8Olau6J5scWms7kDvfQnL2";

    @Autowired private UserRepository users;
    @Autowired private RoleRepository roles;
    @Autowired private PasswordHasher passwords;
    @Autowired private TokenProvider tokens;
    @Autowired private EmailVerificationService verification;
    @Autowired private RefreshTokenRepository refreshTokens;
    @Autowired private TotpService totp;
    @Autowired private TotpProvider totpProvider;
    @Autowired private TotpRepository totpRepository;
    @Autowired private AuditRecorder audit;
    @Autowired private Clock clock;
    @Autowired private NotificationCommands notifications;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;

    private final String prefix = "login-race-" + UUID.randomUUID().toString().substring(0, 8);

    @AfterEach
    void cleanup() {
        jdbc.update("DELETE FROM users WHERE email LIKE ?", prefix + "%");
    }

    @Test
    void passwordIsCheckedWithoutATransactionOrABoundConnection() {
        String email = account();
        List<Boolean> clean = new ArrayList<>();
        var login = auth(new HookedHasher(passwords, matched -> clean.add(holdsNothing()), hashed -> { }));
        assertThat(login.login(new LoginCommand(email, PASSWORD)).refreshToken()).isNotNull();

        Long id = idOf(email);
        var change = userService(new HookedHasher(passwords, matched -> clean.add(holdsNothing()),
                hashed -> clean.add(holdsNothing())));
        change.changePassword(id, PASSWORD, "BusTrip2026x!");

        assertThat(clean).hasSize(3).containsOnly(true);
    }

    @Test
    void enrollmentChecksPasswordWithoutHoldingDbResourcesAndRejectsStaleProof() {
        for (String update : List.of("password = 'changed'", "token_version = token_version + 1", "status = 'INACTIVE'")) {
            Long id = idOf(account());
            var hasher = new HookedHasher(passwords, matched -> {
                assertThat(matched).isTrue();
                assertThat(holdsNothing()).isTrue();
                jdbc.update("UPDATE users SET " + update + " WHERE id = ?", id);
            }, ignored -> { });
            var service = new TotpService(users, totpRepository, totpProvider, hasher, clock, audit, refreshTokens,
                    notifications, new TransactionTemplate(transactionManager));
            assertThatThrownBy(() -> service.setup(id, 0, PASSWORD, null, "A1B2C3D4E5F6A1B2C3D4E5F6"))
                    .isInstanceOf(InvalidCredentialsException.class);
            assertThat(totpRepository.findByUserId(id).orElseThrow().pendingSecret()).isNull();
        }
    }

    @Test
    void securityChangeBetweenPasswordCheckAndSessionRefusesTheLogin() {
        List<Consumer<Long>> changes = List.of(
                id -> jdbc.update("UPDATE users SET token_version = token_version + 1 WHERE id = ?", id),
                id -> jdbc.update("UPDATE users SET password = ? WHERE id = ?", passwords.hash("Another2026"), id),
                id -> jdbc.update("UPDATE users SET status = 'INACTIVE' WHERE id = ?", id),
                id -> jdbc.update("UPDATE users SET email_verified = FALSE WHERE id = ?", id));
        for (var change : changes) {
            String email = account();
            Long id = idOf(email);
            var login = auth(new HookedHasher(passwords, matched -> change.accept(id), hashed -> { }));
            assertThatThrownBy(() -> login.login(new LoginCommand(email, PASSWORD)))
                    .isInstanceOf(InvalidCredentialsException.class);
            assertThat(sessionsOf(id)).isZero();
        }
    }

    @Test
    void enrollmentInvalidatesPasswordCheckInFlight() {
        String email = account();
        Long id = idOf(email);
        var login = auth(new HookedHasher(passwords, matched -> enableTotp(id), hashed -> { }));
        assertThatThrownBy(() -> login.login(new LoginCommand(email, PASSWORD)))
                .isInstanceOf(InvalidCredentialsException.class);
        assertThat(sessionsOf(id)).isZero();
    }

    @Test
    void oneTotpCodeSentByTwoConcurrentLoginsSucceedsOnce() throws Exception {
        String email = account();
        Long id = idOf(email);
        String secret = enableTotp(id);
        String code = code(secret, 1);
        var bothChecked = new CyclicBarrier(2);
        var login = auth(new HookedHasher(passwords, matched -> await(bothChecked), hashed -> { }));

        List<String> outcomes = race(() -> {
            try { login.login(new LoginCommand(email, PASSWORD, code)); return "session"; }
            catch (InvalidCredentialsException refused) { return "refused"; }
        });

        assertThat(outcomes).containsExactlyInAnyOrder("session", "refused");
        assertThat(sessionsOf(id)).isEqualTo(1);
    }

    @Test
    void twoConcurrentPasswordChangesWithTheSameCurrentPasswordSucceedOnce() throws Exception {
        String email = account();
        Long id = idOf(email);
        int versionBefore = tokenVersionOf(id);
        var bothHashed = new CyclicBarrier(2);
        var change = userService(new HookedHasher(passwords, matched -> { }, hashed -> await(bothHashed)));
        var next = new java.util.concurrent.atomic.AtomicInteger();

        List<String> outcomes = race(() -> {
            try { change.changePassword(id, PASSWORD, "BusTrip2026-" + next.incrementAndGet()); return "changed"; }
            catch (InvalidCredentialsException | InvalidAuthInputException refused) { return "refused"; }
        });

        assertThat(outcomes).containsExactlyInAnyOrder("changed", "refused");
        assertThat(tokenVersionOf(id)).isEqualTo(versionBefore + 1);
    }

    private AuthService auth(PasswordHasher hasher) {
        return new AuthService(users, roles, hasher, tokens, verification, refreshTokens, totp, clock, 604_800L,
                audit, new TransactionTemplate(transactionManager));
    }

    private UserService userService(PasswordHasher hasher) {
        return new UserService(users, hasher, audit, new TransactionTemplate(transactionManager), notifications, clock);
    }

    private String account() {
        String email = prefix + "-" + UUID.randomUUID().toString().substring(0, 6) + "@example.test";
        jdbc.update("""
                INSERT INTO users (full_name, email, password, phone, role_id, status, email_verified)
                VALUES ('Login Race', ?, ?, '0901234567', (SELECT id FROM roles WHERE name = 'ADMIN'), 'ACTIVE', TRUE)
                """, email, HASH);
        return email;
    }

    private String enableTotp(Long id) {
        issueSetupCode(id);
        var enrollment = totp.setup(id, 0, PASSWORD, null, "A1B2C3D4E5F6A1B2C3D4E5F6");
        totp.enable(id, 0, code(enrollment.secret(), 0));
        return enrollment.secret();
    }

    private String code(String secret, long offset) {
        long step = Math.floorDiv(clock.instant().getEpochSecond(), 30) + offset;
        return Rfc6238TotpProvider.generateCode(Rfc6238TotpProvider.decodeBase32(secret), step);
    }

    private Long idOf(String email) {
        return jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
    }

    private int sessionsOf(Long id) {
        return jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Integer.class, id);
    }

    private int tokenVersionOf(Long id) {
        return jdbc.queryForObject("SELECT token_version FROM users WHERE id = ?", Integer.class, id);
    }

    private static boolean holdsNothing() {
        return !TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.getResourceMap().isEmpty();
    }

    private static List<String> race(Callable<String> action) throws Exception {
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(action);
            var second = pool.submit(action);
            return List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS));
        }
    }

    private static void await(CyclicBarrier barrier) {
        try { barrier.await(10, TimeUnit.SECONDS); }
        catch (Exception error) { throw new IllegalStateException("Concurrent test barrier failed", error); }
    }

    /** The real hasher, plus a hook that runs right after each call: between the two login phases. */
    private record HookedHasher(PasswordHasher delegate, Consumer<Boolean> afterMatch, Consumer<String> afterHash)
            implements PasswordHasher {
        @Override public String hash(String rawPassword) {
            String hash = delegate.hash(rawPassword);
            afterHash.accept(hash);
            return hash;
        }

        @Override public boolean matches(String rawPassword, String passwordHash) {
            boolean matched = delegate.matches(rawPassword, passwordHash);
            afterMatch.accept(matched);
            return matched;
        }
    }
    private void issueSetupCode(long userId) {
        jdbc.update("""
                UPDATE users SET totp_setup_code_hash = encode(sha256(convert_to('A1B2C3D4E5F6A1B2C3D4E5F6', 'UTF8')), 'hex'),
                                 totp_setup_code_expires_at = now() + interval '1 day' WHERE id = ?
                """, userId);
    }
}
