package com.example.busbooking.api;

import com.example.busbooking.platform.api.ApiErrorWriter;
import com.example.busbooking.identity.internal.security.ratelimit.AuthRateLimitUnavailableException;
import com.example.busbooking.reservation.internal.booking.BookingBusyException;
import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.identity.internal.domain.DuplicateEmailException;
import com.example.busbooking.catalogue.internal.domain.DuplicateLocationException;
import com.example.busbooking.catalogue.internal.domain.DuplicateOperatorException;
import com.example.busbooking.catalogue.internal.domain.DuplicateRouteException;
import com.example.busbooking.catalogue.internal.domain.DuplicateVehicleException;
import com.example.busbooking.notification.internal.EmailDeliveryException;
import com.example.busbooking.identity.internal.domain.EmailNotVerifiedException;
import com.example.busbooking.platform.api.ForbiddenOperationException;
import com.example.busbooking.platform.internal.http.GlobalExceptionHandler;
import com.example.busbooking.reservation.internal.booking.HoldExpiredException;
import com.example.busbooking.reservation.internal.booking.IdempotencyConflictException;
import com.example.busbooking.catalogue.internal.domain.InactiveOperatorException;
import com.example.busbooking.reservation.internal.booking.InsufficientSeatsException;
import com.example.busbooking.identity.internal.domain.InvalidAuthInputException;
import com.example.busbooking.reservation.internal.booking.InvalidBookingInputException;
import com.example.busbooking.identity.internal.domain.InvalidCredentialsException;
import com.example.busbooking.catalogue.internal.domain.InvalidOperatorInputException;
import com.example.busbooking.identity.internal.domain.InvalidVerificationCodeException;
import com.example.busbooking.identity.internal.security.ratelimit.LoginThrottledException;
import com.example.busbooking.catalogue.internal.domain.OperatorInUseException;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import com.example.busbooking.catalogue.internal.domain.RouteEndpointsLockedException;
import com.example.busbooking.catalogue.internal.domain.RouteInUseException;
import com.example.busbooking.identity.internal.domain.TotpRequiredException;
import com.example.busbooking.reservation.internal.trip.TripConflictException;
import com.example.busbooking.catalogue.internal.domain.VehicleIdentityLockedException;
import com.example.busbooking.catalogue.internal.domain.VehicleInUseException;
import com.example.busbooking.discovery.internal.web.TripController;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Freezes the HTTP error contract (status, code, client message, details and headers) of every
 * exception the API can raise, so moving exceptions between modules cannot change what clients see.
 */
class ErrorContractTest {
    private static final Map<String, Supplier<RuntimeException>> ERRORS = new LinkedHashMap<>();

    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Thrower())
            .setControllerAdvice(new GlobalExceptionHandler(new ApiErrorWriter(JsonMapper.builder().build(),
                    Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC),
                    new io.micrometer.core.instrument.simple.SimpleMeterRegistry())))
            .build();

    record Expected(String name, Supplier<RuntimeException> error, int status, String code, String message,
                    Map<String, String> details, Map<String, String> headers) { }

    static Stream<Arguments> contract() {
        return Stream.of(
                e("invalidAuthInput", () -> new InvalidAuthInputException("passengerName", "Too long"), 400,
                        "VALIDATION_ERROR", "Request validation failed", Map.of("passengerName", "Too long"), Map.of()),
                e("invalidBookingInput", () -> new InvalidBookingInputException("phone", "A Vietnamese phone number is required"),
                        400, "VALIDATION_ERROR", "Request validation failed",
                        Map.of("phone", "A Vietnamese phone number is required"), Map.of()),
                e("duplicateEmail", DuplicateEmailException::new, 409, "EMAIL_ALREADY_EXISTS",
                        "Email is already registered"),
                e("duplicateLocation", DuplicateLocationException::new, 409, "LOCATION_ALREADY_EXISTS",
                        "Location already exists"),
                e("duplicateOperator", DuplicateOperatorException::new, 409, "OPERATOR_ALREADY_EXISTS",
                        "Operator name or email already exists"),
                e("operatorInUse", OperatorInUseException::new, 409, "OPERATOR_IN_USE",
                        "Operator still has operational vehicles or trips"),
                e("duplicateRoute", DuplicateRouteException::new, 409, "ROUTE_ALREADY_EXISTS", "Route already exists"),
                e("routeEndpointsLocked", RouteEndpointsLockedException::new, 409, "ROUTE_ENDPOINTS_LOCKED",
                        "Route endpoints cannot be changed after the route has trips"),
                e("routeInUse", RouteInUseException::new, 409, "ROUTE_IN_USE",
                        "Route still has scheduled or in-progress trips"),
                e("duplicateVehicle", DuplicateVehicleException::new, 409, "VEHICLE_ALREADY_EXISTS",
                        "Vehicle license plate already exists"),
                e("vehicleIdentityLocked", VehicleIdentityLockedException::new, 409, "VEHICLE_IDENTITY_LOCKED",
                        "Vehicle identity cannot be changed after the vehicle has trips"),
                e("vehicleInUse", VehicleInUseException::new, 409, "VEHICLE_IN_USE",
                        "Vehicle still has scheduled or in-progress trips"),
                e("inactiveOperator", InactiveOperatorException::new, 409, "OPERATOR_INACTIVE",
                        "Operator must be active for this vehicle state"),
                e("invalidOperatorInput", () -> new InvalidOperatorInputException("email", "Invalid email"), 400,
                        "VALIDATION_ERROR", "Request validation failed", Map.of("email", "Invalid email"), Map.of()),
                e("invalidCredentials", InvalidCredentialsException::new, 401, "UNAUTHORIZED",
                        "Authentication is required", Map.of(), Map.of("WWW-Authenticate", "Bearer")),
                e("emailNotVerified", EmailNotVerifiedException::new, 403, "EMAIL_NOT_VERIFIED",
                        "Email address is not verified"),
                e("totpRequired", TotpRequiredException::new, 403, "TOTP_REQUIRED",
                        "Two-factor authentication code is required"),
                e("invalidVerificationCode", InvalidVerificationCodeException::new, 400, "INVALID_VERIFICATION_CODE",
                        "Verification code is invalid or expired"),
                e("loginThrottled", () -> new LoginThrottledException(42), 429, "RATE_LIMITED",
                        "Too many requests; please try again later", Map.of(), Map.of("Retry-After", "42")),
                e("rateLimitUnavailable", () -> new AuthRateLimitUnavailableException(null), 503,
                        "SERVICE_UNAVAILABLE", "Please retry shortly", Map.of(), Map.of("Retry-After", "1")),
                e("emailDelivery", EmailDeliveryException::new, 503, "EMAIL_DELIVERY_UNAVAILABLE",
                        "Account is pending verification; request another code later"),
                e("forbidden", () -> new ForbiddenOperationException("internal reason"), 403, "FORBIDDEN",
                        "You do not have permission to perform this operation"),
                e("notFound", () -> new ResourceNotFoundException("Trip not found with id: 5"), 404, "NOT_FOUND",
                        "Trip not found with id: 5"),
                e("business", () -> new BusinessException("internal reason"), 400, "BUSINESS_ERROR",
                        "Request cannot be processed"),
                e("tripConflict", () -> new TripConflictException("Vehicle is assigned to an overlapping trip"), 409,
                        "TRIP_CONFLICT", "Vehicle is assigned to an overlapping trip"),
                e("holdExpired", HoldExpiredException::new, 409, "HOLD_EXPIRED", "The seat hold has expired; book again"),
                e("idempotencyConflict", IdempotencyConflictException::new, 409, "IDEMPOTENCY_CONFLICT",
                        "This idempotency key is already associated with a different request"),
                e("bookingBusy", BookingBusyException::new, 503, "SERVICE_UNAVAILABLE", "Please retry shortly",
                        Map.of(), Map.of("Retry-After", "1")),
                e("lockFailure", () -> new PessimisticLockingFailureException("lock"), 503, "SERVICE_UNAVAILABLE",
                        "Please retry shortly", Map.of(), Map.of("Retry-After", "1")),
                e("resourceFailure", () -> new DataAccessResourceFailureException("SQL secret",
                        new java.sql.SQLNonTransientConnectionException("permanent failure")), 500,
                        "INTERNAL_ERROR", "An internal error occurred"),
                e("connectionReset", () -> new DataAccessResourceFailureException("SQL secret",
                        new org.hibernate.exception.JDBCConnectionException("connection",
                                new java.sql.SQLException("reset", "08006"))), 503,
                        "SERVICE_UNAVAILABLE", "Please retry shortly", Map.of(), Map.of("Retry-After", "1")),
                e("databaseShutdown", () -> new org.springframework.jdbc.UncategorizedSQLException(
                        "query", "SQL secret", new java.sql.SQLException("shutdown", "57P01")), 503,
                        "SERVICE_UNAVAILABLE", "Please retry shortly", Map.of(), Map.of("Retry-After", "1")),
                e("closedConnectionDuringRollback", () -> new org.springframework.orm.jpa.JpaSystemException(
                        new org.hibernate.TransactionException("rollback", new java.sql.SQLException("Connection is closed"))),
                        503, "SERVICE_UNAVAILABLE", "Please retry shortly", Map.of(), Map.of("Retry-After", "1")),
                e("unrelatedRollbackFailure", () -> new org.springframework.orm.jpa.JpaSystemException(
                        new org.hibernate.TransactionException("rollback", new java.sql.SQLException("other failure"))),
                        500, "INTERNAL_ERROR", "An internal error occurred"),
                e("protocolFailure", () -> new DataAccessResourceFailureException("SQL secret",
                        new java.sql.SQLException("protocol error", "08P01")), 500,
                        "INTERNAL_ERROR", "An internal error occurred"),
                e("insufficientSeats", () -> new InsufficientSeatsException("Not enough available seats"), 409,
                        "INSUFFICIENT_SEATS", "Not enough available seats"),
                e("departureDateOutOfRange", TripController.DepartureDateOutOfRange::new, 400, "VALIDATION_ERROR",
                        "Request validation failed",
                        Map.of("departureDate", "Must be between yesterday and one year from today"), Map.of()),
                e("dateOverflow", () -> new java.time.DateTimeException("year out of range"), 400, "INVALID_REQUEST",
                        "Request cannot be processed"),
                e("unexpected", () -> new IllegalStateException("SQL secret"), 500, "INTERNAL_ERROR",
                        "An internal error occurred"));
    }

    private static Arguments e(String name, Supplier<RuntimeException> error, int status, String code, String message) {
        return e(name, error, status, code, message, Map.of(), Map.of());
    }

    private static Arguments e(String name, Supplier<RuntimeException> error, int status, String code, String message,
                               Map<String, String> details, Map<String, String> headers) {
        ERRORS.put(name, error);
        return Arguments.of(new Expected(name, error, status, code, message, details, headers));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("contract")
    void errorContractIsStable(Expected expected) throws Exception {
        var result = mvc.perform(get("/throw/" + expected.name()))
                .andExpect(status().is(expected.status()))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.status").value(expected.status()))
                .andExpect(jsonPath("$.error").value(expected.code()))
                .andExpect(jsonPath("$.message").value(expected.message()))
                .andExpect(jsonPath("$.path").value("/throw/" + expected.name()));
        if (expected.details().isEmpty()) {
            result.andExpect(jsonPath("$.details").doesNotExist());
        } else {
            expected.details().forEach((field, message) -> {
                try { result.andExpect(jsonPath("$.details." + field).value(message)); }
                catch (Exception failure) { throw new AssertionError(failure); }
            });
        }
        for (var entry : expected.headers().entrySet()) {
            result.andExpect(header().string(entry.getKey(), entry.getValue()));
        }
        if (!expected.headers().containsKey("Retry-After")) result.andExpect(header().doesNotExist("Retry-After"));
    }

    @RestController
    static class Thrower {
        @GetMapping("/throw/{name}")
        void raise(@PathVariable String name) {
            throw ERRORS.get(name).get();
        }
    }
}
