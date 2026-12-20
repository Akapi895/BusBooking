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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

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
        var first = fetch(api.resolve("trips?size=20&compact=true"), 5000);
        var page = json.readTree(first.body());
        if (page.isEmpty()) {
            // No trips to compose yet. Prime the route/vehicle snapshot separately.
            catalogue.routeIdsBetween(null, null);
        } else {
            long tripId = page.get(0).get("id").asLong();
            URI detailUri = api.resolve("trips/" + tripId);
            var detail = json.readValue(get(detailUri), TripView.class);
            // Prepare the separate single-route/day query plan.
            var date = detail.departureTime().toLocalDate();
            trips.searchBookable(List.of(detail.routeId()), date, 0, 20);
            if (detail.origin() != null && !date.isAfter(TravelTime.now(clock).toLocalDate().plusYears(1))) {
                Long origin = null;
                Long destination = null;
                for (var location : locations) {
                    String name = location.get("name").asText();
                    if (name.equals(detail.origin())) origin = location.get("id").asLong();
                    if (name.equals(detail.destination())) destination = location.get("id").asLong();
                    if (origin != null && destination != null) break;
                }
                if (origin != null) {
                    String search = "trips?departureDate=" + date + "&originId=" + origin;
                    URI filtered = api.resolve(search);
                    var paths = new ArrayList<URI>();
                    paths.add(filtered);
                    if (destination != null && !destination.equals(origin)) {
                        paths.add(api.resolve(search + "&destinationId=" + destination));
                        paths.add(api.resolve("trips?departureDate=" + date + "&destinationId=" + destination));
                    }
                    paths.add(detailUri);
                    primeReads(paths, api, first.pages());
                }
            }
        }
        log.info("Public read warm-up completed in {} ms", (System.nanoTime() - start) / 1_000_000);
    }

    // Exercise both pagination plans on real data. Bound expensive scans separately
    // so a large catalogue cannot keep all read slots busy during startup.
    private static void primeReads(List<URI> paths, URI api, long pages) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        var broad = new ArrayList<URI>();
        broad.add(api.resolve("trips?size=20"));
        if (pages > 1) {
            long page = Math.min(pages - 1 - (pages - 1) / 4, Integer.MAX_VALUE / 20);
            broad.add(api.resolve("trips?page=" + page + "&size=20"));
        }
        for (URI path : broad) {
            if (!prime(path, deadline)) return;
        }
        for (URI path : paths) {
            if (!prime(path, deadline)) return;
        }
        var stopped = new AtomicBoolean();
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
            // Exercise the leader and waiter paths together, with the same deadline.
            for (int i = 0; i < 2; i++) {
                workers.execute(() -> {
                    for (int round = 1; round < 32; round++) {
                        for (URI path : broad) {
                            if (stopped.get()) return;
                            if (!prime(path, deadline)) {
                                stopped.set(true);
                                return;
                            }
                        }
                    }
                });
            }
            for (URI path : paths) {
                workers.execute(() -> {
                    for (int i = 1; i < 400 && !stopped.get(); i++) {
                        if (!prime(path, deadline)) stopped.set(true);
                    }
                });
            }
        }
    }

    private static boolean prime(URI path, long deadline) {
        long remainingMs = TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime());
        if (remainingMs <= 0) return false;
        try {
            fetch(path, (int) Math.min(1000, remainingMs));
            return true;
        } catch (IOException unavailable) {
            log.debug("Stopping optional read warm-up", unavailable);
            return false;
        }
    }

    private static byte[] get(URI uri) throws IOException {
        return fetch(uri, 5000).body();
    }

    private record Response(byte[] body, long pages) {}

    private static Response fetch(URI uri, int timeoutMs) throws IOException {
        var connection = (HttpURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(Math.min(1000, timeoutMs));
        connection.setReadTimeout(timeoutMs);
        try {
            if (connection.getResponseCode() != 200) {
                throw new IOException("Public read warm-up returned HTTP " + connection.getResponseCode());
            }
            // Draining and closing the response lets the next loopback GET reuse the socket.
            try (var body = connection.getInputStream()) {
                return new Response(body.readAllBytes(), connection.getHeaderFieldLong("X-Total-Pages", 0));
            }
        } catch (IOException failure) {
            connection.disconnect();
            throw failure;
        }
    }
}
