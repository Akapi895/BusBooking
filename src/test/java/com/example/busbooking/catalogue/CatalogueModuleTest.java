package com.example.busbooking.catalogue;

import com.example.busbooking.audit.api.AuditEvent;
import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.catalogue.api.coordination.CatalogueUsageGuard;
import com.example.busbooking.catalogue.internal.application.SaveVehicleCommand;
import com.example.busbooking.catalogue.internal.application.VehicleService;
import com.example.busbooking.catalogue.internal.domain.VehicleInUseException;
import com.example.busbooking.catalogue.internal.domain.VehicleStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Boots Catalogue alone (spec §6.6): only its own beans, with the contracts it depends on mocked. Usage facts come
 * through the CatalogueUsageGuard SPI, so the rule "an in-use vehicle keeps its capacity" is testable without Core.
 */
@ApplicationModuleTest
@ActiveProfiles("test")
class CatalogueModuleTest {
    @MockitoBean AuditRecorder audit;
    @MockitoBean CatalogueUsageGuard usage;
    @Autowired VehicleService vehicles;
    @Autowired JdbcTemplate jdbc;

    final String plate = "MOD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    Long operatorId;
    Long vehicleId;

    @BeforeEach
    void seed() {
        operatorId = jdbc.queryForObject("""
                INSERT INTO bus_operators (name, address, phone, email, status)
                VALUES (?, 'Address', '0901234567', ?, 'ACTIVE') RETURNING id
                """, Long.class, "Module test " + plate, plate.toLowerCase() + "@operator.example");
        vehicleId = jdbc.queryForObject("""
                INSERT INTO vehicles (operator_id, license_plate, vehicle_type, seat_capacity, status)
                VALUES (?, ?, 'BUS', 40, 'ACTIVE') RETURNING id
                """, Long.class, operatorId, plate);
    }

    @AfterEach
    void clean() {
        jdbc.update("DELETE FROM vehicles WHERE id = ?", vehicleId);
        jdbc.update("DELETE FROM bus_operators WHERE id = ?", operatorId);
    }

    @Test
    void anOperationalVehicleKeepsItsCapacity() {
        when(usage.vehicleHasOperationalTrips(vehicleId)).thenReturn(true);

        assertThatThrownBy(() -> vehicles.update(vehicleId,
                new SaveVehicleCommand(operatorId, plate, "BUS", 30, VehicleStatus.ACTIVE)))
                .isInstanceOf(VehicleInUseException.class);

        assertThat(jdbc.queryForObject("SELECT seat_capacity FROM vehicles WHERE id = ?", Integer.class, vehicleId))
                .isEqualTo(40);
        verify(audit, never()).record(any());
    }

    @Test
    void anIdleVehicleChangesCapacityAndIsAudited() {
        when(usage.vehicleHasOperationalTrips(vehicleId)).thenReturn(false);

        vehicles.update(vehicleId, new SaveVehicleCommand(operatorId, plate, "BUS", 30, VehicleStatus.ACTIVE));

        assertThat(jdbc.queryForObject("SELECT seat_capacity FROM vehicles WHERE id = ?", Integer.class, vehicleId))
                .isEqualTo(30);
        verify(audit).record(argThat((AuditEvent event) -> event.action().equals("vehicle.updated")));
    }
}
