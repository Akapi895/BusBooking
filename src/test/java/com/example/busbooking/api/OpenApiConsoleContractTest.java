package com.example.busbooking.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import java.util.Set;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class OpenApiConsoleContractTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Test
    void documentsTheTwoRoleConsoleAndAccurateSuccessAndPaginationContracts() throws Exception {
        String body=mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("SUPER_ADMIN");
        var api=json.readTree(body); var paths=api.get("paths");
        assertThat(paths.has("/api/admin/users/{userId}/role")).isFalse();
        assertThat(paths.has("/api/auth/2fa/disable")).isFalse();
        assertThat(paths.get("/api/auth/2fa").has("get")).isTrue();
        assertThat(paths.get("/api/auth/2fa/setup").get("post").get("requestBody").get("required").asBoolean())
                .isTrue();
        int operations=0;
        for (var path:paths) for (var method:Set.of("get","post","put","delete","patch")) if(path.has(method)) operations++;
        assertThat(operations).isEqualTo(43);
        for (String resource:Set.of("locations","operators","routes","vehicles")) {
            assertThat(paths.get("/api/admin/"+resource).get("post").get("responses").has("201")).isTrue();
        }
        for (String path:Set.of("/api/trips","/api/users/me/bookings","/api/admin/bookings", "/api/admin/audit-logs")) {
            assertThat(paths.get(path).get("get").get("responses").get("200").get("headers").has("X-Total-Count")).isTrue();
        }
        assertThat(api.get("components").get("schemas").get("RegisterRequest").get("required").toString())
                .contains("fullName","email","password","phone");
    }
}
