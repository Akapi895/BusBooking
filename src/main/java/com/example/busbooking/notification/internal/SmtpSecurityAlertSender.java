package com.example.busbooking.notification.internal;

import com.example.busbooking.notification.api.SecurityAlert;
import com.example.busbooking.platform.api.TravelTime;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Instant;

public final class SmtpSecurityAlertSender implements SecurityAlertSender {
    private final JavaMailSender sender;
    private final String from;

    public SmtpSecurityAlertSender(JavaMailSender sender, String from) {
        this.sender = sender;
        this.from = from;
    }

    @Override
    public void send(String email, SecurityAlert alert, Instant at, DeliveryAttempt attempt) {
        SmtpDelivery.send(sender, message(email, alert, at), attempt);
    }

    SimpleMailMessage message(String email, SecurityAlert alert, Instant at) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(email);
        message.setSubject("Cảnh báo bảo mật — Bus Booking");
        String when = " lúc " + TravelTime.display(at) + " (giờ Việt Nam).";
        String advice = switch (alert) {
            case PASSWORD_CHANGED, PASSWORD_RESET ->
                    "\nMọi phiên đăng nhập cũ đã bị đăng xuất."
                    + "\nNếu không phải bạn, hãy đặt lại mật khẩu ngay bằng chức năng quên mật khẩu.";
            case TOTP_ENABLED ->
                    "\nNếu không phải bạn, hãy đổi mật khẩu ngay và liên hệ quản trị hệ thống.";
            case TOTP_LOCKED ->
                    "\nĐăng nhập bằng xác thực hai bước bị khóa trong 1 giờ."
                    + "\nNgười nhập sai đã biết mật khẩu của bạn. Nếu không phải bạn, hãy đổi mật khẩu ngay.";
        };
        String event = switch (alert) {
            case PASSWORD_CHANGED -> "Mật khẩu tài khoản của bạn đã được đổi";
            case PASSWORD_RESET -> "Mật khẩu tài khoản của bạn đã được đặt lại";
            case TOTP_ENABLED -> "Xác thực hai bước của tài khoản đã được thiết lập";
            case TOTP_LOCKED -> "Có 5 lần liên tiếp nhập sai mã xác thực hai bước";
        };
        message.setText(event + when + advice);
        return message;
    }
}
