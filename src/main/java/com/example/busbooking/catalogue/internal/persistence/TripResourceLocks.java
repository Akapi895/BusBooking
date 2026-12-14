package com.example.busbooking.catalogue.internal.persistence;

import com.example.busbooking.catalogue.api.coordination.TripResources;
import com.example.busbooking.platform.api.ResourceNotFoundException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Read current assignment fields under row locks, independently of the public catalogue snapshot. */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class TripResourceLocks implements TripResources {
    private final JdbcTemplate jdbc;

    TripResourceLocks(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public LockedRoute lockRoute(long routeId) {
        return jdbc.query("""
                SELECT id, status = 'ACTIVE' FROM routes WHERE id = ? FOR NO KEY UPDATE
                """, (row, index) -> new LockedRoute(row.getLong(1), row.getBoolean(2)), routeId)
                .stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Route not found with id: " + routeId));
    }

    @Override
    public LockedVehicle lockVehicle(long vehicleId) {
        return jdbc.query("""
                SELECT id, seat_capacity, status = 'ACTIVE' FROM vehicles WHERE id = ? FOR NO KEY UPDATE
                """, (row, index) -> new LockedVehicle(row.getLong(1), row.getInt(2), row.getBoolean(3)), vehicleId)
                .stream().findFirst()
                .orElseThrow(() -> new ResourceNotFoundException("Vehicle not found with id: " + vehicleId));
    }
}
