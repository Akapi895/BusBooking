package com.example.busbooking.integration;

import com.example.busbooking.workflows.internal.trip.TripScheduling;
import com.example.busbooking.reservation.internal.web.BookingResponse;
import com.example.busbooking.reservation.internal.booking.BookingAdmission;
import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.reservation.internal.booking.BookingStatus;
import com.example.busbooking.reservation.api.read.TripReadQueries;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.identity.internal.security.JwtService;
import com.example.busbooking.discovery.api.TripView;
import tools.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.example.busbooking.reservation.internal.booking.HoldExpiredException;
import com.example.busbooking.platform.api.TravelTime;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "booking.cancellation-notice-minutes=60")
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class TripBookingIntegrationTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired JwtService jwt;
    @Autowired BookingService bookingService;
    @Autowired TripReadQueries tripReads;
    @Autowired BookingAdmission admission;
    @org.springframework.beans.factory.annotation.Value("${booking.max-in-flight-per-trip:2}") int admissionLimit;
    @Autowired io.micrometer.core.instrument.MeterRegistry metrics;
    @Autowired TripScheduling scheduling;
    @Autowired PlatformTransactionManager transactions;
    @Autowired ObjectMapper json;

    private final String fixture = "it_" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
    private Long userId;
    private Long otherUserId;
    private Long adminId;
    private Long originId;
    private Long destinationId;
    private Long routeId;
    private Long vehicleId;
    private Long tripId;
    private final java.time.LocalDate day = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusDays(2);

    @BeforeEach
    void seed() {
        String suffix = fixture + "_" + UUID.randomUUID().toString().replace("-", "").substring(0, 6);
        Long userRole = roleId("USER");
        Long adminRole = roleId("ADMIN");
        userId = insertUser("user_" + suffix + "@example.com", userRole, false);
        otherUserId = insertUser("other_" + suffix + "@example.com", userRole, false);
        adminId = insertUser("admin_" + suffix + "@example.com", adminRole, true);
        originId = insertLocation("Origin " + suffix);
        destinationId = insertLocation("Destination " + suffix);
        routeId = jdbc.queryForObject("""
                INSERT INTO routes (origin_id, destination_id, estimated_duration_minutes, status)
                VALUES (?, ?, 120, 'ACTIVE') RETURNING id
                """, Long.class, originId, destinationId);
        Long operatorId = jdbc.queryForObject("""
                INSERT INTO bus_operators (name, address, phone, email, status)
                VALUES (?, 'Test address', '0900000000', ?, 'ACTIVE') RETURNING id
                """, Long.class, "Operator " + suffix, "operator_" + suffix + "@example.com");
        vehicleId = jdbc.queryForObject("""
                INSERT INTO vehicles (operator_id, license_plate, vehicle_type, seat_capacity, status)
                VALUES (?, ?, 'SLEEPER', 10, 'ACTIVE') RETURNING id
                """, Long.class, operatorId, ("T-" + suffix.substring(0, Math.min(17, suffix.length()))).toUpperCase());
        tripId = insertTrip(day.atTime(8, 0), 4, "SCHEDULED");
    }

    @Test
    void adminFiltersMatchCountsAndReturnedBookingState() {
        var held = bookingService.create(userId, tripId, "First Rider", "0901234567", 1, null);
        var other = bookingService.create(otherUserId, tripId, "Second Rider", "0901234567", 1, null);
        var confirmed = bookingService.confirm(userId, false, held.getId());
        assertThat(confirmed.getStatus()).isEqualTo(BookingStatus.CONFIRMED);
        assertThat(confirmed.getHoldExpiresAt()).isNull();
        assertThat(confirmed.getBookingCode()).isEqualTo(held.getBookingCode());
        var page = bookingService.adminPage(userId, tripId, BookingStatus.CONFIRMED, 0, 1);
        assertThat(page.totalElements()).isOne();
        assertThat(page.items().getFirst().getId()).isEqualTo(held.getId());
        assertThat(bookingService.adminPage(null, tripId, null, 0, 1).totalElements()).isEqualTo(2);
        assertThat(bookingService.adminPage(null, tripId, BookingStatus.HELD, 0, 1)
                .items().getFirst().getId()).isEqualTo(other.getId());
        var beyond = bookingService.adminPage(otherUserId, null, BookingStatus.HELD, 1, 1);
        assertThat(beyond.items()).isEmpty();
        assertThat(beyond.totalElements()).isOne();

        insertTrip(day.plusDays(1).atStartOfDay(), 4, "SCHEDULED");
        var trips = tripReads.listForAdmin(routeId, TripStatus.SCHEDULED, day, new PageQuery(0, 1));
        assertThat(trips.totalElements()).isOne();
        assertThat(trips.items().getFirst().id()).isEqualTo(tripId);
        assertThat(tripReads.listForAdmin(routeId, null, null, new PageQuery(1, 1)).totalElements()).isEqualTo(2);
        assertThat(tripReads.listForAdmin(routeId, TripStatus.CANCELLED, day, new PageQuery(0, 1))
                .items()).isEmpty();
    }

    @Test
    void cancellationUsesThePolicyAtHoldTimeEvenAfterConfirmation() {
        var now = java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
        long trip = insertTrip(now.plusMinutes(45), 4, "SCHEDULED");
        // Simulate a hold made by the previous release, which omitted the new column.
        var first = bookingService.create(userId, trip, "First", "0901234567", 1);
        jdbc.update("UPDATE bookings SET cancellation_notice_minutes = DEFAULT WHERE id = ?", first.getId());
        var newer = bookingService.create(userId, trip, "Second", "0901234567", 1);
        assertThat(newer.getCancellationNoticeMinutes()).isEqualTo(60);
        bookingService.confirm(userId, false, first.getId());
        bookingService.confirm(userId, false, newer.getId());
        assertThat(bookingService.cancel(userId, false, first.getId()).getCancellationNoticeMinutes()).isEqualTo(30);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> bookingService.cancel(userId, false, newer.getId()))
                .hasMessageContaining("cancellation window");
        bookingService.cancel(adminId, true, newer.getId());
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, trip)).isEqualTo(4);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM bookings WHERE user_id IN (?, ?, ?)", userId, otherUserId, adminId);
        jdbc.update("DELETE FROM trips WHERE route_id = ?", routeId);
        jdbc.update("DELETE FROM vehicles WHERE id = ?", vehicleId);
        jdbc.update("DELETE FROM bus_operators WHERE email LIKE ?", "operator_" + fixture + "%");
        jdbc.update("DELETE FROM routes WHERE id = ?", routeId);
        jdbc.update("DELETE FROM locations WHERE id IN (?, ?)", originId, destinationId);
        jdbc.update("DELETE FROM users WHERE id IN (?, ?, ?)", userId, otherUserId, adminId);
    }

    @Test
    void rollingBackCancellationRestoresTheBookingSeatsAndAuditTrail() {
        var booking = bookingService.create(userId, tripId, "Refund Rollback", "0901234567", 1, null);
        bookingService.confirm(userId, false, booking.getId());
        var tx = new TransactionTemplate(transactions);
        tx.executeWithoutResult(status -> {
            assertThat(scheduling.cancel(tripId).refunds()).hasSize(1);
            assertThat(cancellationEvents()).isOne();
            status.setRollbackOnly();
        });
        assertThat(cancellationEvents()).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, booking.getId()))
                .isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ? AND status = 'SCHEDULED'",
                Integer.class, tripId)).isEqualTo(3);
    }

    private int cancellationEvents() {
        return jdbc.queryForObject("SELECT count(*) FROM audit.audit_log WHERE action = 'trip.cancelled' AND subject_id = ?",
                Integer.class, tripId.toString());
    }

    @Test
    void routeDayFirstPageCountsOnlyBookableTripsAndMatchesLaterPages() {
        insertTrip(day.atTime(11, 0), 0, "SCHEDULED");
        insertTrip(day.atTime(14, 0), 4, "CANCELLED");
        var last = insertTrip(day.atTime(17, 0), 3, "SCHEDULED");
        insertTrip(day.plusDays(1).atStartOfDay(), 4, "SCHEDULED");

        var first = tripReads.searchBookable(List.of(routeId), day, 0, 1);
        var next = tripReads.searchBookable(List.of(routeId), day, 1, 1);
        assertThat(first.totalElements()).isEqualTo(2);
        assertThat(next.totalElements()).isEqualTo(first.totalElements());
        assertThat(first.items()).containsExactly(tripReads.findTrip(tripId).orElseThrow());
        assertThat(next.items()).containsExactly(tripReads.findTrip(last).orElseThrow());
        var empty = tripReads.searchBookable(List.of(routeId), day.plusDays(2), 0, 1);
        assertThat(empty.items()).isEmpty();
        assertThat(empty.totalElements()).isZero();
    }

    @Test
    @Order(1)
    void tripSearchSupportsFiltersWholeDateAndDetailedResponse() throws Exception {
        insertTrip(day.atTime(23, 59), 3, "SCHEDULED");
        insertTrip(day.plusDays(1).atTime(1, 59), 2, "SCHEDULED");

        MvcResult result = mvc.perform(get("/api/trips")
                        .param("originId", originId.toString())
                        .param("destinationId", destinationId.toString())
                        .param("departureDate", day.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].departureTime").value(day + "T08:00:00"))
                .andExpect(jsonPath("$[1].departureTime").value(day + "T23:59:00"))
                .andExpect(jsonPath("$[0].route.origin").value(org.hamcrest.Matchers.startsWith("Origin " + fixture)))
                .andExpect(jsonPath("$[0].route.destination").value(org.hamcrest.Matchers.startsWith("Destination " + fixture)))
                .andExpect(jsonPath("$[0].vehicle.vehicleType").value("SLEEPER"))
                .andExpect(jsonPath("$[0].vehicle.operatorName").value(org.hamcrest.Matchers.startsWith("Operator " + fixture)))
                .andReturn();

        TripView[] trips = json.readValue(result.getResponse().getContentAsString(), TripView[].class);
        assertThat(trips[0].routeId()).isEqualTo(routeId);
        assertThat(trips[0].vehicleId()).isEqualTo(vehicleId);

        mvc.perform(get("/api/trips").param("compact", "true").param("size", "1")
                        .param("originId", originId.toString()).param("destinationId", destinationId.toString())
                        .param("departureDate", day.toString()))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Total-Count", "2"))
                .andExpect(header().string("X-Total-Pages", "2"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(trips[0].id()))
                .andExpect(jsonPath("$[0].origin").value(trips[0].origin()))
                .andExpect(jsonPath("$[0].operatorName").value(trips[0].operatorName()))
                .andExpect(jsonPath("$[0].availableSeats").value(trips[0].availableSeats()))
                .andExpect(jsonPath("$[0].route").doesNotExist())
                .andExpect(jsonPath("$[0].vehicle").doesNotExist())
                .andExpect(jsonPath("$[0].routeId").doesNotExist())
                .andExpect(jsonPath("$[0].vehicleId").doesNotExist());
    }

    @Test
    @Order(2)
    void tripSearchAndGetHandleEmptyInvalidAndMissingRequests() throws Exception {
        mvc.perform(get("/api/trips").param("originId", "not-a-number"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_REQUEST"));
        mvc.perform(get("/api/trips").param("departureDate", "2026-02-30"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/trips").param("originId", "999999999"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/trips/" + (tripId + 999999)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    @Order(3)
    void bookingLifecyclePersistsValuesProtectsOwnershipAndRestoresSeats() throws Exception {
        String token = jwt.issue(userId).value();
        String body = """
                {"tripId":%d,"passengerName":"Nguyen Van A","passengerPhone":"0901234567","quantity":2}
                """.formatted(tripId);

        MvcResult created = mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + token)
                        .contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tripId").value(tripId))
                .andExpect(jsonPath("$.quantity").value(2))
                .andExpect(jsonPath("$.unitPrice").value(150000.00))
                .andExpect(jsonPath("$.totalAmount").value(300000.00))
                .andExpect(jsonPath("$.status").value("HELD"))
                .andExpect(jsonPath("$.holdExpiresAt").isNotEmpty())
                .andExpect(jsonPath("$.bookingCode").value(org.hamcrest.Matchers.hasLength(23)))
                .andReturn();
        BookingResponse booking = json.readValue(created.getResponse().getContentAsString(), BookingResponse.class);
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isEqualTo(2);

        // Another user's booking is indistinguishable from a missing one.
        mvc.perform(post("/api/bookings/" + booking.id() + "/confirm").header("Authorization", "Bearer " + jwt.issue(otherUserId).value()))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("NOT_FOUND"));
        mvc.perform(post("/api/bookings/" + booking.id() + "/confirm").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.holdExpiresAt").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId))
                .as("Confirming keeps the held seats").isEqualTo(2);

        mvc.perform(get("/api/bookings/" + booking.id()).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(booking.id()));
        mvc.perform(get("/api/bookings/" + booking.id()).header("Authorization", "Bearer " + jwt.issue(otherUserId).value()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/bookings/" + booking.id()).header("Authorization", "Bearer " + jwt.issue(adminId).value()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/users/me/bookings").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(booking.id()))
                .andExpect(jsonPath("$[0].trip.origin").value(org.hamcrest.Matchers.startsWith("Origin ")))
                .andExpect(jsonPath("$[0].trip.destination").value(org.hamcrest.Matchers.startsWith("Destination ")))
                .andExpect(jsonPath("$[0].trip.departureTime").isNotEmpty())
                .andExpect(jsonPath("$[0].trip.operatorName").value(org.hamcrest.Matchers.startsWith("Operator ")));
        mvc.perform(delete("/api/bookings/" + booking.id()).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isEqualTo(4);
        mvc.perform(delete("/api/bookings/" + booking.id()).header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(booking.id()))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        mvc.perform(delete("/api/bookings/" + booking.id())
                        .header("Authorization", "Bearer " + jwt.issue(otherUserId).value()))
                .andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isEqualTo(4);
        // One audit row each for the confirmation and the first cancellation; repeats change nothing.
        assertThat(jdbc.queryForList("""
                SELECT action FROM audit.audit_log WHERE subject_type = 'booking' AND subject_id = ? AND actor_id = ?
                """, String.class, booking.id().toString(), userId))
                .containsExactlyInAnyOrder("booking.confirmed", "booking.cancelled");
    }

    @Test
    void confirmingDifferentBookingsOnOneTripCanOverlap() {
        var first = bookingService.create(userId, tripId, "First Rider", "0901234567", 1, null);
        var second = bookingService.create(otherUserId, tripId, "Second Rider", "0901234567", 1, null);
        try (var worker = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult(tx -> {
                bookingService.confirm(userId, false, first.getId());
                // Keep the first transaction open. Only the booking rows need exclusive locks.
                var status = CompletableFuture.supplyAsync(
                        () -> bookingService.confirm(otherUserId, false, second.getId()).getStatus(), worker);
                assertThat(status.orTimeout(5, TimeUnit.SECONDS).join()).isEqualTo(BookingStatus.CONFIRMED);
            });
        }
    }

    @Test
    void confirmationWaitingForTripLockObservesTheCommittedCancellation() throws Exception {
        var held = bookingService.create(userId, tripId, "Waiting Rider", "0901234567", 1, null);
        try (var worker = Executors.newSingleThreadExecutor()) {
            var confirmation = new TransactionTemplate(transactions).execute(tx -> {
                jdbc.queryForObject("SELECT id FROM trips WHERE id = ? FOR NO KEY UPDATE", Long.class, tripId);
                int pid = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                var pending = worker.submit(() -> bookingService.confirm(userId, false, held.getId()));
                // Confirmation must wait for the trip before it can lock the booking.
                org.awaitility.Awaitility.await().atMost(2, TimeUnit.SECONDS).until(() ->
                        jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM pg_stat_activity "
                                + "WHERE datname = current_database() AND ? = ANY(pg_blocking_pids(pid)))",
                                Boolean.class, pid));
                bookingService.cancel(userId, false, held.getId());
                return pending;
            });
            assertThatThrownBy(() -> confirmation.get(5, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .hasRootCauseMessage("Only held bookings can be confirmed");
            assertThat(bookingService.get(userId, false, held.getId()).getStatus()).isEqualTo(BookingStatus.CANCELLED);
        }
    }

    @Test
    void simultaneousCancellationRetriesRestoreSeatsOnlyOnce() throws Exception {
        var booking = bookingService.create(userId, tripId, "Cancellation Retry", "0901234567", 2, null);
        String token = jwt.issue(userId).value();
        var ready = new CyclicBarrier(2);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<Void> cancel = () -> {
                ready.await(5, TimeUnit.SECONDS);
                mvc.perform(delete("/api/bookings/" + booking.getId()).header("Authorization", "Bearer " + token))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.status").value("CANCELLED"));
                return null;
            };
            var first = pool.submit(cancel);
            var second = pool.submit(cancel);
            first.get(20, TimeUnit.SECONDS);
            second.get(20, TimeUnit.SECONDS);
        }
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isEqualTo(4);
    }

    @Test
    void expirySkipsAnOccupiedTripThenRestoresItsSeatsOnce() throws Exception {
        var booking = bookingService.create(userId, tripId, "Expiry Retry", "0901234567", 2, null);
        jdbc.update("UPDATE bookings SET hold_expires_at = LOCALTIMESTAMP - INTERVAL '1 hour' WHERE id = ?",
                booking.getId());

        try (var worker = Executors.newSingleThreadExecutor()) {
            new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
                jdbc.queryForObject("SELECT id FROM trips WHERE id = ? FOR UPDATE", Long.class, tripId);
                try {
                    worker.submit(bookingService::expireHolds).get(5, TimeUnit.SECONDS);
                } catch (Exception exception) {
                    throw new AssertionError("Expiry should skip a locked trip", exception);
                }
                assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, booking.getId()))
                        .isEqualTo("HELD");
                assertThat(bookingService.holdExpiryLagSeconds()).isGreaterThan(60);
            });
        }
        bookingService.expireHolds();
        bookingService.expireHolds();
        assertThat(bookingService.holdExpiryLagSeconds()).isZero();
        assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, booking.getId()))
                .isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId))
                .isEqualTo(4);
    }

    @Test
    void expiryCommitsABoundedBatchAndDrainsTheRemainder() {
        jdbc.update("""
                WITH created AS (
                    INSERT INTO trips (route_id, vehicle_id, departure_time, arrival_time, price,
                                       available_seats, seat_capacity, status)
                    SELECT ?, ?, ?::timestamp + i * interval '3 hours', ?::timestamp + i * interval '3 hours',
                           150000, 8, 10, 'SCHEDULED' FROM generate_series(1, 130) i
                    RETURNING id
                )
                INSERT INTO bookings (booking_code, user_id, trip_id, passenger_name, passenger_phone,
                                      quantity, unit_price, total_amount, status, booked_at, hold_expires_at)
                SELECT 'expiry-batch-' || id || '-' || ticket, ?, id, 'Expired Passenger', '0901234567',
                       1, 150000, 150000, 'HELD', LOCALTIMESTAMP - interval '2 hours',
                       LOCALTIMESTAMP - interval '1 hour'
                  FROM created CROSS JOIN generate_series(1, 2) ticket
                """, routeId, vehicleId, day.plusDays(2).atStartOfDay(), day.plusDays(2).atTime(2, 0), userId);

        assertThat(bookingService.expireHolds()).isTrue();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM bookings WHERE user_id = ? AND status = 'HELD'
                """, Integer.class, userId)).isEqualTo(4);
        assertThat(bookingService.expireHolds()).isFalse();
        assertThat(bookingService.expireHolds()).isFalse();
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM bookings b JOIN trips t ON t.id = b.trip_id
                WHERE b.user_id = ? AND b.status = 'EXPIRED' AND t.available_seats = t.seat_capacity
                """, Integer.class, userId)).isEqualTo(260);
    }

    /**
     * The expiry job runs on every replica with no leader. Three "instances" run it at once while owners try
     * to confirm holds on both sides of their deadline. Every hold must end either CONFIRMED (seat kept) or EXPIRED
     * (seat returned exactly once), and a hold that had already lapsed is never confirmed.
     */
    @Test
    void expiryOnSeveralInstancesRacingConfirmationsReleasesEachLapsedHoldOnce() throws Exception {
        Long secondTripId = insertTrip(day.plusDays(1).atTime(8, 0), 4, "SCHEDULED");
        List<Long> holds = new ArrayList<>();
        for (Long trip : List.of(tripId, secondTripId)) {
            for (int i = 0; i < 4; i++) {
                holds.add(bookingService.create(userId, trip, "Race " + i, "0901234567", 1, null).getId());
            }
        }
        // Even holds lapsed long ago; odd holds lapse while the confirmations are still arriving.
        LocalDateTime deadline = TravelTime.now(Clock.systemUTC()).plus(Duration.ofMillis(150));
        Set<Long> lapsedBeforeStart = new HashSet<>();
        for (int i = 0; i < holds.size(); i++) {
            boolean lapsed = i % 2 == 0;
            if (lapsed) lapsedBeforeStart.add(holds.get(i));
            jdbc.update("UPDATE bookings SET hold_expires_at = ? WHERE id = ?",
                    lapsed ? deadline.minusHours(1) : deadline, holds.get(i));
        }

        var start = new CountDownLatch(1);
        Set<Long> confirmed = ConcurrentHashMap.newKeySet();
        try (var pool = Executors.newFixedThreadPool(holds.size() + 3)) {
            List<Future<?>> work = new ArrayList<>();
            for (int instance = 0; instance < 3; instance++) {
                work.add(pool.submit(() -> {
                    start.await();
                    for (int tick = 0; tick < 15; tick++) {
                        bookingService.expireHolds();
                        Thread.sleep(20);
                    }
                    return null;
                }));
            }
            for (int i = 0; i < holds.size(); i++) {
                Long id = holds.get(i);
                long delay = i * 40L;
                work.add(pool.submit(() -> {
                    start.await();
                    Thread.sleep(delay);
                    try {
                        bookingService.confirm(userId, false, id);
                        confirmed.add(id);
                    } catch (HoldExpiredException lapsed) {
                        // the other legitimate outcome
                    }
                    return null;
                }));
            }
            start.countDown();
            for (var task : work) task.get(30, TimeUnit.SECONDS);
        }
        while (!TravelTime.now(Clock.systemUTC()).isAfter(deadline)) Thread.sleep(20);
        bookingService.expireHolds();

        assertThat(confirmed).doesNotContainAnyElementsOf(lapsedBeforeStart);
        for (Long id : holds) {
            String status = jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, id);
            assertThat(status).as("booking %d", id).isEqualTo(confirmed.contains(id) ? "CONFIRMED" : "EXPIRED");
        }
        for (Long trip : List.of(tripId, secondTripId)) {
            Integer kept = jdbc.queryForObject(
                    "SELECT COALESCE(sum(quantity), 0)::int FROM bookings WHERE trip_id = ? AND status = 'CONFIRMED'",
                    Integer.class, trip);
            assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, trip))
                    .as("trip %d", trip).isEqualTo(4 - kept);
        }
    }

    @Test
    @Order(4)
    void bookingRejectsMissingInvalidAuthValidationAndInsufficientSeats() throws Exception {
        String body = """
                {"tripId":%d,"passengerName":"A","passengerPhone":"0901234567","quantity":1}
                """.formatted(tripId);
        mvc.perform(post("/api/bookings").contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/bookings").header("Authorization", "Bearer invalid")
                        .contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + jwt.issue(userId).value())
                        .contentType(APPLICATION_JSON).content(body.replace("\"quantity\":1", "\"quantity\":0")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("VALIDATION_ERROR"));
        mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + jwt.issue(userId).value())
                        .contentType(APPLICATION_JSON).content(body.replace("\"quantity\":1", "\"quantity\":1,\"unitPrice\":1")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("INVALID_REQUEST"));
        String tooMany = body.replace("\"quantity\":1", "\"quantity\":5");
        mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + jwt.issue(userId).value())
                        .contentType(APPLICATION_JSON).content(tooMany))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("INSUFFICIENT_SEATS"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bookings WHERE trip_id = ?", Long.class, tripId)).isZero();
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isEqualTo(4);
    }

    @Test
    void postgresLockTimeoutIsRetryableWithTheSameKeyAndCountedOnce() throws Exception {
        String token = "Bearer " + jwt.issue(userId).value();
        String body = """
                {"tripId":%d,"passengerName":"Locked trip","passengerPhone":"0901234567","quantity":1}
                """.formatted(tripId);
        var counter = metrics.counter("booking.hold.rejections", "reason", "db_lock");
        double before = counter.count();
        try (var lock = jdbc.getDataSource().getConnection()) {
            lock.setAutoCommit(false);
            try (var statement = lock.prepareStatement("SELECT id FROM trips WHERE id = ? FOR UPDATE")) {
                statement.setLong(1, tripId);
                try (var row = statement.executeQuery()) {
                    assertThat(row.next()).isTrue();
                }
                mvc.perform(post("/api/bookings").header("Authorization", token)
                                .header("Idempotency-Key", "locked").contentType(APPLICATION_JSON).content(body))
                        .andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After", "1"))
                        .andExpect(jsonPath("$.error").value("SERVICE_UNAVAILABLE"));
                assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_idempotency WHERE user_id=?",
                        Long.class, userId)).isZero();
            } finally {
                lock.rollback();
            }
        }
        assertThat(counter.count()).isEqualTo(before + 1);
        mvc.perform(post("/api/bookings").header("Authorization", token)
                        .header("Idempotency-Key", "locked").contentType(APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id=?", Integer.class, tripId)).isEqualTo(3);
    }

    @Test
    void saturatedTripRejectsWithRetryAfterWhileAnotherTripCanStillBook() throws Exception {
        long another = insertTrip(day.plusDays(1).atTime(8, 0), 4, "SCHEDULED");
        String auth = "Bearer " + jwt.issue(userId).value();
        String body = """
                {"tripId":%d,"passengerName":"Concurrent","passengerPhone":"0901234567","quantity":1}
                """;
        int permits = admissionLimit;
        var occupied = new CountDownLatch(permits);
        var release = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(permits)) {
            var holders = new ArrayList<Future<Boolean>>();
            try {
                for (int i = 0; i < permits; i++) {
                    holders.add(pool.submit(() -> admission.run(tripId, () -> {
                        occupied.countDown();
                        try {
                            return release.await(15, TimeUnit.SECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                    })));
                }
                assertThat(occupied.await(5, TimeUnit.SECONDS)).isTrue();
                mvc.perform(post("/api/bookings").header("Authorization", auth)
                                .contentType(APPLICATION_JSON).content(body.formatted(tripId)))
                        .andExpect(status().isServiceUnavailable()).andExpect(header().string("Retry-After", "1"))
                        .andExpect(jsonPath("$.error").value("SERVICE_UNAVAILABLE"));
                mvc.perform(post("/api/bookings").header("Authorization", auth)
                                .contentType(APPLICATION_JSON).content(body.formatted(another)))
                        .andExpect(status().isCreated());
                assertThat(jdbc.queryForObject("SELECT count(*) FROM bookings WHERE trip_id = ?", Long.class, tripId)).isZero();
            } finally {
                release.countDown();
            }
            for (var holder : holders) assertThat(holder.get()).isTrue();
        }
    }

    @Test
    @Order(5)
    void concurrentRequestsCannotOversellSeats() throws Exception {
        jdbc.update("UPDATE trips SET available_seats = 1 WHERE id = ?", tripId);
        String body = """
                {"tripId":%d,"passengerName":"Concurrent","passengerPhone":"0901234567","quantity":1}
                """.formatted(tripId);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> request = () -> mvc.perform(post("/api/bookings")
                            .header("Authorization", "Bearer " + jwt.issue(userId).value())
                            .contentType(APPLICATION_JSON).content(body))
                    .andReturn().getResponse().getStatus();
            Future<Integer> first = pool.submit(request);
            Future<Integer> second = pool.submit(request);
            int firstStatus = first.get(20, TimeUnit.SECONDS);
            int secondStatus = second.get(20, TimeUnit.SECONDS);
            assertNotEquals(firstStatus, secondStatus);
            assertThat(java.util.List.of(firstStatus, secondStatus))
                    .containsExactlyInAnyOrder(201, 409);
            assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isZero();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM bookings WHERE trip_id = ?", Long.class, tripId)).isEqualTo(1L);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @Order(6)
    void invalidPassengerIsRejectedBeforeReservingSeats() {
        assertThatThrownBy(() -> bookingService.create(
                userId, tripId, " ", "0901234567", 1))
                .isInstanceOf(com.example.busbooking.reservation.internal.booking.InvalidBookingInputException.class)
                .hasMessage("Full name must contain 1 to 100 characters");

        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId))
                .isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bookings WHERE trip_id = ?", Long.class, tripId))
                .isZero();
    }

    @Test
    void bookingInsertFailureRollsBackSeatReservation() {
        assertThatThrownBy(() -> bookingService.create(
                Long.MAX_VALUE, tripId, "Test Passenger", "0901234567", 1))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bookings WHERE trip_id = ?", Long.class, tripId)).isZero();
    }

    @Test
    void tripDepartingWithinTheHourCanBeBookedAndKeepsItsVietnamTime() {
        // Stored times are Vietnam wall clock: a trip one hour away is bookable.
        LocalDateTime departure = LocalDateTime.now(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).plusHours(1).withNano(0);
        Long soon = insertTrip(departure, 3, "SCHEDULED");

        var booking = bookingService.create(userId, soon, "Soon Passenger", "0901234567", 1, null);

        assertThat(booking.getId()).isNotNull();
        assertThat(jdbc.queryForObject("SELECT departure_time FROM trips WHERE id = ?", LocalDateTime.class, soon))
                .isEqualTo(departure);
    }

    private Long roleId(String name) {
        return jdbc.queryForObject("SELECT id FROM roles WHERE name = ?", Long.class, name);
    }

    @Test
    void concurrentHoldsRespectAccountLimitAndRollBackTheLosingKeyAndSeat() throws Exception {
        jdbc.update("UPDATE trips SET seat_capacity=20, available_seats=20 WHERE id=?", tripId);
        var previous = bookingService.create(userId, tripId, "Rider", "0901234567", 9);
        bookingService.confirm(userId, false, previous.getId());
        var start = new CyclicBarrier(2);
        String token = "Bearer " + jwt.issue(userId).value();
        String body = """
                {"tripId":%d,"passengerName":"Rider","passengerPhone":"0901234567","quantity":1}
                """.formatted(tripId);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var requests = new ArrayList<Future<Integer>>();
            for (String key : List.of("quota-a", "quota-b")) {
                requests.add(pool.submit(() -> {
                    start.await(5, TimeUnit.SECONDS);
                    return mvc.perform(post("/api/bookings").header("Authorization", token)
                                    .header("Idempotency-Key", key).contentType(APPLICATION_JSON).content(body))
                            .andReturn().getResponse().getStatus();
                }));
            }
            assertThat(List.of(requests.get(0).get(10, TimeUnit.SECONDS), requests.get(1).get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(201, 400);
        }
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id=?", Integer.class, tripId)).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT sum(quantity) FROM bookings WHERE trip_id=?", Long.class, tripId)).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_idempotency WHERE user_id=?", Long.class, userId)).isOne();
        assertThat(jdbc.queryForObject("SELECT count(booking_id) FROM booking_idempotency WHERE user_id=?", Long.class, userId)).isOne();
    }

    @Test
    void soldOutRecheckPreservesReplayAndAcceptsAnotherHoldAfterCancellation() {
        var last = bookingService.create(userId, tripId, "Final Rider", "0901234567", 4, "final-key");
        var replay = bookingService.create(userId, tripId, "Final Rider", "0901234567", 4, "final-key");
        assertThat(replay.getId()).isEqualTo(last.getId());
        assertThatThrownBy(() -> bookingService.create(otherUserId, tripId, "New Rider", "0901234567", 1, "new-key"))
                .isInstanceOf(com.example.busbooking.reservation.internal.booking.InsufficientSeatsException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM booking_idempotency WHERE user_id = ?",
                Long.class, otherUserId)).isZero();
        bookingService.cancel(userId, false, last.getId());
        assertThat(bookingService.create(otherUserId, tripId, "New Rider", "0901234567", 1, "new-key")
                .getStatus()).isEqualTo(BookingStatus.HELD);
    }

    @Test
    void expiredKeyIsReusableAndConcurrentRenewalsOnlyCreateOneNewHold() throws Exception {
        var old = bookingService.create(userId, tripId, "Rider", "0901234567", 1, "renew");
        jdbc.update("UPDATE booking_idempotency SET expires_at = now() - interval '1 minute' WHERE user_id=?", userId);
        var start = new CyclicBarrier(2);
        Callable<Long> create = () -> {
            start.await(5, TimeUnit.SECONDS);
            return bookingService.create(userId, tripId, "Rider", "0901234567", 1, "renew").getId();
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var one = pool.submit(create);
            var two = pool.submit(create);
            assertThat(one.get(10, TimeUnit.SECONDS)).isNotEqualTo(old.getId()).isEqualTo(two.get(10, TimeUnit.SECONDS));
        }
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id=?", Integer.class, tripId)).isEqualTo(2);
    }

    @Test
    void concurrentRetriesReturnTheOriginalBookingAndRejectDifferentPayload() throws Exception {
        String body = """
                {"tripId":%d,"passengerName":"Retry","passengerPhone":"0901234567","quantity":1}
                """.formatted(tripId);
        String token = "Bearer " + jwt.issue(userId).value();
        Callable<Long> request = () -> {
            var response = mvc.perform(post("/api/bookings").header("Authorization", token)
                            .header("Idempotency-Key", "retry").contentType(APPLICATION_JSON).content(body))
                    .andExpect(status().isCreated()).andReturn();
            return json.readTree(response.getResponse().getContentAsString()).get("id").asLong();
        };
        try (var pool = Executors.newFixedThreadPool(2)) {
            var first = pool.submit(request);
            var second = pool.submit(request);
            assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(second.get(15, TimeUnit.SECONDS));
        }
        mvc.perform(post("/api/bookings").header("Authorization", token)
                        .header("Idempotency-Key", "retry").contentType(APPLICATION_JSON)
                        .content(body.replace("Retry", "Other request")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("IDEMPOTENCY_CONFLICT"));
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId))
                .isEqualTo(3);
    }

    @Test
    void pastTripsAreHiddenAndCannotBeBooked() throws Exception {
        Long past = insertTrip(day.minusDays(30).atTime(8, 0), 4, "SCHEDULED");
        mvc.perform(get("/api/trips").param("originId", originId.toString()).param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(tripId));
        mvc.perform(get("/api/trips").param("originId", originId.toString()).param("page", "1").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0));
        mvc.perform(post("/api/bookings").header("Authorization", "Bearer " + jwt.issue(userId).value())
                        .contentType(APPLICATION_JSON).content("""
                            {"tripId":%d,"passengerName":"Passenger","passengerPhone":"0901234567","quantity":1}
                            """.formatted(past)))
                .andExpect(status().isBadRequest());
    }

    private Long insertUser(String email, Long roleId, boolean enrolled) {
        return jdbc.queryForObject("""
                INSERT INTO users (full_name,email,password,phone,role_id,status,email_verified,totp_enabled,totp_secret_encrypted)
                VALUES (?, ?, 'test-hash', '0900000000', ?, 'ACTIVE', TRUE, ?, ?) RETURNING id
                """, Long.class, email, email, roleId, enrolled, enrolled ? new byte[]{1} : null);
    }

    private Long insertLocation(String name) {
        return jdbc.queryForObject("""
                INSERT INTO locations (name, province, address)
                VALUES (?, 'Test Province', ?) RETURNING id
                """, Long.class, name, name + " address");
    }

    private Long insertTrip(LocalDateTime departure, int seats, String status) {
        return jdbc.queryForObject("""
                INSERT INTO trips (route_id, vehicle_id, departure_time, arrival_time, price, available_seats,
                                   seat_capacity, status)
                VALUES (?, ?, ?, ?, ?, ?, (SELECT seat_capacity FROM vehicles WHERE id = ?), ?) RETURNING id
                """, Long.class, routeId, vehicleId, departure, departure.plusHours(2),
                new BigDecimal("150000.00"), seats, vehicleId, status);
    }

    @Test
    void cancellingAHoldClearsItsExpiry() {
        var hold = bookingService.create(userId, tripId, "Cancelled Hold", "0901234567", 1, null);

        bookingService.cancel(userId, false, hold.getId());

        assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, hold.getId())).isEqualTo("CANCELLED");
        assertThat(jdbc.queryForObject("SELECT hold_expires_at FROM bookings WHERE id = ?", LocalDateTime.class, hold.getId())).isNull();
    }

    @Test
    void lapsedHoldExpiresReturnsSeatsAndCannotBeConfirmed() throws Exception {
        int before = jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId);
        var hold = bookingService.create(userId, tripId, "Expiring Hold", "0901234567", 1, null);
        jdbc.update("UPDATE bookings SET hold_expires_at = hold_expires_at - interval '1 hour' WHERE id = ?", hold.getId());

        bookingService.expireHolds();
        bookingService.expireHolds(); // a second instance running the job must not return the seat again

        assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, hold.getId())).isEqualTo("EXPIRED");
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isEqualTo(before);
        mvc.perform(post("/api/bookings/" + hold.getId() + "/confirm").header("Authorization", "Bearer " + jwt.issue(userId).value()))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("HOLD_EXPIRED"));
    }

    @Test
    void reversePaginationReturnsTheSameOrderAndOnlyTheRemainingRows() throws Exception {
        for (int hour : List.of(10, 12, 14)) insertTrip(day.atTime(hour, 0), 4, "SCHEDULED");
        Long fifth = insertTrip(day.atTime(16, 0), 4, "SCHEDULED");
        Long sixth = insertTrip(day.atTime(18, 0), 4, "SCHEDULED");
        Long seventh = insertTrip(day.atTime(20, 0), 4, "SCHEDULED");
        for (int page : List.of(2, 3)) {
            var result = mvc.perform(get("/api/trips").param("destinationId", destinationId.toString())
                            .param("page", Integer.toString(page)).param("size", "2"))
                    .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "7"))
                    .andExpect(header().string("X-Total-Pages", "4"));
            if (page == 2) {
                result.andExpect(jsonPath("$[0].id").value(fifth)).andExpect(jsonPath("$[1].id").value(sixth));
            } else {
                result.andExpect(jsonPath("$.length()").value(1)).andExpect(jsonPath("$[0].id").value(seventh));
            }
        }
    }

    @Test
    void paginationTotalsMatchFiltersAndExactlyFullLastPage() throws Exception {
        Long later = insertTrip(day.atTime(12, 0), 3, "SCHEDULED");
        insertTrip(day.atTime(15, 0), 0, "SCHEDULED");
        insertTrip(day.atTime(18, 0), 3, "CANCELLED");
        insertTrip(day.plusDays(1).atTime(8, 0), 3, "SCHEDULED");
        for (int page = 0; page < 2; page++) {
            mvc.perform(get("/api/trips").param("originId", originId.toString())
                            .param("departureDate", day.toString()).param("size", "1")
                            .param("page", String.valueOf(page)))
                    .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "2"))
                    .andExpect(header().string("X-Total-Pages", "2"))
                    .andExpect(header().string("X-Page", String.valueOf(page)))
                    .andExpect(header().string("X-Page-Size", "1"))
                    .andExpect(jsonPath("$[0].id").value(page == 0 ? tripId : later));
        }
        mvc.perform(get("/api/trips").param("originId", originId.toString())
                        .param("departureDate", day.toString()).param("page", "2").param("size", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(0))
                .andExpect(header().string("X-Total-Pages", "2"));
        mvc.perform(get("/api/trips").param("originId", destinationId.toString()))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Pages", "0"))
                .andExpect(header().string("X-Total-Count", "0"));
    }

    @Test
    void restoringOwnedHoldsIsReadOnlyAndExpiryReturnsSeatsExactlyOnce() throws Exception {
        var held = bookingService.create(userId, tripId, "Held Passenger", "0901234567", 1, null);
        var confirmed = bookingService.create(userId, tripId, "Confirmed Passenger", "0901234567", 1, null);
        bookingService.confirm(userId, false, confirmed.getId());
        bookingService.create(otherUserId, tripId, "Another User", "0901234567", 1, null);
        String bearer = "Bearer " + jwt.issue(userId).value();
        for (int reload = 0; reload < 2; reload++) {
            mvc.perform(get("/api/users/me/bookings").header("Authorization", bearer)
                            .param("status", "HELD").param("page", "0").param("size", "100"))
                    .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"))
                    .andExpect(header().string("X-Total-Pages", "1"))
                    .andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(held.getId()));
            mvc.perform(get("/api/bookings/" + held.getId()).header("Authorization", bearer))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("HELD"));
        }
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM bookings WHERE trip_id = ?", Long.class, tripId)).isEqualTo(3);
        mvc.perform(get("/api/users/me/bookings").header("Authorization", bearer).param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Pages", "2"))
                .andExpect(header().string("X-Total-Count", "2"));
        mvc.perform(get("/api/users/me/bookings").header("Authorization", bearer)
                        .param("size", "1").param("page", "2"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "2"))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/users/me/bookings").header("Authorization", bearer)
                        .param("status", "CONFIRMED").param("size", "1").param("page", "1"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"))
                .andExpect(jsonPath("$.length()").value(0));
        jdbc.update("UPDATE bookings SET hold_expires_at = hold_expires_at - interval '1 hour' WHERE id = ?", held.getId());
        bookingService.expireHolds();
        bookingService.expireHolds();
        assertThat(jdbc.queryForObject("SELECT available_seats FROM trips WHERE id = ?", Integer.class, tripId)).isEqualTo(2);
        mvc.perform(get("/api/users/me/bookings").header("Authorization", bearer).param("status", "HELD"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0"));
        mvc.perform(get("/api/bookings/" + held.getId()).header("Authorization", bearer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("EXPIRED"));
    }
}
