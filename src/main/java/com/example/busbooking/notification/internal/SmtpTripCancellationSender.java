package com.example.busbooking.notification.internal;

import com.example.busbooking.platform.api.TravelTime;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public final class SmtpTripCancellationSender implements TripCancellationSender {
    private final JavaMailSender sender;
    private final String from;

    public SmtpTripCancellationSender(JavaMailSender sender, String from) {
        this.sender = sender;
        this.from = from;
    }

    @Override
    public void send(String email, String passengerName, String origin, String destination, LocalDateTime departure,
                     String bookingCode, BigDecimal refund) {
        try {
            sender.send(message(email, passengerName, origin, destination, departure, bookingCode, refund));
        } catch (MailException failure) {
            throw new EmailDeliveryException();
        }
    }

    SimpleMailMessage message(String email, String passengerName, String origin, String destination,
                              LocalDateTime departure, String bookingCode, BigDecimal refund) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("Chuyến xe đã bị hủy — Bus Booking");
        message.setText("Xin chào " + passengerName + ","
                + "\n\nChuyến " + origin + " → " + destination
                + " khởi hành lúc " + TravelTime.display(departure) + " (giờ Việt Nam) đã bị hủy."
                + "\nVé " + bookingCode + " của bạn sẽ được hoàn " + refund.toPlainString() + " VND."
                + "\nChúng tôi sẽ liên hệ khi hoàn tiền xong. Xin lỗi vì sự bất tiện này.");
        return message;
    }
}
