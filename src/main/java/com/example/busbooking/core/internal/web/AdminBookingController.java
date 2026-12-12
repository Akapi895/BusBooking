package com.example.busbooking.core.internal.web;

import com.example.busbooking.core.internal.booking.BookingService;
import com.example.busbooking.core.internal.booking.BookingStatus;
import com.example.busbooking.platform.api.PageQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import org.springframework.web.bind.annotation.*;
import java.util.List;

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
    public List<BookingResponse> list(@RequestParam(required = false) Long userId,
                                     @RequestParam(required = false) Long tripId,
                                     @RequestParam(required = false) BookingStatus status,
                                     @RequestParam(defaultValue = "0") int page,
                                     @RequestParam(defaultValue = "20") int size) {
        var pagination = new PageQuery(page, size);
        return service.listForAdmin(userId, tripId, status, pagination.page(), pagination.size())
                .stream().map(mapper::toResponse).toList();
    }

    @PostMapping("/{id}/refund")
    @Operation(summary = "Mark a REFUND_PENDING booking as REFUNDED after paying the customer back")
    public BookingResponse markRefunded(@PathVariable Long id) {
        return mapper.toResponse(service.markRefunded(id));
    }
}
