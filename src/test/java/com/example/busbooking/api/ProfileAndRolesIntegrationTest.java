package com.example.busbooking.api;

import com.example.busbooking.identity.internal.application.AuthService;
import com.example.busbooking.notification.internal.EmailVerificationSender;
import com.example.busbooking.identity.internal.application.EmailVerificationService;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.identity.internal.application.LoginCommand;
import com.example.busbooking.identity.internal.application.RegisterCommand;
import com.example.busbooking.identity.internal.domain.RoleName;
import com.example.busbooking.identity.internal.port.RoleRepository;
import com.example.busbooking.identity.internal.domain.User;
import com.example.busbooking.identity.internal.port.UserRepository;
import com.example.busbooking.identity.internal.application.VerifyEmailCommand;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.*;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"auth.rate-limit.login-limit=500", "auth.rate-limit.login-account-limit=500", "auth.rate-limit.verify-limit=500"})
@ActiveProfiles("test")
@AutoConfigureMockMvc
@Import(ProfileAndRolesIntegrationTest.AdminFixture.class)
class ProfileAndRolesIntegrationTest {
    private static final String EMPLOYEE = "phase4.employee@example.com";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired AuthService auth;
    @Autowired EmailVerificationService verification;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean EmailVerificationSender sender;
    private final Map<String, String> codes = new ConcurrentHashMap<>();

    @BeforeEach
    void setup() {
        cleanup();
        doAnswer(call -> { codes.put(call.getArgument(0), call.getArgument(1)); return null; })
                .when(sender).send(anyString(), anyString(), any());
    }
    @AfterEach
    void cleanup() { jdbc.update("DELETE FROM users WHERE email LIKE 'phase4.%@example.com'"); }

    @Test
    void readsAndUpdatesOwnProfileWithExistingJwtAndMatchingAuthMe() throws Exception {
        String token = userToken(EMPLOYEE);
        var original = users.findByEmail(EMPLOYEE).orElseThrow();
        profile(token).andExpect(status().isOk()).andExpect(jsonPath("$.email").value(EMPLOYEE));
        putProfile(token, Map.of("fullName", " Hoang Updated ", "phone", "+84912345678"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Hoang Updated"))
                .andExpect(jsonPath("$.phone").value("0912345678"))
                .andExpect(jsonPath("$.emailVerified").value(true))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(get("/api/auth/me").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fullName").value("Hoang Updated"));
        var updated = users.findById(original.getId()).orElseThrow();
        assertThat(updated.getPasswordHash()).isEqualTo(original.getPasswordHash());
        assertThat(updated.getRole().getName()).isEqualTo(RoleName.USER);
        assertThat(updated.getCreatedAt()).isEqualTo(original.getCreatedAt());
        assertThat(updated.getUpdatedAt()).isAfterOrEqualTo(original.getUpdatedAt());
    }

    @Test
    void changePasswordChecksTheCurrentPasswordAndRevokesEveryEarlierToken() throws Exception {
        String token = userToken(EMPLOYEE);
        putPassword(token, Map.of("currentPassword", "Wrong-pass1", "newPassword", "NewPassword456"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.currentPassword").exists());
        putPassword(token, Map.of("currentPassword", "BusTrip2026", "newPassword", "BusTrip2026"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.newPassword").exists());
        putPassword(token, Map.of("currentPassword", "BusTrip2026", "newPassword", "short"))
                .andExpect(status().isBadRequest());
        putPassword(token, Map.of("currentPassword", "BusTrip2026", "newPassword", "NewPassword456"))
                .andExpect(status().isNoContent());
        profile(token).andExpect(status().isUnauthorized());
        assertThatThrownBy(() -> auth.login(new LoginCommand(EMPLOYEE, "BusTrip2026")))
                .isInstanceOf(InvalidCredentialsException.class);
        String fresh = auth.login(new LoginCommand(EMPLOYEE, "NewPassword456")).token().value();
        profile(fresh).andExpect(status().isOk());
        mvc.perform(put("/api/users/me/password").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsBytes(Map.of("currentPassword", "x", "newPassword", "NewPassword789"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void rejectsMissingInvalidAndPrivilegedFieldsWithoutChangingProfile() throws Exception {
        String token = userToken(EMPLOYEE);
        for (String field : List.of("id", "role", "status", "email", "password", "emailVerified", "createdAt", "updatedAt")) {
            var body = new HashMap<String, Object>(Map.of("fullName", "Changed", "phone", "0901234567"));
            body.put(field, "SUPER_ADMIN");
            putProfile(token, body).andExpect(status().isBadRequest());
        }
        putProfile(token, Map.of("fullName", "Changed")).andExpect(status().isBadRequest());
        putProfile(token, Map.of("fullName", " ", "phone", "0901234567")).andExpect(status().isBadRequest());
        putProfile(token, Map.of("fullName", "Changed", "phone", "+14155552671")).andExpect(status().isBadRequest());
        assertThat(users.findByEmail(EMPLOYEE).orElseThrow().getFullName()).isEqualTo("Hoang");
    }

    @Test
    void queryIdDoesNotSelectAnotherAccountAndMissingJwtIs401() throws Exception {
        String token = userToken(EMPLOYEE);
        userToken("phase4.other@example.com");
        long other = users.findByEmail("phase4.other@example.com").orElseThrow().getId();
        mvc.perform(get("/api/users/me").param("id", Long.toString(other)).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(EMPLOYEE))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/users/me").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void dedicatedProfileUpdateDoesNotOverwriteConcurrentRoleOrReviveAnIneligibleUser() {
        userToken(EMPLOYEE);
        User stale = users.findByEmail(EMPLOYEE).orElseThrow();
        jdbc.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'ADMIN') WHERE id = ?", stale.getId());
        User updated = users.updateProfile(stale.getId(), "Updated", "0912345678").orElseThrow();
        assertThat(updated.getRole().getName()).isEqualTo(RoleName.ADMIN);
        assertThat(updated.getPasswordHash()).isEqualTo(stale.getPasswordHash());
        assertThat(updated.isEmailVerified()).isTrue();
        jdbc.update("UPDATE users SET status = 'INACTIVE' WHERE id = ?", stale.getId());
        assertThat(users.updateProfile(stale.getId(), "Should not persist", "0901234567")).isEmpty();
        jdbc.update("UPDATE users SET status = 'ACTIVE', email_verified = FALSE WHERE id = ?", stale.getId());
        assertThat(users.updateProfile(stale.getId(), "Should not persist", "0901234567")).isEmpty();
        assertThat(users.findById(stale.getId()).orElseThrow().getFullName()).isEqualTo("Updated");
    }

    @Test
    void adminIsGrantedOutsideTheApiAndAnExistingJwtSeesEachRoleChange() throws Exception {
        String token = userToken(EMPLOYEE);
        long id = users.findByEmail(EMPLOYEE).orElseThrow().getId();
        admin(token).andExpect(status().isForbidden());
        jdbc.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'ADMIN') WHERE id = ?", id);
        admin(token).andExpect(status().isOk());
        profile(token).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
        jdbc.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'USER') WHERE id = ?", id);
        admin(token).andExpect(status().isForbidden());
    }

    @Test
    void thereIsNoRoleChangeApiAndNoThirdRole() throws Exception {
        String token = userToken(EMPLOYEE);
        long id = users.findByEmail(EMPLOYEE).orElseThrow().getId();
        jdbc.update("UPDATE users SET role_id = (SELECT id FROM roles WHERE name = 'ADMIN') WHERE id = ?", id);
        mvc.perform(put("/api/admin/users/" + id + "/role").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("role", "USER"))))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForList("SELECT name FROM roles ORDER BY name", String.class)).containsExactly("ADMIN", "USER");
        assertThatThrownBy(() -> jdbc.update("INSERT INTO roles (name) VALUES ('SUPER_ADMIN')"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }

    private String userToken(String email) {
        auth.register(registration(email));
        verification.verify(new VerifyEmailCommand(email, codes.get(email)));
        return auth.login(new LoginCommand(email, "BusTrip2026")).token().value();
    }
    private RegisterCommand registration(String email) { return new RegisterCommand("Hoang", email, "BusTrip2026", "0901234567"); }
    private ResultActions profile(String token) throws Exception { return mvc.perform(get("/api/users/me").header("Authorization", "Bearer " + token)); }
    private ResultActions admin(String token) throws Exception { return mvc.perform(get("/api/admin/phase4-check").header("Authorization", "Bearer " + token)); }
    private ResultActions putProfile(String token, Object body) throws Exception {
        return mvc.perform(put("/api/users/me").header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)));
    }
    private ResultActions putPassword(String token, Object body) throws Exception {
        return mvc.perform(put("/api/users/me/password").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)));
    }
    private ResultActions postJson(String path, Object body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(body)));
    }
    private List<String> parallel(Callable<String> operation) throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var start = new CyclicBarrier(2);
        Callable<String> timed = () -> { start.await(5, TimeUnit.SECONDS); return operation.call(); };
        try {
            var first = executor.submit(timed); var second = executor.submit(timed);
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        } finally { executor.shutdownNow(); executor.awaitTermination(5, TimeUnit.SECONDS); }
    }
    @RestController
    static class AdminFixture {
        @GetMapping("/api/admin/phase4-check") Map<String, String> check() { return Map.of("result", "ok"); }
    }
}
