package com.example.busbooking.notification.internal;

import org.junit.jupiter.api.Test;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SmtpTripCancellationSenderTest {
    private final JavaMailSender mail = mock(JavaMailSender.class);
    private final SmtpTripCancellationSender sender = new SmtpTripCancellationSender(mail, "noreply@example.com");

    private void send() {
        sender.send("khach@example.com", "Nguyen Van A", "Ha Noi", "Hai Phong",
                LocalDateTime.of(2026, 1, 2, 8, 0), "BK-1", new BigDecimal("250000.00"), null);
    }

    @Test
    void sendsNoticeWithRouteDepartureAndRefund() {
        send();
        var sent = org.mockito.ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mail).send(sent.capture());
        assertThat(sent.getValue().getTo()).containsExactly("khach@example.com");
        assertThat(sent.getValue().getSubject()).isEqualTo("Chuyến xe đã bị hủy — Bus Booking");
        assertThat(sent.getValue().getText()).contains("Nguyen Van A", "Ha Noi → Hai Phong", "08:00 ngày 02/01/2026",
                "BK-1", "250000.00");
    }

    @Test
    void smtpFailureBecomesARetryableDeliveryError() {
        doThrow(new MailSendException("smtp down")).when(mail).send(any(SimpleMailMessage.class));
        assertThatThrownBy(this::send).isInstanceOf(EmailDeliveryException.class);
    }
}
