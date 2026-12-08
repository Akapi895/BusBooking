package com.example.busbooking.domain.exception;

public class TotpRequiredException extends BusinessException {
    public TotpRequiredException() {
        super("Two-factor authentication code is required");
    }
}
