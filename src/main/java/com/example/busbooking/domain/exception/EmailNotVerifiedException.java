package com.example.busbooking.domain.exception;

public class EmailNotVerifiedException extends BusinessException {
    public EmailNotVerifiedException() {
        super("Email address is not verified");
    }
}
