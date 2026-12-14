package com.example.busbooking.integration;

import com.example.busbooking.reservation.internal.trip.TripRepository;
import com.example.busbooking.reservation.internal.trip.Trip;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.platform.api.BusinessException;
import com.example.busbooking.reservation.internal.booking.InsufficientSeatsException;
import com.example.busbooking.identity.internal.security.JwtService;
import com.example.busbooking.reservation.api.commands.SaveTripCommand;
import com.example.busbooking.reservation.internal.trip.TripConflictException;
import com.example.busbooking.workflows.internal.trip.TripScheduling;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminManagementIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired TripRepository tripRepository;
    @Autowired ObjectMapper json;
    @Autowired BookingService bookings;
    @Autowired TripScheduling trips;
    @Autowired com.example.busbooking.reservation.internal.trip.TripService tripLifecycle;
    @org.springframework.test.context.bean.override.mockito.MockitoBean
    com.example.busbooking.notification.internal.TripCancellationSender cancellationMail;
    @Autowired PlatformTransactionManager transactionManager;
    @Autowired jakarta.persistence.EntityManager entityManager;
    Long user, otherUser, admin, secondAdmin, origin, destination, route, operator, vehicle;
    String suffix;

    @BeforeEach void seed() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).isEqualTo("busbooking_test");
        suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        user = insertUser("USER", "user");
        otherUser = insertUser("USER", "other");
        admin = insertUser("ADMIN", "admin");
        secondAdmin = insertUser("ADMIN", "second-admin");
        origin = jdbc.queryForObject("INSERT INTO locations(name,province,address) VALUES (?, 'Test', 'Test') RETURNING id", Long.class, "Origin " + suffix);
        destination = jdbc.queryForObject("INSERT INTO locations(name,province,address) VALUES (?, 'Test', 'Test') RETURNING id", Long.class, "Destination " + suffix);
        route = jdbc.queryForObject("INSERT INTO routes(origin_id,destination_id,estimated_duration_minutes,status) VALUES (?, ?, 120, 'ACTIVE') RETURNING id", Long.class, origin, destination);
        operator = jdbc.queryForObject("INSERT INTO bus_operators(name,address,phone,email,status) VALUES (?, 'Test', '0901234567', ?, 'ACTIVE') RETURNING id", Long.class, "Operator " + suffix, suffix + "@operator.test");
        vehicle = insertVehicle(10);
    }

    @AfterEach void cleanup() {
        jdbc.update("DELETE FROM bookings WHERE trip_id IN (SELECT id FROM trips WHERE route_id = ?)", route);
        jdbc.update("DELETE FROM trips WHERE route_id = ?", route);
        jdbc.update("DELETE FROM vehicles WHERE operator_id = ?", operator);
        jdbc.update("DELETE FROM bus_operators WHERE id = ?", operator);
        jdbc.update("DELETE FROM routes WHERE id = ?", route);
        jdbc.update("DELETE FROM locations WHERE id IN (?, ?)", origin, destination);
        jdbc.update("DELETE FROM users WHERE id IN (?, ?, ?, ?)", user, otherUser, admin, secondAdmin);
    }

    // The test signs tokens directly, as if these administrators already completed 2FA.
    Long insertUser(String role, String name) {
        return jdbc.queryForObject("""
            INSERT INTO users(full_name,email,password,phone,role_id,status,email_verified,totp_enabled,totp_secret_encrypted)
            VALUES ('Test', ?, 'test-hash', '0901234567', (SELECT id FROM roles WHERE name = ?), 'ACTIVE', true, ?, ?) RETURNING id
            """, Long.class, name + suffix + "@admin-test.test", role, role.equals("ADMIN"),
                role.equals("ADMIN") ? new byte[]{1} : null);
    }

    Long insertVehicle(int capacity) {
        return jdbc.queryForObject("""
            INSERT INTO vehicles(operator_id,license_plate,vehicle_type,seat_capacity,status)
            VALUES (?, ?, 'SLEEPER', ?, 'ACTIVE') RETURNING id
            """, Long.class, operator, UUID.randomUUID().toString().substring(0, 18).toUpperCase(), capacity);
    }

    String token(Long id) { return "Bearer " + jwt.issue(id).value(); }

    final LocalDateTime departure = LocalDateTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"))
            .toLocalDate().plusDays(2).atTime(8, 0);

    String body(Long vehicleId) {
        return """
            {"routeId":%d,"vehicleId":%d,"departureTime":"%s:00",
             "arrivalTime":"%s:00","price":150000}
            """.formatted(route, vehicleId, departure, departure.plusHours(2));
    }

    Long createTrip() throws Exception {
        String result = mvc.perform(post("/api/admin/trips").header("Authorization", token(admin))
                .contentType(APPLICATION_JSON).content(body(vehicle))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return json.readTree(result).get("id").asLong();
    }

    @Test void databaseOverlapGuardIsReportedAsATripConflict() throws Exception {
        createTrip();
        // Skip TripService's pre-check, as a concurrent writer would, so only the exclusion constraint answers.
        var overlapping = new Trip(null, route, vehicle,
                departure.plusMinutes(30), departure.plusHours(3), new BigDecimal("150000"), 10, 10,
                TripStatus.SCHEDULED);
        var transaction = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> tripRepository.save(overlapping)))
                .isInstanceOf(TripConflictException.class);
    }

    @Test void createdVehicleTimestampIsVietnamTime() throws Exception {
        String result = mvc.perform(post("/api/admin/vehicles").header("Authorization", token(admin))
                        .contentType(APPLICATION_JSON).content("""
                            {"operatorId":%d,"licensePlate":"%s","vehicleType":"SLEEPER","seatCapacity":20}
                            """.formatted(operator, "29B" + suffix.substring(0, 6).toUpperCase())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = json.readTree(result).get("id").asLong();

        assertThat(jdbc.queryForObject(
                "SELECT abs(extract(epoch FROM created_at - LOCALTIMESTAMP)) FROM vehicles WHERE id = ?",
                Double.class, id)).isLessThan(60);
    }

    @Test void createPersistsCapacityStatusAndDetailedResponse() throws Exception {
        Long id = createTrip();
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, id)).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT status FROM trips WHERE id = ?", String.class, id)).isEqualTo("SCHEDULED");
        mvc.perform(get("/api/admin/trips").header("Authorization", token(secondAdmin)).param("routeId", route.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(id))
                .andExpect(jsonPath("$[0].route.origin").value("Origin " + suffix))
                .andExpect(jsonPath("$[0].vehicle.seatCapacity").value(10));
    }

    @Test void sameVehicleCannotRunOverlappingTripsButMayRunBackToBack() throws Exception {
        createTrip();
        mvc.perform(post("/api/admin/trips").header("Authorization", token(admin))
                        .contentType(APPLICATION_JSON).content(body(vehicle)))
                .andExpect(status().isConflict());
        String next = body(vehicle).replace("10:00:00", "12:00:00").replace("08:00:00", "10:00:00");
        mvc.perform(post("/api/admin/trips").header("Authorization", token(admin))
                        .contentType(APPLICATION_JSON).content(next))
                .andExpect(status().isCreated());
    }

    @Test void aSoldTripKeepsItsDepartureAndArrival() throws Exception {
        Long id = createTrip();
        bookings.create(user, id, "Passenger", "0901234567", 1);
        mvc.perform(put("/api/admin/trips/" + id).header("Authorization", token(admin))
                        .contentType(APPLICATION_JSON).content(body(vehicle).replace("08:00:00", "08:30:00")))
                .andExpect(status().isConflict());
        assertThat(jdbc.queryForObject("SELECT departure_time FROM trips WHERE id = ?", LocalDateTime.class, id))
                .isEqualTo(departure);
    }

    @Test void lifecycleCatchesUpAfterMissedDepartureAndArrival() throws Exception {
        Long id = createTrip();
        jdbc.update("""
                UPDATE trips SET departure_time = CURRENT_TIMESTAMP - interval '3 hours',
                    arrival_time = CURRENT_TIMESTAMP - interval '1 hour' WHERE id = ?
                """, id);
        tripLifecycle.advanceTripLifecycle();
        assertThat(jdbc.queryForObject("SELECT status FROM trips WHERE id = ?", String.class, id))
                .isEqualTo("COMPLETED");
    }

    @Test void listIncludesAllStatesAndCombinesOptionalFilters() throws Exception {
        Long id = createTrip();
        jdbc.update("UPDATE trips SET status = 'COMPLETED' WHERE id = ?", id);
        mvc.perform(post("/api/admin/trips").header("Authorization", token(admin))
                .contentType(APPLICATION_JSON).content(body(insertVehicle(10)))).andExpect(status().isCreated());
        mvc.perform(get("/api/admin/trips").header("Authorization", token(admin)).param("routeId", route.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/admin/trips").header("Authorization", token(admin)).param("routeId", route.toString())
                .param("status", "COMPLETED").param("departureDate", departure.toLocalDate().toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(id));
        mvc.perform(get("/api/admin/trips").header("Authorization", token(admin)).param("routeId", route.toString())
                .param("departureDate", departure.toLocalDate().plusDays(1).toString())).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/admin/trips").header("Authorization", token(admin)))
                .andExpect(status().isOk());
    }

    @Test void readAndCreateRequireAdminRoleAndValidJwt() throws Exception {
        for (var request : List.of(get("/api/admin/trips"), post("/api/admin/trips").contentType(APPLICATION_JSON).content(body(vehicle)))) {
            mvc.perform(request).andExpect(status().isUnauthorized());
            mvc.perform(request.header("Authorization", token(user))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/admin/trips").header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/trips").header("Authorization", token(secondAdmin))
                .contentType(APPLICATION_JSON).content(body(vehicle))).andExpect(status().isCreated());
    }

    @Test void invalidCreateAndFiltersAre400AndMissingReferencesAre404() throws Exception {
        for (String invalid : List.of("{}", body(vehicle).replace("150000", "-1"),
                body(vehicle).replace("150000", "1.001"), body(vehicle).replace("10:00:00", "08:00:00"),
                body(vehicle).replace("150000", "10000000000"))) {
            mvc.perform(post("/api/admin/trips").header("Authorization", token(admin))
                    .contentType(APPLICATION_JSON).content(invalid)).andExpect(status().isBadRequest());
        }
        mvc.perform(post("/api/admin/trips").header("Authorization", token(admin))
                .contentType(APPLICATION_JSON).content(body(999999999L))).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/trips").header("Authorization", token(admin)).param("status", "INVALID"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/trips").header("Authorization", token(admin)).param("departureDate", "2026-02-30"))
                .andExpect(status().isBadRequest());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trips WHERE route_id = ?", Integer.class, route)).isZero();
    }

    @Test void createCannotSetSeatCountOrStatusAndAcceptsZeroPrice() throws Exception {
        mvc.perform(post("/api/admin/trips").header("Authorization", token(admin)).contentType(APPLICATION_JSON)
                .content(body(vehicle).replace("150000", "0").replace("}", ",\"availableSeats\":999,\"status\":\"COMPLETED\"}")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/trips").header("Authorization", token(admin)).contentType(APPLICATION_JSON)
                .content(body(vehicle).replace("150000", "0"))).andExpect(status().isCreated())
                .andExpect(jsonPath("$.availableSeats").value(10)).andExpect(jsonPath("$.status").value("SCHEDULED"));
    }

    @Test void updateVehicleKeepsConfirmedSeatsAndReturnsFreshVehicleMapping() throws Exception {
        Long id = createTrip();
        var confirmed = bookings.create(user, id, "Passenger", "0901234567", 3);
        var cancelled = bookings.create(otherUser, id, "Other", "0901234567", 2);
        bookings.cancel(otherUser, false, cancelled.getId());
        Long replacement = insertVehicle(5);
        mvc.perform(put("/api/admin/trips/" + id).header("Authorization", token(secondAdmin))
                .contentType(APPLICATION_JSON).content(body(replacement).replace("150000", "200000")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.availableSeats").value(2))
                .andExpect(jsonPath("$.vehicleId").value(replacement))
                .andExpect(jsonPath("$.vehicle.seatCapacity").value(5));
        assertThat(jdbc.queryForObject("SELECT vehicle_id FROM trips WHERE id = ?", Long.class, id)).isEqualTo(replacement);
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, id)).isEqualTo(2);
        assertThat(bookings.get(user, false, confirmed.getId()).getUnitPrice()).isEqualByComparingTo("150000");
        bookings.cancel(user, false, confirmed.getId());
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, id)).isEqualTo(5);
    }

    @Test void updatingSameVehiclePreservesReservedSeatsAndBookingPrices() throws Exception {
        Long id = createTrip();
        bookings.create(user, id, "Passenger", "0901234567", 4);
        mvc.perform(put("/api/admin/trips/" + id).header("Authorization", token(admin))
                .contentType(APPLICATION_JSON).content(body(vehicle).replace("150000", "200000")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.availableSeats").value(6));
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, id)).isEqualTo(6);
    }

    @Test void insufficientCapacityRollsBackTripAndPreservesBooking() throws Exception {
        Long id = createTrip();
        var booking = bookings.create(user, id, "Passenger", "0901234567", 4);
        Long replacement = insertVehicle(3);
        mvc.perform(put("/api/admin/trips/" + id).header("Authorization", token(admin))
                .contentType(APPLICATION_JSON).content(body(replacement).replace("150000", "200000")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("TRIP_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT vehicle_id FROM trips WHERE id = ?", Long.class, id)).isEqualTo(vehicle);
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, id)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT price FROM trips WHERE id = ?", java.math.BigDecimal.class, id)).isEqualByComparingTo("150000");
        assertThat(bookings.get(user, false, booking.getId()).getStatus().name()).isEqualTo("HELD");
    }

    @Test void updateChecksAuthMissingInvalidReferencesAndTripState() throws Exception {
        Long id = createTrip();
        mvc.perform(put("/api/admin/trips/" + id).contentType(APPLICATION_JSON).content(body(vehicle)))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/admin/trips/" + id).header("Authorization", token(user))
                .contentType(APPLICATION_JSON).content(body(vehicle))).andExpect(status().isForbidden());
        mvc.perform(put("/api/admin/trips/999999999").header("Authorization", token(admin))
                .contentType(APPLICATION_JSON).content(body(vehicle))).andExpect(status().isNotFound());
        mvc.perform(put("/api/admin/trips/" + id).header("Authorization", token(admin))
                .contentType(APPLICATION_JSON).content(body(999999999L))).andExpect(status().isNotFound());
        mvc.perform(put("/api/admin/trips/" + id).header("Authorization", token(admin))
                .contentType(APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        for (String state : List.of("IN_PROGRESS", "COMPLETED", "CANCELLED")) {
            jdbc.update("UPDATE trips SET status = ? WHERE id = ?", state, id);
            mvc.perform(put("/api/admin/trips/" + id).header("Authorization", token(admin))
                    .contentType(APPLICATION_JSON).content(body(vehicle))).andExpect(status().isConflict());
        }
    }

    SaveTripCommand command(Long vehicleId) {
        return new SaveTripCommand(route, vehicleId, departure,
                departure.plusHours(2), new BigDecimal("150000"));
    }

    // Hold a real transaction open, then observe the competing PostgreSQL connection waiting on
    // its row lock before allowing commit. No sleep-based assumptions about thread scheduling.
    Throwable compete(Runnable holder, Supplier<?> contender) throws Exception {
        var held = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        String applicationName = "admin-race-" + suffix;
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> first = pool.submit(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
                holder.run();
                held.countDown();
                try {
                    if (!release.await(15, TimeUnit.SECONDS)) throw new AssertionError("Holder timed out");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(error);
                }
            }));
            assertThat(held.await(10, TimeUnit.SECONDS)).as("Holder acquired lock").isTrue();
            Future<Throwable> second = pool.submit(() -> {
                try {
                    new TransactionTemplate(transactionManager).execute(tx -> {
                        jdbc.queryForObject("SELECT set_config('application_name', ?, true)", String.class, applicationName);
                        return contender.get();
                    });
                    return null;
                } catch (RuntimeException error) {
                    return error;
                }
            });
            boolean waiting = false;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (System.nanoTime() < deadline && !second.isDone()) {
                waiting = Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                    WHERE application_name = ? AND wait_event_type = 'Lock')
                    """, Boolean.class, applicationName));
                if (waiting) break;
                Thread.onSpinWait();
            }
            assertThat(waiting).as("Contender waits on the database lock").isTrue();
            release.countDown();
            first.get(10, TimeUnit.SECONDS);
            return second.get(10, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
    }

    /** Free seats plus held and confirmed seats always add up to the vehicle's capacity. */
    void assertSeatInvariant(Long tripId, int capacity, int takenSeats) {
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId))
                .isEqualTo(capacity - takenSeats);
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE trip_id = ? AND status IN ('HELD', 'CONFIRMED')", Long.class, tripId))
                .isEqualTo(takenSeats);
    }

    @Test @Tag("concurrency") void priceUpdateHoldsBothCatalogueLocksUntilCommit() throws Exception {
        Long id = createTrip();
        assertThat(compete(() -> trips.update(id, command(vehicle)),
                () -> jdbc.queryForObject("SELECT id FROM routes WHERE id = ? FOR NO KEY UPDATE", Long.class, route)))
                .isNull();
        assertThat(compete(() -> trips.update(id, command(vehicle)),
                () -> jdbc.queryForObject("SELECT id FROM vehicles WHERE id = ? FOR NO KEY UPDATE", Long.class, vehicle)))
                .isNull();
    }

    @Test @Tag("concurrency") void bookingWaitsForVehicleChangeAndCannotOversellNewCapacity() throws Exception {
        Long id = createTrip();
        bookings.create(user, id, "First", "0901234567", 3);
        Long replacement = insertVehicle(5);
        Throwable failure = compete(() -> trips.update(id, command(replacement)),
                () -> bookings.create(otherUser, id, "Other", "0901234567", 3));
        assertThat(failure).isInstanceOf(InsufficientSeatsException.class);
        assertThat(jdbc.queryForObject("SELECT vehicle_id FROM trips WHERE id = ?", Long.class, id)).isEqualTo(replacement);
        assertSeatInvariant(id, 5, 3);
    }

    @Test @Tag("concurrency") void vehicleChangeWaitsForBookingThenRejectsInsufficientCapacity() throws Exception {
        Long id = createTrip();
        Long replacement = insertVehicle(3);
        Throwable failure = compete(() -> bookings.create(user, id, "First", "0901234567", 4),
                () -> trips.update(id, command(replacement)));
        assertThat(failure).isInstanceOf(TripConflictException.class);
        assertThat(jdbc.queryForObject("SELECT vehicle_id FROM trips WHERE id = ?", Long.class, id)).isEqualTo(vehicle);
        assertSeatInvariant(id, 10, 4);
    }

    @Test void softCancelIsIdempotentAndKeepsCancelledBookingHistory() throws Exception {
        Long id = createTrip();
        var cancelledBooking = bookings.create(user, id, "Passenger", "0901234567", 2);
        bookings.cancel(user, false, cancelledBooking.getId());
        for (Long actor : List.of(admin, secondAdmin)) {
            mvc.perform(delete("/api/admin/trips/" + id).header("Authorization", token(actor)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(id))
                    .andExpect(jsonPath("$.status").value("CANCELLED"));
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trips WHERE id = ?", Integer.class, id)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, cancelledBooking.getId())).isEqualTo("CANCELLED");
        assertSeatInvariant(id, 10, 0);
    }

    @Test void cancelChecksAuthMissingIdAndNonScheduledStates() throws Exception {
        Long id = createTrip();
        mvc.perform(delete("/api/admin/trips/" + id)).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/admin/trips/" + id).header("Authorization", token(user))).andExpect(status().isForbidden());
        mvc.perform(delete("/api/admin/trips/999999999").header("Authorization", token(admin))).andExpect(status().isNotFound());
        for (String state : List.of("IN_PROGRESS", "COMPLETED")) {
            jdbc.update("UPDATE trips SET status = ? WHERE id = ?", state, id);
            mvc.perform(delete("/api/admin/trips/" + id).header("Authorization", token(admin))).andExpect(status().isConflict());
        }
    }

    @Test @Tag("concurrency") void bookingWaitsForCancellationAndCannotBookCancelledTrip() throws Exception {
        Long id = createTrip();
        Throwable failure = compete(() -> trips.cancel(id),
                () -> bookings.create(user, id, "Passenger", "0901234567", 1));
        assertThat(failure).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM trips WHERE id = ?", String.class, id)).isEqualTo("CANCELLED");
        assertSeatInvariant(id, 10, 0);
    }

    @Test @Tag("concurrency") void cancellationWaitsForHoldAndThenCancelsIt() throws Exception {
        Long id = createTrip();
        Throwable failure = compete(() -> bookings.create(user, id, "Passenger", "0901234567", 1),
                () -> trips.cancel(id));
        assertThat(failure).isNull();
        assertThat(jdbc.queryForObject("SELECT status FROM trips WHERE id = ?", String.class, id)).isEqualTo("CANCELLED");
        // An unconfirmed hold was never paid for, so it is cancelled rather than refunded.
        assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE trip_id = ?", String.class, id)).isEqualTo("CANCELLED");
        assertSeatInvariant(id, 10, 0);
    }

    @Test void cancellationReturnsOnlyNewRefundsInBookingOrder() throws Exception {
        Long id = createTrip();
        var previous = bookings.confirm(user, false, bookings.create(user, id, "Old", "0901234567", 1).getId());
        jdbc.update("UPDATE bookings SET status = 'REFUND_PENDING' WHERE id = ?", previous.getId());
        jdbc.update("UPDATE trips SET available_seats = available_seats + 1 WHERE id = ?", id);
        var first = bookings.confirm(user, false, bookings.create(user, id, "First", "0901234567", 2).getId());
        var second = bookings.confirm(otherUser, false, bookings.create(otherUser, id, "Second", "0901234567", 3).getId());

        var refunds = trips.cancel(id).refunds();
        assertThat(refunds).extracting(refund -> refund.bookingId()).containsExactly(first.getId(), second.getId());
        assertThat(refunds.getFirst().amount()).isEqualByComparingTo(first.getTotalAmount());
        assertThat(refunds.getLast().bookingCode()).isEqualTo(second.getBookingCode());
        assertThat(trips.cancel(id).refunds()).isEmpty();
        assertSeatInvariant(id, 10, 0);
    }

    @Test void cancellingTripWithBookingsQueuesNoticesAndTracksManualRefunds() throws Exception {
        Long id = createTrip();
        var booking = bookings.confirm(user, false, bookings.create(user, id, "Passenger", "0901234567", 2).getId());
        mvc.perform(delete("/api/admin/trips/" + id).header("Authorization", token(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertSeatInvariant(id, 10, 0);

        // Direct delivery in the test profile: one email per refund, sent after the cancellation committed.
        String customerEmail = jdbc.queryForObject("SELECT email FROM users WHERE id = ?", String.class, user);
        verify(cancellationMail).send(eq(customerEmail), eq("Passenger"), anyString(), anyString(), any(),
                eq(booking.getBookingCode()), argThat(refund -> refund.compareTo(booking.getTotalAmount()) == 0), org.mockito.ArgumentMatchers.isNull());
        verifyNoMoreInteractions(cancellationMail);
        mvc.perform(delete("/api/admin/trips/" + id).header("Authorization", token(admin))).andExpect(status().isOk());
        verifyNoMoreInteractions(cancellationMail);

        mvc.perform(delete("/api/bookings/" + booking.getId()).header("Authorization", token(user)))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/bookings/" + booking.getId() + "/refund").header("Authorization", token(user)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/bookings/" + booking.getId() + "/refund").header("Authorization", token(admin)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REFUNDED"));
        assertThat(jdbc.queryForObject("SELECT refunded_at IS NOT NULL FROM bookings WHERE id = ?", Boolean.class, booking.getId())).isTrue();
        mvc.perform(post("/api/admin/bookings/" + booking.getId() + "/refund").header("Authorization", token(admin)))
                .andExpect(status().isBadRequest());
    }

    @Test @Tag("concurrency") void twoDifferentUsersCannotBookTheFinalSeat() throws Exception {
        Long id = createTrip();
        bookings.create(user, id, "Existing", "0901234567", 9);
        Throwable failure = compete(() -> bookings.create(user, id, "First", "0901234567", 1),
                () -> bookings.create(otherUser, id, "Second", "0901234567", 1));
        assertThat(failure).isInstanceOf(InsufficientSeatsException.class);
        assertSeatInvariant(id, 10, 10);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bookings WHERE trip_id = ? AND user_id = ?", Integer.class, id, otherUser)).isZero();
    }

    @Test void adminBookingListIncludesMultipleUsersAndCombinesFiltersWithoutSecrets() throws Exception {
        Long id = createTrip();
        var first = bookings.confirm(user, false, bookings.create(user, id, "First", "0901234567", 2).getId());
        var second = bookings.create(otherUser, id, "Second", "0901234567", 1);
        bookings.cancel(otherUser, false, second.getId());
        for (Long actor : List.of(admin, secondAdmin)) {
            mvc.perform(get("/api/admin/bookings").header("Authorization", token(actor)).param("tripId", id.toString()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[0].password").doesNotExist())
                    .andExpect(jsonPath("$[0].email").doesNotExist())
                    .andExpect(jsonPath("$[0].user").doesNotExist());
        }
        mvc.perform(get("/api/admin/bookings").header("Authorization", token(admin)).param("userId", user.toString())
                .param("tripId", id.toString()).param("status", "CONFIRMED"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(first.getId()));
        mvc.perform(get("/api/admin/bookings").header("Authorization", token(admin)).param("status", "CANCELLED")
                .param("userId", otherUser.toString())).andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(second.getId()));
        mvc.perform(get("/api/admin/bookings").header("Authorization", token(admin)).param("userId", user.toString())
                .param("status", "CANCELLED")).andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/admin/bookings").header("Authorization", token(secondAdmin))).andExpect(status().isOk());
    }

    @Test void bookingListRequiresAdminAndRejectsInvalidFilters() throws Exception {
        mvc.perform(get("/api/admin/bookings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/bookings").header("Authorization", token(user))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/bookings").header("Authorization", "Bearer invalid")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/bookings").header("Authorization", token(admin)).param("status", "INVALID"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/bookings").header("Authorization", token(admin)).param("userId", "invalid"))
                .andExpect(status().isBadRequest());
    }

    @Test void bothAdminRolesUseExistingBookingDetailAndCancellationWhileUserOwnershipRemainsEnforced() throws Exception {
        Long id = createTrip();
        for (Long actor : List.of(admin, secondAdmin)) {
            var booking = bookings.create(user, id, "Passenger", "0901234567", 1);
            mvc.perform(get("/api/bookings/" + booking.getId()).header("Authorization", token(otherUser)))
                    .andExpect(status().isForbidden());
            mvc.perform(delete("/api/bookings/" + booking.getId()).header("Authorization", token(otherUser)))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/bookings/" + booking.getId()).header("Authorization", token(actor)))
                    .andExpect(status().isOk());
            mvc.perform(delete("/api/bookings/" + booking.getId()).header("Authorization", token(actor)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        }
        assertSeatInvariant(id, 10, 0);
    }

    @Test void swaggerHasExactlyFiveAdminOperationsAndUsesExistingBearerScheme() throws Exception {
        var document = json.readTree(mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString());
        var paths = document.get("paths");
        for (String path : List.of("/api/admin/trips", "/api/admin/trips/{tripId}", "/api/admin/bookings")) {
            var item = paths.get(path);
            assertThat(item).isNotNull();
            item.properties().forEach(entry -> assertThat(entry.getValue().get("security").toString()).contains("bearerAuth"));
        }
        assertThat(paths.get("/api/admin/trips").size()).isEqualTo(2);
        assertThat(paths.get("/api/admin/trips").get("post").get("responses").has("201")).isTrue();
        assertThat(paths.get("/api/admin/trips/{tripId}").size()).isEqualTo(2);
        assertThat(paths.get("/api/admin/bookings").size()).isEqualTo(1);
        assertThat(paths.has("/api/admin/bookings/{bookingId}")).isFalse();
        assertThat(paths.has("/api/admin/bookings/{bookingId}/status")).isFalse();
        assertThat(document.at("/components/securitySchemes/bearerAuth/scheme").asText()).isEqualTo("bearer");
    }

    @Test void flushedTripUpdateRollsBackVehicleSeatsAndPriceWhenTransactionFails() throws Exception {
        Long id = createTrip();
        bookings.create(user, id, "Passenger", "0901234567", 3);
        Long replacement = insertVehicle(5);
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            trips.update(id, command(replacement));
            throw new IllegalStateException("Force transaction rollback after trip flush");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT vehicle_id FROM trips WHERE id = ?", Long.class, id)).isEqualTo(vehicle);
        assertSeatInvariant(id, 10, 3);
    }

    @Test void refreshingChangedTripPreservesOtherManagedEntitiesAndTheirPendingChanges() throws Exception {
        Long id = createTrip();
        var booking = bookings.create(user, id, "Passenger", "0901234567", 3);
        Long replacement = insertVehicle(5);
        new TransactionTemplate(transactionManager).executeWithoutResult(tx -> {
            var managedBooking = entityManager.find(com.example.busbooking.reservation.internal.persistence.BookingEntity.class, booking.getId());
            managedBooking.setPassengerName("Updated passenger");
            var updated = trips.update(id, command(replacement));
            assertThat(jdbc.queryForObject("SELECT seat_capacity FROM trips WHERE id = ?", Integer.class, id))
                    .isEqualTo(5);
            assertThat(updated.availableSeats()).isEqualTo(2);
            assertThat(entityManager.contains(managedBooking)).isTrue();
            managedBooking.setPassengerPhone("0907654321");
        });
        assertThat(jdbc.queryForObject("SELECT passenger_name FROM bookings WHERE id = ?", String.class, booking.getId()))
                .isEqualTo("Updated passenger");
        assertThat(jdbc.queryForObject("SELECT passenger_phone FROM bookings WHERE id = ?", String.class, booking.getId()))
                .isEqualTo("0907654321");
        assertSeatInvariant(id, 5, 3);
    }

    @Test void inactiveRouteAndMaintenanceVehicleAreRejectedForCreateAndUpdate() throws Exception {
        Long id = createTrip();
        jdbc.update("UPDATE routes SET status = 'INACTIVE' WHERE id = ?", route);
        for (var request : List.of(post("/api/admin/trips"), put("/api/admin/trips/" + id))) {
            mvc.perform(request.header("Authorization", token(admin)).contentType(APPLICATION_JSON).content(body(vehicle)))
                    .andExpect(status().isBadRequest());
        }
        jdbc.update("UPDATE routes SET status = 'ACTIVE' WHERE id = ?", route);
        jdbc.update("UPDATE vehicles SET status = 'MAINTENANCE' WHERE id = ?", vehicle);
        for (var request : List.of(post("/api/admin/trips"), put("/api/admin/trips/" + id))) {
            mvc.perform(request.header("Authorization", token(admin)).contentType(APPLICATION_JSON).content(body(vehicle)))
                    .andExpect(status().isBadRequest());
        }
        assertSeatInvariant(id, 10, 0);
    }
}
