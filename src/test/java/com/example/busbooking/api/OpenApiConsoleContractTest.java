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
                        + "and refresh the published spec (docs-improvement/05-api-design.md, section 5.5).")
                .isEqualTo(published);
    }

    @Test
    void tripSearchDocumentsFullAndCompactObjects() throws Exception {
        var operation = generatedSpec().at("/paths/~1api~1trips/get");
        assertThat(operation.get("parameters").toString()).contains("compact");
        var items = operation.at("/responses/200/content/application~1json/schema/items");
        assertThat(items.get("type").asString()).isEqualTo("object");
        assertThat(items.get("anyOf").toString()).contains("#/components/schemas/TripView",
                "#/components/schemas/TripListItem");
    }

    @Test
    void publicLocationsDocumentValidatorsAndBodylessRevalidation() throws Exception {
        var operation = generatedSpec().at("/paths/~1api~1locations/get");
        assertThat(operation.get("parameters").toString()).contains("If-None-Match");
        for (String code : Set.of("200", "304")) {
            assertThat(operation.at("/responses/" + code + "/headers/ETag/schema/type").asString())
                    .isEqualTo("string");
        }
        assertThat(operation.at("/responses/200/content/*~1*/schema/items/$ref").asString())
                .isEqualTo("#/components/schemas/LocationResponse");
        assertThat(operation.at("/responses/304").has("content")).isFalse();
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
    void cookieSessionRequiresBothCsrfCredentialsAndLogoutAlsoAcceptsBearerAlone() throws Exception {
        var api = generatedSpec();
        var schemes = api.at("/components/securitySchemes");
        for (var cookie : Set.of("refreshCookie", "csrfCookie")) {
            assertThat(schemes.path(cookie).path("type").asString()).isEqualTo("apiKey");
            assertThat(schemes.path(cookie).path("in").asString()).isEqualTo("cookie");
        }
        assertThat(schemes.at("/refreshCookie/name").asString()).isEqualTo("busbooking-refresh");
        assertThat(schemes.at("/csrfCookie/name").asString()).isEqualTo("busbooking-csrf");
        assertThat(schemes.at("/csrfHeader/in").asString()).isEqualTo("header");
        assertThat(schemes.at("/csrfHeader/name").asString()).isEqualTo("X-XSRF-TOKEN");

        var cookieSession = json.readTree("""
                {"refreshCookie": [], "csrfCookie": [], "csrfHeader": []}
                """);
        var bearer = json.readTree("""
                {"bearerAuth": []}
                """);
        var paths = api.get("paths");
        assertThat(paths.get("/api/auth/refresh").at("/post/security").values())
                .containsExactly(cookieSession);
        assertThat(paths.get("/api/auth/logout").at("/post/security").values())
                .containsExactlyInAnyOrder(bearer, cookieSession);
    }

    @Test
    void rateLimitResponsesMatchIpAndAccountLimits() throws Exception {
        var paths = generatedSpec().get("paths");
        var limited = Set.of("register", "login", "refresh", "verify-email", "resend-verification",
                "forgot-password", "reset-password", "2fa/setup", "2fa/enable");
        for (var endpoint : limited) {
            assertRateLimitResponses(paths.get("/api/auth/" + endpoint).get("post"), true);
        }
        assertRateLimitResponses(paths.get("/api/users/me/password").get("put"), true);
        assertRateLimitResponses(paths.get("/api/auth/logout").get("post"), false);
        for (var endpoint : Set.of("me", "csrf", "2fa")) {
            assertRateLimitResponses(paths.get("/api/auth/" + endpoint).get("get"), false);
        }
    }

    private void assertRateLimitResponses(JsonNode operation, boolean limited) {
        for (String status : Set.of("429", "503")) {
            var response = operation.path("responses").path(status);
            assertThat(response.isMissingNode()).as("%s HTTP %s", operation.get("operationId"), status)
                    .isEqualTo(!limited);
            if (limited) {
                assertThat(response.at("/headers/Retry-After/schema/type").asString()).isEqualTo("integer");
                assertThat(response.path("content").toString()).contains("#/components/schemas/ErrorResponse");
            }
        }
    }

    @Test
    void errorContractsCoverAuthorizationAndResourceLookupsWithoutHidingSuccess() throws Exception {
        var api = generatedSpec();
        var paths = api.get("paths");
        for (String path : paths.propertyNames()) {
            var item = paths.get(path);
            for (String verb : Set.of("get", "post", "put", "delete")) {
                if (!item.has(verb)) continue;
                var operation = item.get(verb);
                var responses = operation.get("responses");
                assertThat(responses.propertyNames()).as("%s %s", verb, path)
                        .anyMatch(code -> code.startsWith("2"));
                if (operation.path("security").toString().contains("bearerAuth")) {
                    assertThat(responses.has("401")).as("%s %s", verb, path).isTrue();
                }
                if (path.startsWith("/api/admin/")) {
                    assertThat(responses.at("/403/$ref").asString()).isEqualTo("#/components/responses/AdminRequired");
                }
                if (path.contains("{")) assertThat(responses.has("404")).as("%s %s", verb, path).isTrue();
                for (var response : responses) {
                    if (!response.has("$ref")) continue;
                    var resolved = api.at(response.get("$ref").asString().substring(1));
                    assertThat(resolved.at("/content/application~1json/schema/$ref").asString())
                            .isEqualTo("#/components/schemas/ErrorResponse");
                }
            }
        }
        assertThat(paths.get("/api/bookings/{bookingId}").at("/get/responses/404/$ref").asString())
                .isEqualTo("#/components/responses/BookingNotFound");
        assertThat(paths.get("/api/bookings").at("/post/responses/404/$ref").asString())
                .isEqualTo("#/components/responses/NotFound");
        assertThat(paths.get("/api/admin/trips").at("/post/responses/409/$ref").asString())
                .isEqualTo("#/components/responses/TripConflict");
        assertThat(paths.get("/api/trips").at("/get/responses").has("401")).isFalse();
        assertThat(paths.get("/api/auth/2fa/setup").at("/post/responses/403/$ref").asString())
                .isEqualTo("#/components/responses/AdminEnrollment");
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
        assertThat(paths.get("/api/bookings").at("/post/responses/503/headers/Retry-After/schema/type").asString())
                .isEqualTo("integer");
        assertThat(paths.get("/api/trips").at("/get/responses/503/headers/Retry-After/schema/type").asString())
                .isEqualTo("integer");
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
