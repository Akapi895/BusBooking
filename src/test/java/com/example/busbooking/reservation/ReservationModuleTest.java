package com.example.busbooking.reservation;

import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.reservation.api.commands.TripCommands;
import com.example.busbooking.platform.api.ResourceNotFoundException;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ApplicationModuleTest
@ActiveProfiles("test")
class ReservationModuleTest {
    @TestBean(methodName = "java.time.Clock#systemUTC") Clock clock;
    @MockitoBean AuditRecorder audit;
    @MockitoBean com.example.busbooking.reservation.api.read.BookingTripViews tripViews;
    @Autowired TripCommands trips;

    @Test
    void cancellationRequiresTheWorkflowTransaction() {
        assertThatThrownBy(() -> trips.cancel(-1L)).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @Transactional
    void missingTripCannotBeCancelled() {
        assertThatThrownBy(() -> trips.cancel(-1L)).isInstanceOf(ResourceNotFoundException.class);
    }
}
