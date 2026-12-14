package com.example.busbooking.data;

import com.example.busbooking.reservation.internal.persistence.SpringDataTripRepository;
import com.example.busbooking.reservation.internal.trip.Trip;
import com.example.busbooking.reservation.internal.persistence.TripEntity;
import com.example.busbooking.reservation.internal.persistence.TripPersistenceMapper;
import com.example.busbooking.reservation.internal.persistence.TripRepositoryAdapter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TripRepositoryAdapterTest {

    @Mock
    private SpringDataTripRepository repository;

    @Mock
    private TripPersistenceMapper mapper;

    @Mock
    private Trip trip;

    private final java.time.LocalDateTime now = LocalDate.of(2026, 10, 24).atStartOfDay();

    private final org.springframework.data.domain.PageRequest firstPage = org.springframework.data.domain.PageRequest.of(0, 20);

    private TripRepositoryAdapter adapter() {
        return new TripRepositoryAdapter(repository, mapper, mock(org.springframework.jdbc.core.JdbcTemplate.class));
    }

    @Test
    void searchBookable_withoutRouteFilterOrDateSkipsBoth() {
        when(repository.searchBookable(List.of(-1L), true, now, now, true, now, firstPage)).thenReturn(List.of());

        assertEquals(List.of(), adapter().searchBookable(null, null, now, 0, 20));

        verify(repository).searchBookable(List.of(-1L), true, now, now, true, now, firstPage);
        verifyNoInteractions(mapper);
    }

    @Test
    void searchBookable_withNoMatchingRoutesSkipsTheQuery() {
        assertEquals(List.of(), adapter().searchBookable(List.of(), LocalDate.of(2026, 10, 25), now, 0, 20));

        verifyNoInteractions(repository, mapper);
    }

    @Test
    void searchBookable_withDateUsesHalfOpenWholeDayRange() {
        TripEntity entity = mock(TripEntity.class);
        when(repository.searchBookable(List.of(1L, 2L), false, LocalDate.of(2026, 10, 25).atStartOfDay(),
                LocalDate.of(2026, 10, 26).atStartOfDay(), false, now, firstPage))
                .thenReturn(List.of(entity));
        when(mapper.toDomain(entity)).thenReturn(trip);

        assertEquals(List.of(trip), adapter().searchBookable(List.of(1L, 2L), LocalDate.of(2026, 10, 25), now, 0, 20));

        verify(mapper).toDomain(entity);
    }
}
