package com.example.busbooking.catalogue.internal.persistence;

import com.example.busbooking.catalogue.api.read.CatalogueStatistics;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCatalogueStatistics implements CatalogueStatistics {
    private final JdbcTemplate jdbc;

    JdbcCatalogueStatistics(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Counts totals() {
        return jdbc.queryForObject("""
                SELECT (SELECT count(*) FROM locations) AS locations,
                       (SELECT count(*) FROM bus_operators) AS operators,
                       (SELECT count(*) FROM routes) AS routes,
                       (SELECT count(*) FROM vehicles) AS vehicles
                """, (row, index) -> new Counts(row.getLong("locations"), row.getLong("operators"),
                row.getLong("routes"), row.getLong("vehicles")));
    }
}
