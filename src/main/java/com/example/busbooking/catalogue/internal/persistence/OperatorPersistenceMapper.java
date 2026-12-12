package com.example.busbooking.catalogue.internal.persistence;

import com.example.busbooking.catalogue.internal.domain.Operator;
import org.springframework.stereotype.Component;

@Component
public class OperatorPersistenceMapper {
    public Operator toDomain(OperatorEntity entity) {
        return new Operator(entity.getId(), entity.getName(), entity.getAddress(), entity.getPhone(),
                entity.getEmail(), entity.getStatus(), entity.getCreatedAt());
    }
}
