package com.example.busbooking.catalogue.internal.domain;

import java.time.LocalDateTime;

public record Operator(Long id, String name, String address, String phone, String email,
                       OperatorStatus status, LocalDateTime createdAt) {
}
