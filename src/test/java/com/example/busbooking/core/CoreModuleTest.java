package com.example.busbooking.core;

import com.example.busbooking.audit.api.AuditRecorder;
import com.example.busbooking.core.api.commands.TripCommands;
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
class CoreModuleTest {
    @TestBean(methodName = "java.time.Clock#systemUTC") Clock clock;
    @MockitoBean AuditRecorder audit;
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
