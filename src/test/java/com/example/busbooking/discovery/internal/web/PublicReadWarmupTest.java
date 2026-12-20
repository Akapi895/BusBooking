package com.example.busbooking.discovery.internal.web;

import com.example.busbooking.catalogue.api.read.CatalogueQueries;
import com.example.busbooking.reservation.api.read.TripReadQueries;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ConcurrentHashMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class PublicReadWarmupTest {
    @Test
    void rotatesPublicReadsAndStopsAfterAnOptionalRequestFails() throws Exception {
        List<String> requests = new CopyOnWriteArrayList<>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/", exchange -> {
            try (exchange) {
                requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI());
                String body = switch (requests.size()) {
                    case 1 -> """
                            [{"id":3,"name":"Start"},{"id":7,"name":"End"}]
                            """;
                    case 2 -> "[{\"id\":15}]";
                    case 3 -> """
                            {"id":15,"routeId":1,"origin":"Start","destination":"End",
                             "departureTime":"2027-01-02T12:00:00","availableSeats":40}
                            """;
                    default -> "[]";
                };
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                if (requests.size() == 2) exchange.getResponseHeaders().set("X-Total-Pages", "101");
                exchange.sendResponseHeaders(requests.size() >= 9 ? 503 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        server.start();
        try {
            var environment = new MockEnvironment().withProperty("local.server.port",
                    Integer.toString(server.getAddress().getPort()));
            var clock = Clock.fixed(Instant.parse("2027-01-01T12:00:00Z"), ZoneOffset.UTC);
            new PublicReadWarmup(environment, mock(CatalogueQueries.class), mock(TripReadQueries.class),
                    JsonMapper.builder().build(), clock).run(null);

            assertThat(requests).containsExactly(
                    "GET /api/locations", "GET /api/trips?size=20&compact=true", "GET /api/trips/15",
                    "GET /api/trips?size=20", "GET /api/trips?page=75&size=20",
                    "GET /api/trips?departureDate=2027-01-02&originId=3",
                    "GET /api/trips?departureDate=2027-01-02&originId=3&destinationId=7",
                    "GET /api/trips?departureDate=2027-01-02&destinationId=7", "GET /api/trips/15");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void toleratesASlowFirstReadReusesConnectionsAndStopsWorkersOnFailure() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var calls = new AtomicInteger();
        var connections = ConcurrentHashMap.<Integer>newKeySet();
        var overlap = new CountDownLatch(2);
        var bothArrived = new CountDownLatch(1);
        try (var threads = Executors.newVirtualThreadPerTaskExecutor()) {
            server.setExecutor(threads);
            server.createContext("/api/", exchange -> {
                try (exchange) {
                    int index = calls.incrementAndGet();
                    connections.add(exchange.getRemoteAddress().getPort());
                    String body = switch (index) {
                        case 1 -> "[{\"id\":3,\"name\":\"Start\"}]";
                        case 2 -> "[{\"id\":15}]";
                        case 3 -> """
                                {"id":15,"routeId":1,"origin":"Start","departureTime":"2027-01-02T12:00:00","availableSeats":40}
                                """;
                        default -> "[]";
                    };
                    if (index == 4) {
                        try {
                            Thread.sleep(320);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    if (index > 6) {
                        overlap.countDown();
                        try {
                            if (overlap.await(500, TimeUnit.MILLISECONDS)) bothArrived.countDown();
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                        }
                    }
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(index > 6 ? 503 : 200, bytes.length);
                    exchange.getResponseBody().write(bytes);
                }
            });
            server.start();
            var environment = new MockEnvironment().withProperty("local.server.port",
                    Integer.toString(server.getAddress().getPort()));
            var clock = Clock.fixed(Instant.parse("2027-01-01T12:00:00Z"), ZoneOffset.UTC);
            new PublicReadWarmup(environment, mock(CatalogueQueries.class), mock(TripReadQueries.class),
                    JsonMapper.builder().build(), clock).run(null);
            assertThat(bothArrived.getCount()).isZero();
            assertThat(calls.get()).isBetween(8, 10);
            assertThat(connections.size()).isLessThan(7);
        } finally {
            server.stop(0);
        }
    }
}
