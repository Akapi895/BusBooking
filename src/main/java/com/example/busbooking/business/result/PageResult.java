package com.example.busbooking.business.result;

import java.util.List;

/** Page metadata without coupling the business layer to Spring Data. */
public record PageResult<T>(List<T> items, int page, int size, long totalElements) {
    public long totalPages() {
        return totalElements / size + (totalElements % size == 0 ? 0 : 1);
    }
}
