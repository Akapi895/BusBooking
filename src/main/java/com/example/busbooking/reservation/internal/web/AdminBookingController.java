package com.example.busbooking.reservation.internal.web;

import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.reservation.internal.booking.BookingStatus;
import com.example.busbooking.platform.api.PageQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import org.springframework.http.ResponseEntity;

@RestController
@RequestMapping("/api/admin/bookings")
@SecurityRequirement(name = "bearerAuth")
public class AdminBookingController {
    private final BookingService service;
    private final BookingDtoMapper mapper;

    public AdminBookingController(BookingService service, BookingDtoMapper mapper) {
        this.service = service;
        this.mapper = mapper;
    }

    @GetMapping
    @Operation(summary = "List bookings across all users with optional filters")
    public ResponseEntity<List<BookingResponse>> list(@RequestParam(required = false) Long userId,
                                     @RequestParam(required = false) Long tripId,
                                     @RequestParam(required = false) BookingStatus status,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size) {
        var pagination = new PageQuery(page, size);
        var result = service.adminPage(userId, tripId, status, pagination.page(), pagination.size());
        return ResponseEntity.ok().headers(headers -> result.headers().forEach(headers::set))
                .body(result.items().stream().map(mapper::toResponse).toList());
    }

    @PostMapping("/{id}/refund")
    @Operation(summary = "Mark a REFUND_PENDING booking as REFUNDED after paying the customer back")
    public BookingResponse markRefunded(@PathVariable Long id) {
        return mapper.toResponse(service.markRefunded(id));
    }
}
