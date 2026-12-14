package com.example.busbooking.discovery.internal.web;

import com.example.busbooking.catalogue.api.read.CatalogueQueries;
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

/** Exercise the real public read path before Spring Boot publishes ACCEPTING_TRAFFIC. */
@Component
@ConditionalOnProperty(name = "catalogue.warmup-enabled", havingValue = "true")
class PublicReadWarmup implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(PublicReadWarmup.class);
    private final Environment environment;
    private final CatalogueQueries catalogue;
    private final ObjectMapper json;

    PublicReadWarmup(Environment environment, CatalogueQueries catalogue, ObjectMapper json) {
        this.environment = environment;
        this.catalogue = catalogue;
        this.json = json;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        long start = System.nanoTime();
        int port = environment.getRequiredProperty("local.server.port", Integer.class);
        URI api = URI.create("http://127.0.0.1:" + port + "/api/");
        get(api.resolve("locations"));
        var page = json.readTree(get(api.resolve("trips?size=20&compact=true")));
        if (page.isEmpty()) {
            // No trips to compose yet. Prime the route/vehicle snapshot separately.
            catalogue.routeIdsBetween(null, null);
        } else {
            long tripId = page.get(0).get("id").asLong();
            get(api.resolve("trips/" + tripId));
        }
        log.info("Public read warm-up completed in {} ms", (System.nanoTime() - start) / 1_000_000);
    }

    private static byte[] get(URI uri) throws IOException {
        var connection = (HttpURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(1000);
        connection.setReadTimeout(5000);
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
