package com.example.busbooking.reservation.internal.web;

import com.example.busbooking.reservation.internal.booking.BookingHolds;
import com.example.busbooking.reservation.api.read.BookingTripViews;
import com.example.busbooking.reservation.internal.booking.Booking;
import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.reservation.internal.booking.BookingStatus;
import com.example.busbooking.platform.api.ErrorResponse;
import com.example.busbooking.platform.api.ForbiddenOperationException;
import com.example.busbooking.platform.api.PageQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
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
    private final BookingHolds holds;
    private final BookingTripViews trips;

    public BookingController(BookingService bookingService, BookingDtoMapper mapper, BookingHolds holds,
                             BookingTripViews trips) {
        this.bookingService = bookingService;
        this.mapper = mapper;
        this.holds = holds;
        this.trips = trips;
    }

    @PostMapping("/bookings")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Hold seats on an upcoming trip",
            description = "Creating a HELD booking reserves seats. Confirm before holdExpiresAt. "
                    + "The expiry job releases seats for expired holds.")
    @ApiResponse(responseCode = "409", description = "Insufficient seats or idempotency key reused with a different request",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "503", description = "Admission limit or temporary database failure. Retry with the same key and payload.",
            headers = @Header(name = "Retry-After", description = "Retry delay in seconds",
                    schema = @Schema(type = "integer")),
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public ResponseEntity<BookingResponse> create(@Valid @RequestBody BookingRequest request,
                                                   @Parameter(description = "Optional key scoped to the account for 24 hours",
                                                           schema = @Schema(minLength = 1, maxLength = 128, pattern = "[!-~]+"))
                                                   @RequestHeader(value = "Idempotency-Key", required = false) String key,
                                                   Authentication authentication) {
        Long userId = userId(authentication);
        var booking = holds.hold(userId, request.tripId(), request.passengerName(), request.passengerPhone(),
                request.quantity(), key);
        return ResponseEntity.status(201).body(mapper.toResponse(booking));
    }

    @GetMapping("/bookings/{bookingId}")
    public BookingResponse get(@PathVariable Long bookingId, Authentication authentication) {
        Long userId = userId(authentication);
        return mapper.toResponse(bookingService.get(userId, isAdmin(authentication), bookingId));
    }

    @PostMapping("/bookings/{bookingId}/confirm")
    @Operation(summary = "Confirm a held booking before its hold expires",
            description = "Confirmation leaves available seats unchanged. Repeating it returns the confirmed booking.")
    @ApiResponse(responseCode = "409", description = "HOLD_EXPIRED: the hold lapsed before confirmation",
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    @ApiResponse(responseCode = "200", description = "Confirmed booking", content = @Content(schema = @Schema(implementation = BookingResponse.class)))
    @ApiResponse(responseCode = "503", description = "Too many requests in flight for this account. Retry shortly.",
            headers = @Header(name = "Retry-After", description = "Retry delay in seconds",
                    schema = @Schema(type = "integer")),
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public BookingResponse confirm(@PathVariable Long bookingId, Authentication authentication) {
        return mapper.toResponse(holds.confirm(userId(authentication), isAdmin(authentication), bookingId));
    }

    @DeleteMapping("/bookings/{bookingId}")
    @Operation(summary = "Cancel a booking",
            description = "Cancellation restores seats once. Repeating it returns the cancelled booking.")
    @ApiResponse(responseCode = "200", description = "OK", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "503", description = "Too many requests in flight for this account. Retry shortly.",
            headers = @Header(name = "Retry-After", description = "Retry delay in seconds",
                    schema = @Schema(type = "integer")),
            content = @Content(schema = @Schema(implementation = ErrorResponse.class)))
    public BookingResponse cancel(@PathVariable Long bookingId, Authentication authentication) {
        Long userId = userId(authentication);
        return mapper.toResponse(holds.cancel(userId, isAdmin(authentication), bookingId));
    }

    @GetMapping("/users/me/bookings")
    @Operation(summary = "List my bookings with trip summaries",
            description = "Each booking includes the current route, departure time and operator for display.")
    public ResponseEntity<List<BookingHistoryResponse>> history(Authentication authentication,
                                                @RequestParam(required = false) BookingStatus status,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        var pagination = new PageQuery(page, size);
        var result = bookingService.historyPage(userId(authentication), status,
                pagination.page(), pagination.size());
        var summaries = trips.summaries(result.items().stream().map(Booking::getTripId).distinct().toList());
        return ResponseEntity.ok().headers(headers -> result.headers().forEach(headers::set))
                .body(result.items().stream()
                        .map(booking -> mapper.toHistoryResponse(booking, summaries.get(booking.getTripId()))).toList());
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
