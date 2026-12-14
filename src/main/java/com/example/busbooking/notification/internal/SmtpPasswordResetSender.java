package com.example.busbooking.notification.internal;

import com.example.busbooking.platform.api.TravelTime;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import java.time.Instant;

public final class SmtpPasswordResetSender implements PasswordResetSender {
    private final JavaMailSender sender;
    private final String from;

    public SmtpPasswordResetSender(JavaMailSender sender, String from) {
        this.sender = sender;
        this.from = from;
    }

    @Override
    public void send(String email, String code, Instant expiresAt, DeliveryAttempt attempt) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("Đặt lại mật khẩu — Bus Booking");
        message.setText("Mã đặt lại mật khẩu của bạn: " + code
                + "\nMã có hiệu lực trong 10 phút, đến " + TravelTime.display(expiresAt)
                + " (giờ Việt Nam).\nKhông chia sẻ mã này với người khác."
                + "\nNếu bạn không yêu cầu đặt lại mật khẩu, hãy bỏ qua email này.");
        SmtpDelivery.send(sender, message, attempt, expiresAt);
    }
}
