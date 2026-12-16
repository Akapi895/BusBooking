package com.example.busbooking.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"catalogue.warmup-enabled=true", "catalogue.snapshot-ttl=5m"})
@ActiveProfiles("test")
class ActuatorIntegrationTest {
    private final HttpClient http = HttpClient.newHttpClient();
    @Value("${local.server.port}") int apiPort;
    @Value("${local.management.port}") int managementPort;

    @Test
    void bothSnapshotsWereLoadedBeforeReadiness() throws Exception {
        assertThat(get(apiPort, "/readyz").statusCode()).isEqualTo(200);
        for (String cache : java.util.List.of("locations", "trips")) {
            var loads = get(managementPort, "/actuator/metrics/catalogue.cache.requests?tag=cache:"
                    + cache + "&tag=result:miss");
            assertThat(loads.statusCode()).isEqualTo(200);
            assertThat(loads.body()).contains("\"value\":1.0");
        }
    }

    @Test
    void managementPortServesHealthAndHikariMetrics() throws Exception {
        var health = get(managementPort, "/actuator/health");
        assertThat(health.statusCode()).isEqualTo(200);
        assertThat(health.body()).contains("\"UP\"");

        var pool = get(managementPort, "/actuator/metrics/hikaricp.connections.max");
        assertThat(pool.statusCode()).isEqualTo(200);
        assertThat(pool.body()).contains("hikaricp.connections.max");
        assertThat(get(managementPort, "/actuator/metrics/hikaricp.connections.pending").statusCode()).isEqualTo(200);
    }

    @Test
    void managementPortServesPrometheusScrape() throws Exception {
        get(apiPort, "/api/locations"); // produce one http.server.requests sample
        var scrape = get(managementPort, "/actuator/prometheus");
        assertThat(scrape.statusCode()).isEqualTo(200);
        assertThat(scrape.body()).contains("hikaricp_connections_pending").contains("http_server_requests_seconds_bucket");
    }

    @Test
    void readinessExposesOnlyStatusOnApiPort() throws Exception {
        var readiness = get(apiPort, "/readyz");
        assertThat(readiness.statusCode()).isEqualTo(200);
        assertThat(readiness.body()).isEqualTo("{\"status\":\"UP\"}");
    }

    @Test
    void apiPortDoesNotExposeActuator() throws Exception {
        assertThat(get(apiPort, "/actuator/health").statusCode()).isNotEqualTo(200);
        assertThat(get(apiPort, "/actuator/metrics").statusCode()).isNotEqualTo(200);
        assertThat(get(apiPort, "/actuator/prometheus").statusCode()).isNotEqualTo(200);
    }

    @Test
    void sensitiveEndpointsStayUnexposed() throws Exception {
        for (String endpoint : java.util.List.of("env", "heapdump", "threaddump", "configprops", "beans", "loggers",
                "mappings", "shutdown", "scheduledtasks")) {
            assertThat(get(managementPort, "/actuator/" + endpoint).statusCode()).as(endpoint).isIn(401, 403, 404);
        }
    }

    @Test
    void shippedProfilesExposeOnlyHealthMetricsAndPrometheus() throws Exception {
        for (String file : java.util.List.of("application.properties", "application-dev.properties")) {
            var properties = new java.util.Properties();
            try (var in = getClass().getClassLoader().getResourceAsStream(file)) {
                properties.load(in);
            }
            String exposed = properties.getProperty("management.endpoints.web.exposure.include");
            if (exposed == null) continue;
            assertThat(exposed.split(",")).as(file).allMatch(java.util.Set.of("health", "metrics", "prometheus")::contains);
        }
    }

    private HttpResponse<String> get(int port, String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).build(),
                HttpResponse.BodyHandlers.ofString());
    }
}
