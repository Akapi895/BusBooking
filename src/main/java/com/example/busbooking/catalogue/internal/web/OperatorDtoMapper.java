package com.example.busbooking.catalogue.internal.web;

import com.example.busbooking.catalogue.internal.domain.Operator;
import org.springframework.stereotype.Component;

@Component
public class OperatorDtoMapper {
    public OperatorResponse toResponse(Operator operator) {
        return new OperatorResponse(operator.id(), operator.name(), operator.address(), operator.phone(),
                operator.email(), operator.status(), operator.createdAt());
    }
}
