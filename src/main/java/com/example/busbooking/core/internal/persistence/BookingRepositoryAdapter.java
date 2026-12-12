package com.example.busbooking.core.internal.persistence;

import com.example.busbooking.core.api.commands.TripCancellation;
import com.example.busbooking.core.internal.booking.Booking;
import com.example.busbooking.core.internal.booking.BookingRepository;
import com.example.busbooking.core.internal.booking.BookingStatus;
import org.springframework.stereotype.Component;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageRequest;
import java.util.List;
import java.util.Optional;

@Component
public class BookingRepositoryAdapter implements BookingRepository {
    private final SpringDataBookingRepository repository;
    private final BookingPersistenceMapper mapper;

    public BookingRepositoryAdapter(SpringDataBookingRepository repository, BookingPersistenceMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    public Booking save(Booking booking) {
        return mapper.toDomain(repository.save(mapper.toEntity(booking)));
    }
    public long countTakenSeats(Long tripId) {
        return repository.countSeats(tripId, List.of(BookingStatus.CONFIRMED, BookingStatus.HELD));
    }
    public long countUserTakenSeats(Long userId, Long tripId) {
        return repository.countUserSeats(userId, tripId, List.of(BookingStatus.CONFIRMED, BookingStatus.HELD));
    }
    public Booking confirm(Long id) {
        repository.confirm(id);
        return repository.findById(id).map(mapper::toDomain).orElseThrow();
    }
    public int cancelTripHolds(Long tripId) {
        return repository.cancelTripHolds(tripId);
    }
    public long expireHolds(java.time.LocalDateTime now) {
        return repository.expireHolds(now);
    }
    public List<Booking> findForAdmin(Long userId, Long tripId, BookingStatus status) {
        return findForAdmin(userId, tripId, status, Pageable.unpaged());
    }
    public List<Booking> findForAdmin(Long userId, Long tripId, BookingStatus status, int page, int size) {
        return findForAdmin(userId, tripId, status, PageRequest.of(page, size));
    }
    public long countForAdmin(Long userId, Long tripId, BookingStatus status) {
        return repository.countForAdmin(userId, tripId, status, userId == null, tripId == null, status == null);
    }
    private List<Booking> findForAdmin(Long userId, Long tripId, BookingStatus status, Pageable page) {
        return repository.findForAdmin(userId, tripId, status, userId == null, tripId == null, status == null, page)
                .stream().map(mapper::toDomain).toList();
    }
    public Optional<Booking> findById(Long id) {
        return repository.findById(id).map(mapper::toDomain);
    }
    public Optional<Ownership> findOwnership(Long id) {
        return repository.findOwnership(id).map(row -> new Ownership(row.getTripId(), row.getUserId()));
    }

    public Optional<Booking> findByIdForUpdate(Long id) {
        return repository.findByIdForUpdate(id).map(mapper::toDomain);
    }
    public List<Booking> findByUserId(Long userId) {
        return repository.findAllByUserIdOrderByBookedAtDescIdDesc(userId, Pageable.unpaged())
                .stream().map(mapper::toDomain).toList();
    }
    public List<Booking> findByUserId(Long userId, int page, int size) {
        return repository.findAllByUserIdOrderByBookedAtDescIdDesc(userId, PageRequest.of(page, size))
                .stream().map(mapper::toDomain).toList();
    }
    public Booking updateStatus(Long id, BookingStatus status) {
        repository.updateStatus(id, status);
        return repository.findById(id).map(mapper::toDomain).orElseThrow();
    }
    public List<Booking> findByUserId(Long userId, BookingStatus status, int page, int size) {
        if (status == null) return findByUserId(userId, page, size);
        return repository.findAllByUserIdAndStatusOrderByBookedAtDescIdDesc(
                        userId, status, PageRequest.of(page, size)).stream()
                .map(mapper::toDomain).toList();
    }
    public long countByUserId(Long userId, BookingStatus status) {
        return status == null ? repository.countByUserId(userId)
                : repository.countByUserIdAndStatus(userId, status);
    }
    public List<TripCancellation.RefundOwed> markTripRefundPending(Long tripId) {
        repository.markTripRefundPending(tripId);
        return repository.findByTripIdAndStatusOrderById(tripId, BookingStatus.REFUND_PENDING).stream()
                .map(b -> new TripCancellation.RefundOwed(b.getId(), b.getUserId(), b.getBookingCode(),
                        b.getPassengerName(), b.getTotalAmount()))
                .toList();
    }
    public Booking markRefunded(Long id, java.time.Instant refundedAt) {
        repository.markRefunded(id, refundedAt);
        return repository.findById(id).map(mapper::toDomain).orElseThrow();
    }
}
