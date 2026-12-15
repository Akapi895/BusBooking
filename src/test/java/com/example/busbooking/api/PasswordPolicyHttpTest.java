package com.example.busbooking.api;

import com.example.busbooking.identity.internal.security.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PasswordPolicyHttpTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired ObjectMapper json;
    private Long userId;
    private String email;

    @BeforeEach
    void setup() {
        email = "policy_" + UUID.randomUUID() + "@example.com";
        userId = jdbc.queryForObject("""
                INSERT INTO users (full_name, email, password, phone, role_id, status, email_verified)
                SELECT 'Policy Test', ?, 'unchanged-hash', '0901234567', id, 'ACTIVE', TRUE
                FROM roles WHERE name = 'USER' RETURNING id
                """, Long.class, email);
    }

    @AfterEach
    void cleanup() { jdbc.update("DELETE FROM users WHERE id = ?", userId); }

    @ParameterizedTest
    @ValueSource(strings = {"Abcdefg!", "elevenchars", "qwerty123456", "Password1234"})
    void allPasswordCreationEndpointsRejectEachMissingCondition(String password) throws Exception {
        mvc.perform(post("/api/auth/register").contentType(APPLICATION_JSON).content(json.writeValueAsString(
                        Map.of("fullName", "Policy Test", "email", "new_" + email,
                                "phone", "0901234567", "password", password))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.password").exists());
        mvc.perform(post("/api/auth/reset-password").contentType(APPLICATION_JSON).content(json.writeValueAsString(
                        Map.of("email", email, "code", "12345678", "newPassword", password))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.newPassword").exists());
        mvc.perform(put("/api/users/me/password").header("Authorization", "Bearer " + jwt.issue(userId).value())
                        .contentType(APPLICATION_JSON).content(json.writeValueAsString(
                                Map.of("currentPassword", "OldPassword1!", "newPassword", password))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.details.newPassword").exists());
        assertThat(jdbc.queryForObject("SELECT password FROM users WHERE id = ?", String.class, userId))
                .isEqualTo("unchanged-hash");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM users WHERE email = ?", Long.class, "new_" + email))
                .isZero();
    }
}
