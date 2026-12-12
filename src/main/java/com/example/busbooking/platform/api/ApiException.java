package com.example.busbooking.platform.api;

/** Base of every error a module reports to API clients; the platform error handler only renders it. */
public abstract class ApiException extends RuntimeException {
    private final transient ApiError error;

    protected ApiException(String message, ApiError error) {
        this(message, error, null);
    }

    protected ApiException(String message, ApiError error, Throwable cause) {
        super(message, cause);
        this.error = error;
    }

    public ApiError error() { return error; }

    public String clientMessage() {
        return error.clientMessage() == null ? getMessage() : error.clientMessage();
    }
}
