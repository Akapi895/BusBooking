package com.example.busbooking.api;

import com.example.busbooking.identity.internal.application.PasswordResetService;
import com.example.busbooking.identity.internal.domain.InvalidVerificationCodeException;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "auth.bcrypt.max-concurrent=1")
@ActiveProfiles("test")
@AutoConfigureMockMvc
class PasswordCapacityIntegrationTest {
    @Autowired PasswordResetService resets;
    @Autowired MockMvc mvc;
    @Autowired MeterRegistry metrics;
    @MockitoSpyBean PasswordEncoder encoder;

    @Test
    void resetHoldsNoDbResourceAndOverloadIsRetryableEvenForDummyChecks() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(TransactionSynchronizationManager.getResourceMap()).isEmpty();
            entered.countDown();
            assertThat(release.await(10, TimeUnit.SECONDS)).isTrue();
            return call.callRealMethod();
        }).when(encoder).encode(anyString());
        var active = metrics.get("auth.bcrypt.active").gauge();
        var rejected = metrics.get("auth.bcrypt.rejected").counter();
        double before = rejected.count();
        try (var executor = Executors.newSingleThreadExecutor()) {
            var reset = executor.submit(() -> {
                assertThatThrownBy(() -> resets.reset("capacity@example.test", "12345678", "BusTrip2026!"))
                        .isInstanceOf(InvalidVerificationCodeException.class);
            });
            try {
                assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(active.value()).isEqualTo(1);
                mvc.perform(login()).andExpect(status().isServiceUnavailable())
                        .andExpect(header().string("Retry-After", "1"))
                        .andExpect(jsonPath("$.error").value("SERVICE_UNAVAILABLE"));
                assertThat(rejected.count()).isEqualTo(before + 1);
                assertThat(metrics.get("auth.bcrypt.waiting").gauge().value()).isZero();
            } finally {
                release.countDown();
            }
            reset.get(10, TimeUnit.SECONDS);
        }
        assertThat(active.value()).isZero();
        mvc.perform(login()).andExpect(status().isUnauthorized());
    }

    private MockHttpServletRequestBuilder login() {
        return post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"capacity@example.test","password":"BusTrip2026!"}
                """);
    }
}
