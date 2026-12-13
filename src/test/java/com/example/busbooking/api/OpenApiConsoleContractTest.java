package com.example.busbooking.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class OpenApiConsoleContractTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    private ObjectNode generatedSpec() throws Exception {
        var response = mvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse();
        return json.readValue(response.getContentAsByteArray(), ObjectNode.class);
    }

    @Test
    void publishedOpenApiMatchesSpringdoc() throws Exception {
        var generated = generatedSpec();
        var published = json.readValue(Files.readString(Path.of("docs-improvement/openapi.json")), ObjectNode.class);
        // Springdoc builds this list from the host and port of the request.
        generated.remove("servers");
        published.remove("servers");
        Files.writeString(Path.of("target/openapi.actual.json"), generated.toPrettyString());
        assertThat(generated).withFailMessage(
                "OpenAPI drift: compare docs-improvement/openapi.json with target/openapi.actual.json "
                        + "and refresh the published spec (docs-improvement/06-running-guide.md, section 6.6).")
                .isEqualTo(published);
    }

    @Test
    void documentsAuthenticationSuccessBodiesAndRefreshCookies() throws Exception {
        var api = generatedSpec();
        var paths = api.get("paths");
        var schemas = api.get("components").get("schemas");

        for (String path : Set.of("/api/auth/login", "/api/auth/refresh")) {
            var success = paths.get(path).at("/post/responses/200");
            assertThat(success.at("/content/application~1json/schema/$ref").asString())
                    .as(path).isEqualTo("#/components/schemas/LoginResponse");
            assertThat(success.path("headers").has("Set-Cookie")).as(path).isTrue();
        }
        assertRequiredFields(schemas, "LoginResponse", "token", "tokenType", "expiresIn", "refreshExpiresIn", "user");

        var csrf = paths.get("/api/auth/csrf").get("get");
        assertThat(csrf.path("parameters").isEmpty()).isTrue();
        assertThat(csrf.at("/responses/200/content/application~1json/schema/$ref").asString())
                .isEqualTo("#/components/schemas/CsrfResponse");
        assertRequiredFields(schemas, "CsrfResponse", "token");
        assertThat(schemas.at("/CsrfResponse/properties/token/type").asString()).isEqualTo("string");

        var setup = paths.get("/api/auth/2fa/setup").get("post");
        var required = schemas.at("/TotpSetupRequest/required");
        assertThat(required.size()).isEqualTo(1);
        assertThat(required.get(0).asString()).isEqualTo("currentPassword");
        assertThat(schemas.at("/TotpSetupRequest/properties/currentPassword/maxLength").asInt()).isEqualTo(128);
        assertThat(setup.at("/responses/200/content/application~1json/schema/$ref").asString())
                .isEqualTo("#/components/schemas/TotpSetupResponse");
        assertRequiredFields(schemas, "TotpSetupResponse", "secret", "otpauthUri");
    }

    private void assertRequiredFields(JsonNode schemas, String name, String... fields) {
        var schema = schemas.path(name);
        assertThat(schema.path("properties").propertyNames()).as("%s properties", name)
                .containsExactlyInAnyOrder(fields);
        assertThat(json.treeToValue(schema.get("required"), String[].class)).as("%s required", name)
                .containsExactlyInAnyOrder(fields);
    }

    @Test
    void documentsTheTwoRoleConsoleAndAccurateSuccessAndPaginationContracts() throws Exception {
        var api = generatedSpec();
        assertThat(api.toString()).doesNotContain("SUPER_ADMIN");
        var paths = api.get("paths");
        assertThat(paths.has("/api/admin/users/{userId}/role")).isFalse();
        assertThat(paths.has("/api/auth/2fa/disable")).isFalse();
        assertThat(paths.get("/api/auth/2fa").has("get")).isTrue();
        assertThat(paths.get("/api/auth/2fa/setup").get("post").get("requestBody").get("required").asBoolean())
                .isTrue();
        int operations=0;
        for (var path:paths) for (var method:Set.of("get","post","put","delete","patch")) if(path.has(method)) operations++;
        assertThat(operations).isEqualTo(44);
        for (String resource:Set.of("locations","operators","routes","vehicles")) {
            assertThat(paths.get("/api/admin/"+resource).get("post").get("responses").has("201")).isTrue();
        }
        for (String path:Set.of("/api/trips","/api/users/me/bookings","/api/admin/bookings", "/api/admin/audit-logs", "/api/admin/trips")) {
            assertThat(paths.get(path).get("get").get("responses").get("200").get("headers").has("X-Total-Count")).isTrue();
        }
        assertThat(api.get("components").get("schemas").get("RegisterRequest").get("required").toString())
                .contains("fullName","email","password","phone");
    }
}
