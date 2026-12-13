package com.example.busbooking.identity.internal.web;

import com.example.busbooking.platform.api.ErrorResponse;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.http.HttpHeaders;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@ApiResponses({
        @ApiResponse(responseCode = "429", description = "RATE_LIMITED: quota exceeded or code resend cooldown",
                headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds before retrying",
                        schema = @Schema(type = "integer")),
                content = @Content(schema = @Schema(implementation = ErrorResponse.class))),
        @ApiResponse(responseCode = "503", description = "SERVICE_UNAVAILABLE: rate limit store unavailable",
                headers = @Header(name = HttpHeaders.RETRY_AFTER, description = "Seconds before retrying when the rate limit store is unavailable",
                        schema = @Schema(type = "integer")),
                content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
})
@interface RateLimitedResponses {}
