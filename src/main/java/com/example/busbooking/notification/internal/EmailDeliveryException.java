package com.example.busbooking.notification.internal;

import com.example.busbooking.platform.api.ApiError;
import com.example.busbooking.platform.api.ApiException;


public class EmailDeliveryException extends ApiException {
    static final class ObsoleteCode extends EmailDeliveryException {}

    private final boolean acceptanceUncertain;

    public EmailDeliveryException() {
        this(false);
    }

    EmailDeliveryException(boolean acceptanceUncertain) {
        super("Account is pending verification; email delivery failed, request a new code later",
                ApiError.of(503, "EMAIL_DELIVERY_UNAVAILABLE",
                        "Account is pending verification; request another code later"));
        this.acceptanceUncertain = acceptanceUncertain;
    }

    boolean acceptanceUncertain() {
        return acceptanceUncertain;
    }
}
