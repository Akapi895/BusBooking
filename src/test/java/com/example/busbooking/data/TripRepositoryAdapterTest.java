package com.example.busbooking.data;

import com.example.busbooking.platform.api.PageQuery;
import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.internal.persistence.TripRepositoryAdapter;
import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TripRepositoryAdapterTest {
    @Mock EntityManager em;
    @Mock(answer = Answers.RETURNS_SELF) TypedQuery<TripSnapshot> page;
    @Mock TypedQuery<Long> count;
    @Mock TripSnapshot first;
    @Mock TripSnapshot second;
    private final TripRepositoryAdapter adapter = new TripRepositoryAdapter(null, null, null);
    private final LocalDate day = LocalDate.of(2026, 10, 25);
    private final java.time.LocalDateTime now = day.minusDays(1).atStartOfDay();

    @BeforeEach
    void setup() {
        ReflectionTestUtils.setField(adapter, "entityManager", em);
    }

    @Test
    void shortFirstPageSkipsCountAndOmitsUnusedFilters() {
        when(em.createQuery(anyString(), eq(TripSnapshot.class))).thenReturn(page);
        when(page.getResultList()).thenReturn(List.of(first));
        var result = adapter.searchBookable(null, null, now, new PageQuery(0, 20));

        assertThat(result.totalElements()).isOne();
        verify(em).createQuery(argThat((String s) -> !s.contains(":routeIds") && !s.contains(":start")), eq(TripSnapshot.class));
        verifyNoMoreInteractions(em);
    }

    @Test
    void emptyRoutesSkipBothQueries() {
        assertThat(adapter.searchBookable(List.of(), day, now, new PageQuery(1, 20)).items()).isEmpty();
        verifyNoInteractions(em);
    }

    @Test
    void countAndPageBindTheSameRoutesAndHalfOpenDay() {
        var routes = List.of(1L, 2L);
        when(em.createQuery(anyString(), eq(TripSnapshot.class))).thenReturn(page);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(count);
        when(count.getSingleResult()).thenReturn(100L);
        adapter.searchBookable(routes, day, now, new PageQuery(1, 20));

        for (TypedQuery<?> query : List.of(page, count)) {
            verify(query).setParameter("now", now);
            verify(query).setParameter("routeIds", routes);
            verify(query).setParameter("start", day.atStartOfDay());
            verify(query).setParameter("end", day.plusDays(1).atStartOfDay());
        }
        verify(page).setFirstResult(20);
        verify(page).setMaxResults(20);
    }

    @Test
    void deepPageUsesNearestEndAndRestoresAscendingOrder() {
        when(em.createQuery(contains("ORDER BY t.departureTime DESC, t.id DESC"), eq(TripSnapshot.class))).thenReturn(page);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(count);
        when(count.getSingleResult()).thenReturn(50000L);
        when(page.getResultList()).thenReturn(List.of(second, first));

        var result = adapter.searchBookable(null, null, now, new PageQuery(2000, 20));

        verify(page).setFirstResult(9980);
        assertThat(result.items()).containsExactly(first, second);
        assertThat(result.totalElements()).isEqualTo(50000);
    }

    @Test
    void partialLastPageDoesNotIncludeRowsFromPreviousPage() {
        when(em.createQuery(anyString(), eq(TripSnapshot.class))).thenReturn(page);
        when(em.createQuery(anyString(), eq(Long.class))).thenReturn(count);
        when(count.getSingleResult()).thenReturn(42L);
        adapter.searchBookable(null, null, now, new PageQuery(2, 20));
        verify(page).setFirstResult(0);
        verify(page).setMaxResults(2);
    }
}
