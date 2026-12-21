package com.example.busbooking.api;

import com.example.busbooking.identity.internal.persistence.UserRepositoryAdapter;
import com.example.busbooking.identity.internal.security.*;
import com.example.busbooking.discovery.internal.application.TripDiscovery;
import com.example.busbooking.discovery.internal.web.TripController;
import com.example.busbooking.reservation.api.read.BookingTripViews;
import com.example.busbooking.reservation.internal.booking.Booking;
import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.reservation.internal.persistence.TripRepositoryAdapter;
import com.example.busbooking.reservation.internal.trip.TripQueryService;
import com.example.busbooking.reservation.internal.web.BookingController;
import com.example.busbooking.platform.api.*;
import com.example.busbooking.platform.internal.http.GlobalExceptionHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import com.zaxxer.hikari.*;
import org.hibernate.exception.JDBCConnectionException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.orm.jpa.hibernate.HibernateExceptionTranslator;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.sql.*;
import javax.sql.DataSource;
import java.time.Clock;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.mockito.Mockito.*;

class PoolTimeoutContractTest {
    @ParameterizedTest
    @ValueSource(strings = {"08001", "08003", "08006", "57P01", "57P02", "57P03"})
    void disconnectedPrincipalLookupIsUnavailableButNotAPoolTimeout(String state) throws Exception {
        var metrics = new SimpleMeterRegistry();
        var errors = new ApiErrorWriter(JsonMapper.builder().build(), Clock.systemUTC(), metrics);
        var result = new MockHttpServletResponse();
        new ApiExceptionBoundaryFilter(errors).doFilter(new MockHttpServletRequest(), result, (req, res) -> {
            throw new DataAccessResourceFailureException("SQL secret",
                    new SQLException("connection lost", state, new java.net.SocketException("reset")));
        });
        assertThat(result.getStatus()).isEqualTo(503);
        assertThat(result.getHeader("Retry-After")).isEqualTo("1");
        assertThat(result.getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(result.getContentAsString()).contains("SERVICE_UNAVAILABLE")
                .doesNotContain("SQL secret", "connection lost", state);
        assertThat(metrics.get("http.db.connection.timeouts").tag("phase", "authentication")
                .counter().count()).isZero();
    }

    @Test
    void onlyTransientConnectionFailuresInTheFilterCountAsAuthenticationTimeouts() throws Exception {
        var metrics = new SimpleMeterRegistry();
        var errors = new ApiErrorWriter(JsonMapper.builder().build(), Clock.systemUTC(), metrics);
        var filter = new ApiExceptionBoundaryFilter(errors);
        var permanent = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(), permanent, (request, response) -> {
            throw new DataAccessResourceFailureException("SQL secret", new SQLNonTransientConnectionException());
        });
        assertThat(permanent.getStatus()).isEqualTo(500);
        assertThat(permanent.getHeader("Retry-After")).isNull();
        assertThat(permanent.getContentAsString()).doesNotContain("SQL secret");

        var transientFailure = new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest(), transientFailure, (request, response) -> {
            throw new DataAccessResourceFailureException("SQL secret",
                    new JDBCConnectionException("connection", new SQLTransientConnectionException()));
        });
        assertThat(transientFailure.getStatus()).isEqualTo(503);
        assertThat(transientFailure.getHeader("Retry-After")).isEqualTo("1");
        assertThat(metrics.get("http.db.connection.timeouts").tag("phase", "authentication")
                .counter().count()).isEqualTo(1);
        assertThat(metrics.get("http.db.connection.timeouts").tag("phase", "business")
                .counter().count()).isZero();
    }

    @Test
    void exhaustedPoolHasSameContractBeforeAndInsideMvcAndDistinctCounters() throws Exception {
        var physical = mock(DataSource.class);
        when(physical.getConnection()).thenAnswer(a -> {
            var c = mock(Connection.class);
            when(c.isValid(anyInt())).thenReturn(true);
            when(c.getAutoCommit()).thenReturn(true);
            when(c.getTransactionIsolation()).thenReturn(Connection.TRANSACTION_READ_COMMITTED);
            return c;
        });
        var config = new HikariConfig();
        config.setDataSource(physical);
        config.setMaximumPoolSize(10);
        config.setConnectionTimeout(500);
        var metrics = new SimpleMeterRegistry();
        config.setMetricRegistry(metrics);
        try (var pool = new HikariDataSource(config)) {
            var jdbc = new JdbcTemplate(pool);
            var users = new CurrentUserLoader(new UserRepositoryAdapter(null, null, null, jdbc));
            var clock = Clock.systemUTC();
            var properties = new JwtProperties();
            properties.setSecret(Base64.getEncoder().encodeToString(new java.security.SecureRandom().generateSeed(32)));
            var jwt = new JwtService(properties, clock);
            var token = jwt.issue(1L, 0).value();
            var mapper = JsonMapper.builder().build();
            var errors = new ApiErrorWriter(mapper, clock, metrics);
            var filter = new JwtAuthenticationFilter(jwt, users, new JsonAuthenticationEntryPoint(errors));
            var reads = new TripQueryService(new TripRepositoryAdapter(null, null, jdbc), clock, 10, metrics);
            var trips = new TripController(new TripDiscovery(reads, null), 500, clock, metrics);
            var service = mock(BookingService.class);
            var booking = mock(Booking.class);
            when(booking.getTripId()).thenReturn(99L);
            when(service.historyPage(1L, null, 0, 20)).thenReturn(new PageResult<>(List.of(booking), 0, 20, 1));
            var summaries = mock(BookingTripViews.class);
            when(summaries.summaries(List.of(99L))).thenAnswer(invocation -> {
                // Reproduce Hibernate's exception translation using a real Hikari acquisition timeout.
                try (var ignored = pool.getConnection()) {
                    throw new AssertionError("Expected an exhausted pool");
                } catch (SQLTransientConnectionException timeout) {
                    throw new HibernateExceptionTranslator().translateExceptionIfPossible(
                            new JDBCConnectionException("Unable to acquire JDBC Connection", timeout));
                }
            });
            var bookings = new BookingController(service, null, null, summaries);
            var mvc = MockMvcBuilders.standaloneSetup(bookings, trips)
                    .setControllerAdvice(new GlobalExceptionHandler(errors))
                    .addFilters(new ApiExceptionBoundaryFilter(errors), filter).build();

            var held = new ArrayList<Connection>();
            try {
                for (int i = 0; i < 10; i++) held.add(pool.getConnection());
                var auth = mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + token)
                        .contentType("application/json").content("{}")).andReturn();
                assertThat(auth.getResolvedException()).isNull();
                assertThat(metrics.get("http.db.connection.timeouts").tag("phase", "authentication")
                        .counter().count()).isEqualTo(1);
                assertThat(metrics.get("http.db.connection.timeouts").tag("phase", "business")
                        .counter().count()).isZero();

                var detail = mvc.perform(get("/api/trips/99")).andReturn();
                assertThat(detail.getResolvedException())
                        .isInstanceOf(org.springframework.jdbc.CannotGetJdbcConnectionException.class);
                var history = mvc.perform(get("/api/users/me/bookings")
                        .principal(UsernamePasswordAuthenticationToken.authenticated(1L, null, List.of()))).andReturn();
                assertThat(history.getResolvedException()).isExactlyInstanceOf(DataAccessResourceFailureException.class)
                        .hasCauseInstanceOf(JDBCConnectionException.class)
                        .hasRootCauseInstanceOf(SQLTransientConnectionException.class);
                for (var result : List.of(auth, detail, history)) {
                    var response = result.getResponse();
                    assertThat(response.getStatus()).isEqualTo(503);
                    assertThat(response.getHeader("Retry-After")).isEqualTo("1");
                    assertThat(response.getContentAsString()).doesNotContain("Hikari", "SQL", token);
                    assertThat(mapper.readTree(response.getContentAsString()).get("error").asString())
                            .isEqualTo("SERVICE_UNAVAILABLE");
                }
                assertThat(metrics.get("http.db.connection.timeouts").tag("phase", "authentication")
                        .counter().count()).isEqualTo(1);
                assertThat(metrics.get("http.db.connection.timeouts").tag("phase", "business")
                        .counter().count()).isEqualTo(2);
                assertThat(metrics.get("hikaricp.connections.timeout").counter().count()).isEqualTo(3);
            } finally {
                for (var connection : held) connection.close();
            }
            assertThat(pool.getHikariPoolMXBean().getActiveConnections()).isZero();
        }
    }
}
