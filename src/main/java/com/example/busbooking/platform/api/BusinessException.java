package com.example.busbooking.platform.api;

/** A request that breaks a business rule. Unless a subclass says otherwise the client sees a generic 400. */
public class BusinessException extends ApiException {
    private static final ApiError GENERIC = ApiError.of(400, "BUSINESS_ERROR", "Request cannot be processed");

    public BusinessException(String message) {
        super(message, GENERIC);
    }

    protected BusinessException(String message, ApiError error) {
        super(message, error);
    }
}
