package com.example.busbooking.notification.internal;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiException;


public class EmailDeliveryException extends ApiException {
    public EmailDeliveryException() {
        super("Account is pending verification; email delivery failed, request a new code later",
                ApiError.of(503, "EMAIL_DELIVERY_UNAVAILABLE",
                        "Account is pending verification; request another code later"));
    }
}
