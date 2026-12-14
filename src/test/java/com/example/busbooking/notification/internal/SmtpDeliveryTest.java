package com.example.busbooking.notification.internal;

import org.junit.jupiter.api.Test;
import org.springframework.mail.SimpleMailMessage;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SmtpDeliveryTest {
    @Test
    void disconnectAfterDataIsAmbiguous() throws Exception {
        var result = send(null, null);
        assertThat(result.receivedBody()).isTrue();
        assertThat(result.failure().acceptanceUncertain()).isTrue();
    }

    @Test
    void explicitRejectionAfterDataRemainsRetryable() throws Exception {
        var result = send("451 temporary rejection", null);
        assertThat(result.receivedBody()).isTrue();
        assertThat(result.failure().acceptanceUncertain()).isFalse();
    }

    @Test
    void lifetimeIsCheckedAtDataEvenWhenTheWorkerAlreadyAllowedTheSend() throws Exception {
        var result = send(null, Instant.now().plusSeconds(10));
        assertThat(result.receivedBody()).isFalse();
        assertThat(result.failure().acceptanceUncertain()).isFalse();
    }

    private record Result(boolean receivedBody, EmailDeliveryException failure) {}

    private Result send(String finalReply, Instant expiry) throws Exception {
        var failure = new AtomicReference<EmailDeliveryException>();
        boolean received = SmtpTestRelay.receivedContent(finalReply, () -> {}, smtp -> {
            var mail = new SimpleMailMessage();
            mail.setFrom("test@example.com");
            mail.setTo("rider@example.com");
            mail.setText("test-message");
            failure.set(assertThrows(EmailDeliveryException.class,
                    () -> SmtpDelivery.send(smtp, mail, new DeliveryAttempt("test-id", () -> true), expiry)));
        });
        return new Result(received, failure.get());
    }
}
