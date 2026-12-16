package com.example.busbooking.discovery.internal.web;

import com.example.busbooking.catalogue.api.read.CatalogueQueries;
import com.example.busbooking.discovery.api.TripView;
import com.example.busbooking.platform.api.TravelTime;
import com.example.busbooking.reservation.api.read.TripReadQueries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.TimeUnit;

/** Exercise the real public read path before Spring Boot publishes ACCEPTING_TRAFFIC. */
@Component
@ConditionalOnProperty(name = "catalogue.warmup-enabled", havingValue = "true")
class PublicReadWarmup implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(PublicReadWarmup.class);
    private final Environment environment;
    private final CatalogueQueries catalogue;
    private final TripReadQueries trips;
    private final ObjectMapper json;
    private final Clock clock;

    PublicReadWarmup(Environment environment, CatalogueQueries catalogue, TripReadQueries trips,
                     ObjectMapper json, Clock clock) {
        this.environment = environment;
        this.catalogue = catalogue;
        this.trips = trips;
        this.json = json;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        long start = System.nanoTime();
        int port = environment.getRequiredProperty("local.server.port", Integer.class);
        URI api = URI.create("http://127.0.0.1:" + port + "/api/");
        var locations = json.readTree(get(api.resolve("locations")));
        var page = json.readTree(get(api.resolve("trips?size=20&compact=true")));
        if (page.isEmpty()) {
            // No trips to compose yet. Prime the route/vehicle snapshot separately.
            catalogue.routeIdsBetween(null, null);
        } else {
            long tripId = page.get(0).get("id").asLong();
            var detail = json.readValue(get(api.resolve("trips/" + tripId)), TripView.class);
            // The broad page uses JPA. Also prepare the independent route/day JDBC path.
            var date = detail.departureTime().toLocalDate();
            trips.searchBookable(List.of(detail.routeId()), date, 0, 20);
            if (detail.origin() != null && !date.isAfter(TravelTime.now(clock).toLocalDate().plusYears(1))) {
                for (var location : locations) {
                    if (detail.origin().equals(location.get("name").asText())) {
                        primeFilteredSearch(api.resolve("trips?originId=" + location.get("id").asLong()
                                + "&departureDate=" + date));
                        break;
                    }
                }
            }
        }
        log.info("Public read warm-up completed in {} ms", (System.nanoTime() - start) / 1_000_000);
    }

    // Let the driver and JVM prepare a repeatedly used read path before a burst.
    // Extra calls are sequential, best-effort, and never reserve a seat.
    private static void primeFilteredSearch(URI uri) {
        long start = System.nanoTime();
        for (int i = 0; i < 96 && System.nanoTime() - start < TimeUnit.SECONDS.toNanos(1); i++) {
            try {
                get(uri, 250);
            } catch (IOException unavailable) {
                log.debug("Stopping optional filtered search warm-up after {} requests", i);
                break;
            }
        }
    }

    private static byte[] get(URI uri) throws IOException {
        return get(uri, 5000);
    }

    private static byte[] get(URI uri, int timeoutMs) throws IOException {
        var connection = (HttpURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(Math.min(1000, timeoutMs));
        connection.setReadTimeout(timeoutMs);
        try {
            if (connection.getResponseCode() != 200) {
                throw new IOException("Public read warm-up returned HTTP " + connection.getResponseCode());
            }
            try (var body = connection.getInputStream()) {
                return body.readAllBytes();
            }
        } finally {
            connection.disconnect();
        }
    }
}
