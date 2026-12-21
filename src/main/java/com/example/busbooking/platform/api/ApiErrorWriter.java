package com.example.busbooking.platform.api;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.*;
import org.hibernate.TransactionException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.transaction.CannotCreateTransactionException;
import java.sql.SQLException;
import java.sql.SQLTransientConnectionException;
import org.springframework.http.*;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Map;
import java.util.Set;

@Component
public class ApiErrorWriter {
    private final ObjectMapper mapper;
    private final Clock clock;

    private static final ApiError UNAVAILABLE = ApiError.of(503, "SERVICE_UNAVAILABLE", "Please retry shortly")
            .withHeader(HttpHeaders.RETRY_AFTER, "1");
    // Lost/unavailable connection and PostgreSQL shutdown/startup. Exclude protocol errors (08P01).
    private static final Set<String> UNAVAILABLE_STATES = Set.of("08001", "08003", "08006", "57P01", "57P02", "57P03");
    private final Counter authenticationTimeouts;
    private final Counter businessTimeouts;

    public ApiErrorWriter(ObjectMapper mapper, Clock clock, MeterRegistry metrics) {
        this.mapper = mapper;
        this.clock = clock;
        authenticationTimeouts = metrics.counter("http.db.connection.timeouts", "phase", "authentication");
        businessTimeouts = metrics.counter("http.db.connection.timeouts", "phase", "business");
    }

    public static boolean isDatabaseUnavailable(RuntimeException failure) {
        if (failure instanceof CannotGetJdbcConnectionException ||
                failure instanceof CannotCreateTransactionException || isConnectionTimeout(failure)) return true;
        // The driver may wrap a socket reset, so the deepest cause need not be the SQLException.
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null &&
                    UNAVAILABLE_STATES.contains(sql.getSQLState())) return true;
            // Rollback can mask the original 57P01. Hikari's closed proxy supplies no SQLState.
            if (cause instanceof TransactionException && cause.getCause() instanceof SQLException sql &&
                    sql.getSQLState() == null && "Connection is closed".equals(sql.getMessage())) return true;
        }
        return false;
    }

    /** A lost connection is not a Hikari acquisition timeout. */
    private static boolean isConnectionTimeout(RuntimeException failure) {
        if (failure instanceof DataAccessResourceFailureException resource) {
            return resource.contains(SQLTransientConnectionException.class);
        }
        return failure instanceof CannotCreateTransactionException transaction
                && transaction.contains(SQLTransientConnectionException.class);
    }

    public void authenticationUnavailable(HttpServletRequest request, HttpServletResponse response,
                                          RuntimeException failure) throws IOException {
        if (isConnectionTimeout(failure)) authenticationTimeouts.increment();
        UNAVAILABLE.headers().forEach(response::setHeader);
        write(request, response, UNAVAILABLE.status(), UNAVAILABLE.code(), UNAVAILABLE.clientMessage());
    }

    public ApiError businessUnavailable(RuntimeException failure) {
        if (isConnectionTimeout(failure)) businessTimeouts.increment();
        return UNAVAILABLE;
    }

    public ErrorResponse body(String path, int status, String error, String message, Map<String, String> details) {
        return new ErrorResponse(clock.instant().atZone(TravelTime.VIETNAM).toOffsetDateTime(), status, error, message, path, details);
    }

    public void write(HttpServletRequest request, HttpServletResponse response, int status,
                      String error, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.getOutputStream().write(mapper.writeValueAsBytes(body(request.getRequestURI(), status, error, message, Map.of())));
    }
}
