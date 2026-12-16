package com.example.busbooking.notification;

import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Explicit opt-in: bash mvnw -Dtest=SmtpMailpitSmokeIT test (Mailpit must be running).
@SpringBootTest(properties = {"spring.mail.host=127.0.0.1", "spring.mail.port=1025",
        "auth.email-outbox.enabled=true",
        "auth.email-outbox.secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXowMTIzNDU="})
@ActiveProfiles("test")
@DirtiesContext
class SmtpMailpitSmokeIT {
    @Autowired private NotificationCommands notifications;
    @Autowired private TransactionTemplate transactions;
    @Autowired private ObjectMapper json;

    // Opt in on a dedicated test DB + Mailpit. Keep the regular CI smoke test small.
    @Test
    @EnabledIfSystemProperty(named = "mailpit.burst", matches = "true")
    void drainsMixedBurstAfterSmtpOutage(@Autowired JdbcTemplate jdbc,
                                         @Autowired JavaMailSenderImpl smtp) throws Exception {
        String prefix = "burst." + UUID.randomUUID() + ".";
        long first = -Math.abs(UUID.randomUUID().getMostSignificantBits() / 100);
        var keys = new java.util.ArrayList<String>();
        int port = smtp.getPort();
        try {
            // Force a refused connection for the first batch using a closed loopback port.
            int unavailable;
            try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                unavailable = socket.getLocalPort();
            }
            smtp.setPort(unavailable);
            transactions.executeWithoutResult(tx -> {
                for (int i = 0; i < 60; i++) {
                    String email = prefix + i + "@example.com";
                    var request = i < 40
                            ? NotificationRequest.tripCancelled(first + i, email, "Rider", "A", "B",
                                    LocalDateTime.now().plusDays(1), "BK-" + i, BigDecimal.TEN)
                            : NotificationRequest.verifyEmail(first + i, email, "123456", Instant.now().plusSeconds(600));
                    keys.add(request.supersedeKey());
                    notifications.enqueue(request);
                }
            });
            await().atMost(Duration.ofSeconds(15)).until(() -> jdbc.queryForObject("""
                    SELECT count(*) FROM notification_jobs WHERE supersede_key = ANY (?)
                      AND attempts > 0 AND lease_until IS NULL AND finished_at IS NULL
                    """, Integer.class, (Object) keys.toArray(String[]::new)) >= 10);
        } finally {
            smtp.setPort(port);
        }
        await().atMost(Duration.ofSeconds(60)).until(() -> jdbc.queryForObject("""
                SELECT count(*) FROM notification_jobs WHERE supersede_key = ANY (?) AND finished_at IS NOT NULL
                """, Integer.class, (Object) keys.toArray(String[]::new)) == 60);
        var stats = jdbc.queryForList("""
                SELECT kind, count(*) AS delivered, sum(attempts - 1) AS retries,
                       percentile_cont(0.95) WITHIN GROUP (ORDER BY extract(epoch FROM finished_at-created_at)) AS p95_s
                  FROM notification_jobs WHERE supersede_key = ANY (?) GROUP BY kind
                """, (Object) keys.toArray(String[]::new));
        System.out.println("Mailpit burst " + stats);
        var otp = stats.stream().filter(row -> "VERIFY_EMAIL".equals(row.get("kind"))).findFirst().orElseThrow();
        assertThat(((Number) otp.get("p95_s")).doubleValue()).isLessThanOrEqualTo(60);
        try (var client = HttpClient.newHttpClient()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:8025/api/v1/messages?limit=200"))
                    .timeout(Duration.ofSeconds(5)).GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofString());
            assertThat(response.statusCode()).isEqualTo(200);
            var recipients = new HashSet<String>();
            var ids = new HashSet<String>();
            for (var message : json.readTree(response.body()).get("messages")) {
                String address = message.get("To").get(0).get("Address").asString();
                if (address.startsWith(prefix)) {
                    assertThat(recipients.add(address)).as("unique recipient").isTrue();
                    assertThat(ids.add(message.get("MessageID").asString())).as("unique message id").isTrue();
                }
            }
            assertThat(recipients).hasSize(60);
        }
    }

    @Test
    void sendsOnlyToTheLocalMailpitInbox() throws Exception {
        String recipient = "smtp.smoke." + UUID.randomUUID() + "@example.com";
        String code = "01234567";
        transactions.executeWithoutResult(tx -> notifications.enqueue(
                NotificationRequest.verifyEmail(1, recipient, code, Instant.now().plusSeconds(600))));
        try (var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()) {
            var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:8025/api/v1/messages"))
                    .timeout(Duration.ofSeconds(5)).GET().build();
            await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
                var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                assertThat(response.statusCode()).isEqualTo(200);
                int matches = 0;
                for (var message : json.readTree(response.body()).get("messages")) {
                    boolean addressedToThisRun = false;
                    for (var address : message.get("To")) {
                        if (recipient.equals(address.get("Address").asString())) { addressedToThisRun = true; }
                    }
                    if (addressedToThisRun) {
                        assertThat(message.get("Snippet").asString()).contains(code);
                        assertThat(message.get("MessageID").asString())
                                .matches("[0-9a-f-]{36}@busbooking\\.invalid");
                        matches++;
                    }
                }
                assertThat(matches).as("message addressed to this smoke run").isEqualTo(1);
            });
        }
    }
}
