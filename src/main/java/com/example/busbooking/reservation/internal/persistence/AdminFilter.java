package com.example.busbooking.reservation.internal.persistence;

import jakarta.persistence.EntityManager;
import jakarta.persistence.TypedQuery;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.StringJoiner;

/** Page and count share the same predicates. Only repository constants enter the JPQL. */
final class AdminFilter {
    private final StringJoiner predicates = new StringJoiner(" AND ", " WHERE ", "").setEmptyValue("");
    private final Map<String, Object> parameters = new LinkedHashMap<>();

    void add(String predicate, String name, Object value) {
        predicates.add(predicate);
        parameters.put(name, value);
    }

    <T> TypedQuery<T> query(EntityManager manager, String select, String order, Class<T> type) {
        var query = manager.createQuery(select + predicates + order, type);
        parameters.forEach(query::setParameter);
        return query;
    }
}
