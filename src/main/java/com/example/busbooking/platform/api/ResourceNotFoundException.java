package com.example.busbooking.platform.api;

public class ResourceNotFoundException extends BusinessException {
    private static final ApiError NOT_FOUND = ApiError.echo(404, "NOT_FOUND");

    public ResourceNotFoundException() { super("User not found", NOT_FOUND); }

    public ResourceNotFoundException(String message) { super(message, NOT_FOUND); }
}
