package com.example.busbooking.api.controller;

import com.example.busbooking.api.dto.booking.*;
import com.example.busbooking.api.mapper.BookingDtoMapper;
import com.example.busbooking.business.command.PageQuery;
import com.example.busbooking.business.service.BookingService;
import com.example.busbooking.domain.exception.ForbiddenOperationException;
import com.example.busbooking.exception.ErrorResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api")
@SecurityRequirement(name = "bearerAuth")
public class BookingController {
    private final BookingService bookingService;
    private final BookingDtoMapper mapper;
    private final BookingAdmission admission;

    public BookingController(BookingService bookingService, BookingDtoMapper mapper, BookingAdmission admission) {
        this.bookingService = bookingService;
        this.mapper = mapper;
        this.admission = admission;
    }

    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Hold seats on an upcoming trip",
            description = "The booking starts HELD; confirm it before holdExpiresAt or its seats go back to the trip.")
    @ApiResponse(responseCode = "409", description = "Insufficient seats or idempotency key reused with a different request",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "Temporarily unavailable; retry using the same key",
            headers = @io.swagger.v3.oas.annotations.headers.Header(name = "Retry-After", description = "Retry delay in seconds"),
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<BookingResponse> create(@Valid @RequestBody BookingRequest request,
                                                   @Parameter(description = "Optional key scoped to the account for 24 hours",
                                                           schema = @Schema(minLength = 1, maxLength = 128, pattern = "[!-~]+"))
                                                   @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                   Authentication authentication) {
        Long userId = userId(authentication);
        var booking = admission.run(request.tripId(), () -> bookingService.create(
                userId, request.tripId(), request.passengerName(), request.passengerPhone(), request.quantity(), key));
        return ResponseEntity.status(201).body(mapper.toResponse(booking));
    }

    @GetMapping("/bookings/{bookingId}")
    public BookingResponse get(@PathVariable Long bookingId, Authentication authentication) {
        Long userId = userId(authentication);
        return mapper.toResponse(bookingService.get(userId, isAdmin(authentication), bookingId));
    }

    @PostMapping("/bookings/{bookingId}/confirm")
    @Operation(summary = "Confirm a held booking before its hold expires",
            description = "Confirming an already confirmed booking returns it unchanged.")
    @ApiResponse(responseCode = "409", description = "HOLD_EXPIRED: the hold lapsed before confirmation",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "200", description = "Confirmed booking", content = @Content(schema = @Schema(implementation = BookingResponse.class)))
    public BookingResponse confirm(@PathVariable Long bookingId, Authentication authentication) {
        return mapper.toResponse(bookingService.confirm(userId(authentication), isAdmin(authentication), bookingId));
    }

    @DeleteMapping("/bookings/{bookingId}")
    @Operation(summary = "Cancel a booking",
            description = "Repeated cancellation returns the cancelled booking without restoring seats again.")
    public BookingResponse cancel(@PathVariable Long bookingId, Authentication authentication) {
        Long userId = userId(authentication);
        return mapper.toResponse(bookingService.cancel(userId, isAdmin(authentication), bookingId));
    }

    @GetMapping("/users/me/bookings")
    public ResponseEntity<List<BookingHistoryResponse>> history(Authentication authentication,
                                                @RequestParam(required = false) com.example.busbooking.domain.enums.BookingStatus status,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        var pagination = new PageQuery(page, size);
        var result = bookingService.historyPage(userId(authentication), status,
                pagination.page(), pagination.size());
        return ResponseEntity.ok()
                .header("X-Page", String.valueOf(result.page()))
                .header("X-Page-Size", String.valueOf(result.size()))
                .header("X-Total-Count", String.valueOf(result.totalElements()))
                .header("X-Total-Pages", String.valueOf(result.totalPages()))
                .body(result.items().stream().map(mapper::toHistoryResponse).toList());
    }

    private Long userId(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new ForbiddenOperationException("Authentication is required");
        }
        try {
            return Long.valueOf(authentication.getName());
        } catch (NumberFormatException ex) {
            throw new ForbiddenOperationException("Authenticated principal must contain a numeric user id");
        }
    }

    private boolean isAdmin(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()) || "ADMIN".equals(a.getAuthority()));
    }
}
