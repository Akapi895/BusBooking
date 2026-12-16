package com.example.busbooking.api;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import static org.assertj.core.api.Assertions.*;
import static org.awaitility.Awaitility.await;

// Opt-in: requires PostgreSQL test database and local Mailpit SMTP:1025 / API:8025.
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"server.address=127.0.0.1", "spring.mail.host=127.0.0.1",
                "auth.email-outbox.enabled=true",
                "auth.email-outbox.secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXowMTIzNDU=",
                "auth.rate-limit.register-limit=30"})
@ActiveProfiles("test")
@DirtiesContext
class AuthLiveHttpSmokeIT {
    @Value("${local.server.port}") int port;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    @EnabledIfSystemProperty(named = "mailpit.burst", matches = "true")
    void measuresFromRegistrationRequestToSmtpAcceptance() throws Exception {
        String prefix = "http." + UUID.randomUUID() + ".";
        var started = new HashMap<String, Instant>();
        try (var client = HttpClient.newHttpClient()) {
            for (int i = 0; i < 20; i++) {
                String email = prefix + i + "@example.com";
                started.put(email, Instant.now());
                assertThat(post(client, "/api/auth/register", Map.of("fullName", "HTTP Test",
                        "email", email, "password", "SmokeBusTrip2026!", "phone", "0901234567"))
                        .statusCode()).isEqualTo(202);
            }
            var durations = await().atMost(Duration.ofSeconds(65)).until(() -> jdbc.query("""
                    SELECT u.email, j.finished_at FROM users u
                    JOIN notification_jobs j ON j.supersede_key = 'verify-email:' || u.id
                    WHERE u.email LIKE ? AND j.finished_at IS NOT NULL
                    """, (rs, i) -> Duration.between(started.get(rs.getString(1)), rs.getTimestamp(2).toInstant()),
                    prefix + "%"), results -> results.size() == started.size());
            var inbox = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:8025/api/v1/messages?limit=200"))
                    .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
            var recipients = new ArrayList<String>();
            for (var message : json.readTree(inbox.body()).get("messages")) {
                String email = message.get("To").get(0).get("Address").asString();
                if (email.startsWith(prefix)) recipients.add(email);
            }
            assertThat(recipients).containsExactlyInAnyOrderElementsOf(started.keySet());
            durations.sort(Comparator.naturalOrder());
            var p95 = durations.get((int) Math.ceil(durations.size() * 0.95) - 1);
            System.out.println("HTTP registration to SMTP p95_ms=" + p95.toMillis() + " n=" + durations.size());
            assertThat(p95).isPositive().isLessThanOrEqualTo(Duration.ofMinutes(1));
        } finally {
            jdbc.update("DELETE FROM users WHERE email LIKE ?", prefix + "%");
        }
    }

    @Test
    void registersThroughRealHttpRetrievesOtpFromMailpitAndUsesJwt() throws Exception {
        String email = "live.phase3." + UUID.randomUUID() + "@example.com";
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            var register = post(client, "/api/auth/register", Map.of("fullName", "Hoang HTTP Smoke",
                    "email", email, "password", "SmokeBusTrip2026!", "phone", "0901234567"));
            assertThat(register.statusCode()).isEqualTo(202);
            assertThat(json.readTree(register.body()).get("message").asString()).isNotBlank();
            var denied = post(client, "/api/auth/login", Map.of("email", email, "password", "SmokeBusTrip2026!"));
            assertThat(denied.statusCode()).isEqualTo(403);
            assertThat(json.readTree(denied.body()).get("error").asString()).isEqualTo("EMAIL_NOT_VERIFIED");

            await().atMost(Duration.ofSeconds(15)).until(() -> jdbc.queryForObject("""
                    SELECT EXISTS(SELECT 1 FROM notification_jobs j JOIN users u
                    ON j.supersede_key = 'verify-email:' || u.id WHERE u.email = ? AND j.finished_at IS NOT NULL)
                    """, Boolean.class, email));
            var inbox = client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:8025/api/v1/messages"))
                    .timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(inbox.statusCode()).isEqualTo(200);
            String code = null;
            for (var message : json.readTree(inbox.body()).get("messages")) {
                for (var recipient : message.get("To")) {
                    if (email.equals(recipient.get("Address").asString())) {
                        var matcher = Pattern.compile("(?<![0-9])[0-9]{8}(?![0-9])").matcher(message.get("Snippet").asString());
                        if (matcher.find()) { code = matcher.group(); }
                    }
                }
            }
            assertThat(code).as("OTP delivered to the local Mailpit inbox").isNotNull();
            assertThat(post(client, "/api/auth/verify-email", Map.of("email", email, "code", code, "password", "SmokeBusTrip2026!")).statusCode()).isEqualTo(204);
            var login = post(client, "/api/auth/login", Map.of("email", email, "password", "SmokeBusTrip2026!"));
            assertThat(login.statusCode()).isEqualTo(200);
            String token = json.readTree(login.body()).get("token").asString();
            var me = client.send(HttpRequest.newBuilder(url("/api/auth/me"))
                    .header("Authorization", "Bearer " + token).timeout(Duration.ofSeconds(5)).GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(me.statusCode()).isEqualTo(200);
            assertThat(json.readTree(me.body()).get("email").asString()).isEqualTo(email);
            assertThat(json.readTree(me.body()).get("emailVerified").asBoolean()).isTrue();
            assertThat(me.headers().firstValue("Set-Cookie")).isEmpty();
        } finally {
            jdbc.update("DELETE FROM users WHERE email = ?", email);
        }
    }

    private URI url(String path) { return URI.create("http://127.0.0.1:" + port + path); }
    private HttpResponse<String> post(HttpClient client, String path, Object body) throws Exception {
        return client.send(HttpRequest.newBuilder(url(path)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build(), HttpResponse.BodyHandlers.ofString());
    }
}
