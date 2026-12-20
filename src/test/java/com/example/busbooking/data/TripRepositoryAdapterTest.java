package com.example.busbooking.data;

import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.internal.trip.TripRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class TripRepositoryAdapterTest {
    private static final LocalDate DAY = LocalDate.of(2026, 10, 25);
    private static final LocalDateTime NOW = DAY.minusDays(1).atStartOfDay();
    @Autowired TripRepository adapter;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void fixtures() {
        // Same column types as production, scoped to this test transaction.
        jdbc.execute("CREATE TEMP TABLE trips (LIKE public.trips INCLUDING DEFAULTS) ON COMMIT DROP");
        jdbc.update("""
                INSERT INTO trips(id, route_id, vehicle_id, departure_time, arrival_time, price,
                                  seat_capacity, available_seats, status)
                SELECT n, 1 + n%3, n, d, d + interval '2 hours', 150000, 40,
                       CASE WHEN n=45 THEN 0 ELSE 40 END,
                       CASE WHEN n=46 THEN 'CANCELLED' ELSE 'SCHEDULED' END
                FROM (SELECT n, (CASE WHEN n=43 THEN ? WHEN n=44 THEN ? ELSE ? END)::timestamp AS d
                      FROM generate_series(1,46) n) slots
                """, NOW, DAY.plusDays(1).atStartOfDay(), DAY.atStartOfDay());
    }

    @Test
    void batchHistoryProjectionMatchesDetailAndIncludesCancelledAndSoldOutTrips() {
        assertThat(adapter.findSnapshotsByIdIn(List.of())).isEmpty();
        assertThat(adapter.findSnapshotsByIdIn(List.of(1L, 45L, 46L, 1L, 999L)))
                .containsExactlyInAnyOrder(adapter.findSnapshotById(1L).orElseThrow(),
                        adapter.findSnapshotById(45L).orElseThrow(), adapter.findSnapshotById(46L).orElseThrow());
    }

    @Test
    void firstPageHasExactTotalAndExcludesUnavailableTrips() {
        var result = adapter.firstBookable(null, null, NOW, 1);
        assertThat(result.totalElements()).isEqualTo(43);
        assertThat(result.items()).extracting(TripSnapshot::id).containsExactly(1L);
        assertThat(adapter.firstBookable(null, DAY, NOW, 100).totalElements()).isEqualTo(42);
        assertThat(adapter.firstBookable(List.of(1L), DAY, NOW, 1).totalElements()).isEqualTo(14);
    }

    @Test
    void emptyRoutesAndOutOfRangePagesRetainCorrectTotals() {
        assertThat(adapter.firstBookable(List.of(), DAY, NOW, 20).totalElements()).isZero();
        assertThat(adapter.searchBookable(List.of(), DAY, NOW, new PageQuery(1, 20)).items()).isEmpty();
        var empty = adapter.searchBookable(null, null, NOW, new PageQuery(3, 20));
        assertThat(empty.totalElements()).isEqualTo(43);
        assertThat(empty.items()).isEmpty();
    }

    @Test
    void countAndPageShareRoutesAndHalfOpenDay() {
        var routes = List.of(1L, 2L);
        var first = adapter.firstBookable(routes, DAY, NOW, 3);
        var next = adapter.searchBookable(routes, DAY, NOW, new PageQuery(1, 3));
        assertThat(first.totalElements()).isEqualTo(28);
        assertThat(next.totalElements()).isEqualTo(first.totalElements());
        assertThat(first.items()).extracting(TripSnapshot::id).containsExactly(1L, 3L, 4L);
        assertThat(next.items()).extracting(TripSnapshot::id).containsExactly(6L, 7L, 9L);
    }

    @Test
    void backwardsScanRestoresAscendingOrderEvenWithTiedDepartures() {
        var result = adapter.searchBookable(null, null, NOW, new PageQuery(8, 4));
        assertThat(result.totalElements()).isEqualTo(43);
        assertThat(result.items()).extracting(TripSnapshot::id).containsExactly(33L, 34L, 35L, 36L);
    }

    @Test
    void partialLastPageDoesNotIncludeRowsFromPreviousPage() {
        var result = adapter.searchBookable(null, null, NOW, new PageQuery(2, 20));
        assertThat(result.items()).extracting(TripSnapshot::id).containsExactly(41L, 42L, 44L);
    }
}
