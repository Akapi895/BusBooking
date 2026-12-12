package com.example.busbooking.catalogue.internal.web;

import com.example.busbooking.catalogue.internal.domain.OperatorStatus;
import java.time.LocalDateTime;

public record OperatorResponse(Long id, String name, String address, String phone, String email,
                               OperatorStatus status, LocalDateTime createdAt) {
}
