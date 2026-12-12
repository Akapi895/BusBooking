package com.example.busbooking.platform.api;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * HTTP representation of an error, chosen by the module that raises it. A {@code null} client message
 * means the exception message is safe to show and is echoed as is.
 */
public record ApiError(int status, String code, String clientMessage, Map<String, String> details,
                       Map<String, String> headers) {
    public ApiError {
        details = Map.copyOf(details);
        headers = Map.copyOf(headers);
    }

    /** An error whose client message is fixed and never reveals the internal exception message. */
    public static ApiError of(int status, String code, String clientMessage) {
        return new ApiError(status, code, clientMessage, Map.of(), Map.of());
    }

    /** An error that shows the exception message to the client. */
    public static ApiError echo(int status, String code) {
        return new ApiError(status, code, null, Map.of(), Map.of());
    }

    public ApiError withDetail(String field, String message) {
        var copy = new LinkedHashMap<>(details);
        copy.put(field, message);
        return new ApiError(status, code, clientMessage, copy, headers);
    }

    public ApiError withHeader(String name, String value) {
        var copy = new LinkedHashMap<>(headers);
        copy.put(name, value);
        return new ApiError(status, code, clientMessage, details, copy);
    }
}
