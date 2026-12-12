package com.example.busbooking.platform.api;

import java.util.List;
import java.util.Map;

/** One page of results with the totals, without coupling module contracts to Spring Data. */
public record PageResult<T>(List<T> items, int page, int size, long totalElements) {
    public long totalPages() {
        return totalElements / size + (totalElements % size == 0 ? 0 : 1);
    }

    /** Pagination response headers; the body of a paged endpoint stays a plain array. */
    public Map<String, String> headers() {
        return Map.of("X-Page", String.valueOf(page), "X-Page-Size", String.valueOf(size),
                "X-Total-Count", String.valueOf(totalElements), "X-Total-Pages", String.valueOf(totalPages()));
    }
}
