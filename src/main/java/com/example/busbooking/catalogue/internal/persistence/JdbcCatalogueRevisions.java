package com.example.busbooking.catalogue.internal.persistence;

import com.example.busbooking.catalogue.internal.port.CatalogueRevisions;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
class JdbcCatalogueRevisions implements CatalogueRevisions {
    private final JdbcTemplate sql;

    JdbcCatalogueRevisions(JdbcTemplate sql) {
        this.sql = sql;
    }

    @Override
    public Revision read() {
        return sql.queryForObject("SELECT trips, locations FROM public.catalogue_revision",
                (row, index) -> new Revision(row.getLong(1), row.getLong(2)));
    }
}
