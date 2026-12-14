package com.example.busbooking.notification.internal;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMailMessage;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Duration;
import java.time.Instant;

/** A relay may rewrite Message-ID. Neither header guarantees deduplication by the recipient. */
final class SmtpDelivery extends MimeMessage {
    static final Duration MIN_CODE_LIFETIME = Duration.ofSeconds(30);
    private final DeliveryAttempt attempt;
    private final Instant expiresAt;
    private boolean transmitting;
    private boolean obsoleteCode;

    private SmtpDelivery(JavaMailSender sender, DeliveryAttempt attempt, Instant expiresAt) {
        super(sender.createMimeMessage().getSession());
        this.attempt = attempt;
        this.expiresAt = expiresAt;
    }

    // Angus calls this after the SMTP handshake and DATA prompt, immediately before writing the body.
    @Override
    public void writeTo(OutputStream out, String[] ignore) throws IOException, MessagingException {
        if (expiresAt != null && (!attempt.isCurrent()
                || !expiresAt.isAfter(Instant.now().plus(MIN_CODE_LIFETIME)))) {
            obsoleteCode = true;
            throw new IOException("Code no longer eligible for SMTP handoff");
        }
        transmitting = true;
        super.writeTo(out, ignore);
    }

    static void send(JavaMailSender sender, SimpleMailMessage mail, DeliveryAttempt attempt) {
        send(sender, mail, attempt, null);
    }

    static void send(JavaMailSender sender, SimpleMailMessage mail, DeliveryAttempt attempt, Instant expiresAt) {
        SmtpDelivery mime = null;
        try {
            if (attempt == null) {
                sender.send(mail);
                return;
            }
            mime = new SmtpDelivery(sender, attempt, expiresAt);
            mail.copyTo(new MimeMailMessage(mime));
            mime.setHeader("Message-ID", "<" + attempt.id() + "@busbooking.invalid>");
            mime.setHeader("X-BusBooking-Delivery-Id", attempt.id());
            sender.send(mime);
        } catch (MailException | MessagingException failure) {
            if (mime != null && mime.obsoleteCode) throw new EmailDeliveryException.ObsoleteCode();
            // The SMTP error may contain the recipient or body. Do not propagate it.
            throw new EmailDeliveryException(mime != null && mime.transmitting && !rejected(failure, mime));
        }
    }

    private static boolean rejected(Exception failure, SmtpDelivery mime) {
        if (failure instanceof MailSendException send
                && send.getFailedMessages().get(mime) instanceof SMTPSendFailedException reply) {
            return reply.getReturnCode() >= 400 && reply.getReturnCode() < 600;
        }
        return false;
    }
}
