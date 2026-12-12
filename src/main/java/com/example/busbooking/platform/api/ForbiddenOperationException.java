package com.example.busbooking.platform.api;

public class ForbiddenOperationException extends BusinessException {
    private static final ApiError FORBIDDEN =
            ApiError.of(403, "FORBIDDEN", "You do not have permission to perform this operation");

    public ForbiddenOperationException(String message) { super(message, FORBIDDEN); }
}
