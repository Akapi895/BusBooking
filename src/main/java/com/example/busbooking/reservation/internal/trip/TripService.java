package com.example.busbooking.reservation.internal.trip;

import com.example.busbooking.reservation.api.commands.AssignedVehicle;
import com.example.busbooking.reservation.api.commands.SaveTripCommand;
import com.example.busbooking.reservation.api.commands.TripCancellation;
import com.example.busbooking.reservation.api.commands.TripCommands;
import com.example.busbooking.reservation.api.read.TripSnapshot;
import com.example.busbooking.reservation.api.read.TripStatus;
import com.example.busbooking.reservation.internal.inventory.SeatCommitments;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import com.example.busbooking.platform.api.TravelTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.function.Supplier;

/**
 * Workflows locks catalogue rows before creation and inside the assignment callback for updates.
 * Reservation owns the trip lock throughout the update.
 */
@Service
public class TripService implements TripCommands {
    private final TripRepository tripRepository;
    private final SeatCommitments commitments;
    private final Clock clock;

    public TripService(TripRepository tripRepository, SeatCommitments commitments, Clock clock) {
        this.tripRepository = tripRepository;
        this.commitments = commitments;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public TripSnapshot create(SaveTripCommand command, AssignedVehicle vehicle) {
        command.validate();
        requireAvailableVehicle(null, command);
        return tripRepository.save(new Trip(null, command.routeId(), vehicle.vehicleId(),
                command.departureTime(), command.arrivalTime(), command.price(),
                vehicle.seatCapacity(), vehicle.seatCapacity(), TripStatus.SCHEDULED)).snapshot();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public TripSnapshot update(long tripId, SaveTripCommand command, Supplier<AssignedVehicle> assignVehicle) {
        Trip current = lockedTrip(tripId);
        requireScheduled(current);
        command.validate();
        AssignedVehicle vehicle = assignVehicle.get();
        // Waiting for the catalogue locks can take us past departure.
        requireScheduled(current);
        boolean itineraryChanged = !current.getRouteId().equals(command.routeId())
                || !current.getDepartureTime().equals(command.departureTime())
                || !current.getArrivalTime().equals(command.arrivalTime());
        boolean vehicleChanged = current.getVehicleId() != vehicle.vehicleId();
        long takenSeats = itineraryChanged || vehicleChanged ? commitments.countTakenSeats(tripId) : 0;
        if (itineraryChanged && takenSeats > 0) {
            throw new TripConflictException("The route and times cannot change after seats have been booked");
        }
        if (itineraryChanged || vehicleChanged) requireAvailableVehicle(tripId, command);
        int availableSeats = current.getAvailableSeats();
        int seatCapacity = current.getSeatCapacity();
        if (vehicleChanged) {
            // Booking creation/cancellation takes this same trip lock before changing seats/status.
            if (takenSeats > vehicle.seatCapacity()) {
                throw new TripConflictException("Vehicle capacity is smaller than confirmed booked seats");
            }
            seatCapacity = vehicle.seatCapacity();
            availableSeats = seatCapacity - (int) takenSeats;
        }
        return tripRepository.save(new Trip(tripId, command.routeId(), vehicle.vehicleId(),
                command.departureTime(), command.arrivalTime(), command.price(), availableSeats, seatCapacity,
                current.getStatus())).snapshot();
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public TripCancellation cancel(long tripId) {
        Trip current = lockedTrip(tripId);
        if (current.getStatus() == TripStatus.CANCELLED) {
            return new TripCancellation(current.snapshot(), false, java.util.List.of());
        }
        requireScheduled(current);
        long takenSeats = commitments.countTakenSeats(tripId);
        commitments.cancelTripHolds(tripId);
        var refunds = takenSeats > 0 ? commitments.markTripRefundPending(tripId)
                : java.util.List.<TripCancellation.RefundOwed>of();
        Trip cancelled = tripRepository.save(new Trip(tripId, current.getRouteId(), current.getVehicleId(),
                current.getDepartureTime(), current.getArrivalTime(), current.getPrice(),
                current.getAvailableSeats() + (int) takenSeats, current.getSeatCapacity(), TripStatus.CANCELLED));
        return new TripCancellation(cancelled.snapshot(), true, refunds);
    }

    /** Moves trips past departure or arrival to IN_PROGRESS or COMPLETED; safe to run on every instance. */
    @Transactional
    public void advanceTripLifecycle() {
        tripRepository.advanceLifecycle(TravelTime.now(clock));
    }

    private Trip lockedTrip(long tripId) {
        return tripRepository.findByIdForUpdate(tripId)
                .orElseThrow(() -> new ResourceNotFoundException("Trip not found with id: " + tripId));
    }

    private void requireScheduled(Trip trip) {
        if (trip.getStatus() != TripStatus.SCHEDULED || !trip.getDepartureTime().isAfter(TravelTime.now(clock))) {
            throw new TripConflictException("Only scheduled trips can be changed or cancelled");
        }
    }

    private void requireAvailableVehicle(Long tripId, SaveTripCommand command) {
        if (tripRepository.hasOverlappingTrip(tripId, command.vehicleId(), command.departureTime(), command.arrivalTime())) {
            throw new TripConflictException("Vehicle is assigned to an overlapping trip");
        }
    }
}
